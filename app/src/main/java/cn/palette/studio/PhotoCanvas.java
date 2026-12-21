package cn.palette.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Only holds references to the editor's bitmaps. Crops are normalized in oriented space. */
public final class PhotoCanvas extends View {
    private static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8, MOVE = 16;
    private final float dp, slop;
    private final Matrix transform = new Matrix();
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint transparency = new Paint();
    private final RectF image = new RectF(), box = new RectF(), visible = new RectF();
    private final RectF start = new RectF(), next = new RectF();
    private final GestureDetector taps;
    private Bitmap original, preview;
    private EditState state;
    private boolean cropping, sample, comparing, dragged;
    private float zoom = 1, panX, panY, downX, downY, lastX, lastY, span;
    private int handle;
    private Runnable begin, onChange, end;
    private final Runnable compare = () -> {
        comparing = true;
        invalidate();
    };

    public PhotoCanvas(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        int cell = Math.max(1, Math.round(9 * dp));
        Bitmap tiles = Bitmap.createBitmap(2 * cell, 2 * cell, Bitmap.Config.ARGB_8888);
        Canvas grid = new Canvas(tiles);
        grid.drawColor(0xff323236);
        ink.setColor(0xff424246);
        grid.drawRect(0, 0, cell, cell, ink);
        grid.drawRect(cell, cell, 2 * cell, 2 * cell, ink);
        transparency.setShader(new BitmapShader(tiles, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setBackgroundColor(Color.BLACK);
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                stopCompare();
                resetZoom();
                return true;
            }
        });
        taps.setIsLongpressEnabled(false);
    }

    public void show(Bitmap original, Bitmap preview, EditState state, boolean cropping,
                     boolean sample) {
        if (this.original != original || this.cropping != cropping) {
            stopCompare();
            resetZoom();
            setContentDescription(cropping ? "拖动边角裁剪，拖动框内移动选区"
                    : "照片预览，按住查看原图，双指缩放，双击复位");
        }
        this.original = original;
        this.preview = preview;
        this.state = state;
        this.cropping = cropping;
        this.sample = sample;
        invalidate();
    }

    public void setEditListener(Runnable begin, Runnable onChange, Runnable end) {
        this.begin = begin;
        this.onChange = onChange;
        this.end = end;
    }

    // Rotate around the source center, then mirror horizontally in screen coordinates.
    // The same mapping draws into both the preview and the final cropped output.
    private static void place(Matrix m, Bitmap source, EditState s, RectF full) {
        int w = source.getWidth(), h = source.getHeight();
        boolean swap = (s.turns & 1) != 0;
        m.setTranslate(-w * .5f, -h * .5f);
        m.postRotate((s.turns & 3) * 90f);
        m.postScale((s.mirror ? -1 : 1) * full.width() / (swap ? h : w),
                full.height() / (swap ? w : h));
        m.postTranslate(full.centerX(), full.centerY());
    }

    private static int pixel(float coordinate, int extent) {
        // Normalized float complements can differ by an ULP after a flip. Resolve near-half
        // boundaries consistently across the supported 8192 px range.
        double value = (double) coordinate * extent;
        return (int) Math.floor(value + .5 + Math.ulp(1f) * extent);
    }

    public static Bitmap exportCrop(Bitmap bitmap, EditState state) {
        boolean swap = (state.turns & 1) != 0;
        int w = swap ? bitmap.getHeight() : bitmap.getWidth();
        int h = swap ? bitmap.getWidth() : bitmap.getHeight();
        int l = Math.max(0, Math.min(w - 1, pixel(state.left, w)));
        int t = Math.max(0, Math.min(h - 1, pixel(state.top, h)));
        int r = Math.max(l + 1, Math.min(w, pixel(state.right, w)));
        int b = Math.max(t + 1, Math.min(h, pixel(state.bottom, h)));
        if (state.ratio() > 0) {
            // Preview dimensions can be rounded differently from the full-size photo.
            // Constrain the exported frame in its own pixel space, retaining its centre.
            double desiredW = (state.right - state.left) * (double) w;
            double desiredH = (state.bottom - state.top) * (double) h;
            double ratio = state.ratio();
            double idealH = Math.min(Math.min(h, w / ratio), (desiredH + desiredW / ratio) / 2);
            int cropW = Math.max(1, Math.min(w, (int) Math.round(idealH * ratio)));
            int cropH = Math.max(1, Math.min(h, (int) Math.round(idealH)));
            l = Math.max(0, Math.min(w - cropW, pixel((state.left + state.right - cropW / (float) w) * .5f, w)));
            t = Math.max(0, Math.min(h - cropH, pixel((state.top + state.bottom - cropH / (float) h) * .5f, h)));
            r = l + cropW;
            b = t + cropH;
        }
        if ((state.turns & 3) == 0 && !state.mirror && r - l == w && b - t == h) {
            return bitmap;
        }
        Bitmap output = Bitmap.createBitmap(r - l, b - t, Bitmap.Config.ARGB_8888,
                bitmap.hasAlpha(), ColorSpace.get(ColorSpace.Named.SRGB));
        output.setDensity(bitmap.getDensity());
        Matrix matrix = new Matrix();
        place(matrix, bitmap, state, new RectF(-l, -t, w - l, h - t));
        new Canvas(output).drawBitmap(bitmap, matrix, null);
        return output;
    }

    private static float limit(float x, float min, float max) {
        return Math.max(min, Math.min(max, x));
    }

    private void layoutPhoto() {
        boolean swap = (state.turns & 1) != 0;
        float w = swap ? original.getHeight() : original.getWidth();
        float h = swap ? original.getWidth() : original.getHeight();
        float vw = getWidth(), vh = getHeight();
        float inset = cropping ? Math.min(12 * dp, Math.min(vw, vh) / 10) : 0;
        float cw = cropping ? w : w * (state.right - state.left);
        float ch = cropping ? h : h * (state.bottom - state.top);
        float scale = Math.min((vw - 2 * inset) / cw, (vh - 2 * inset) / ch) * zoom;
        float maxX = Math.max(0, (cw * scale - vw) / 2);
        float maxY = Math.max(0, (ch * scale - vh) / 2);
        panX = limit(panX, -maxX, maxX);
        panY = limit(panY, -maxY, maxY);
        float x = (vw - cw * scale) / 2 + panX - (cropping ? 0 : state.left * w * scale);
        float y = (vh - ch * scale) / 2 + panY - (cropping ? 0 : state.top * h * scale);
        image.set(x, y, x + w * scale, y + h * scale);
        box.set(x + image.width() * state.left, y + image.height() * state.top,
                x + image.width() * state.right, y + image.height() * state.bottom);
        visible.set(cropping ? image : box);
        visible.intersect(0, 0, vw, vh);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (original == null || state == null || original.isRecycled()) return;
        Bitmap shown = comparing || preview == null || preview.isRecycled() ? original : preview;
        layoutPhoto();
        place(transform, shown, state, image);
        canvas.save();
        canvas.clipRect(visible);
        // This grid belongs only to the editor. The exported PNG keeps its alpha.
        if (original.hasAlpha()) canvas.drawRect(visible, transparency);
        canvas.drawBitmap(shown, transform, photo);
        canvas.restore();
        if (cropping) drawFrame(canvas);
        if (sample) label(canvas, "示例照片", visible.left + 12 * dp, visible.top + 12 * dp);
        if (comparing) label(canvas, "原图", getWidth() / 2f - 21 * dp, visible.top + 12 * dp);
    }

    private void label(Canvas canvas, String text, float x, float y) {
        ink.setStyle(Paint.Style.FILL);
        ink.setTextSize(11.5f * dp);
        ink.setColor(0x93000000);
        float width = ink.measureText(text) + 16 * dp;
        x = limit(x, 0, getWidth() - width);
        canvas.drawRoundRect(x, y, x + width, y + 23 * dp, 6 * dp, 6 * dp, ink);
        ink.setColor(Color.WHITE);
        canvas.drawText(text, x + 8 * dp, y + (23 * dp - ink.ascent() - ink.descent()) / 2, ink);
    }

    private void drawFrame(Canvas c) {
        float l = box.left, t = box.top, r = box.right, b = box.bottom;
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0x99000000);
        c.drawRect(image.left, image.top, image.right, t, ink);
        c.drawRect(image.left, b, image.right, image.bottom, ink);
        c.drawRect(image.left, t, l, b, ink);
        c.drawRect(r, t, image.right, b, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setColor(0x99ffffff);
        ink.setStrokeWidth(.65f * dp);
        for (int i = 1; i < 3; i++) {
            float x = l + i * box.width() / 3, y = t + i * box.height() / 3;
            c.drawLine(l, y, r, y, ink);
            c.drawLine(x, t, x, b, ink);
        }
        ink.setColor(Color.WHITE);
        ink.setStrokeWidth(dp);
        c.drawRect(box, ink);
        float len = Math.min(18 * dp, Math.min(box.width(), box.height()) / 3);
        ink.setStrokeWidth(3 * dp);
        for (int i = 0; i < 4; i++) {
            float dx = (i & 1) == 0 ? 1 : -1, dy = i < 2 ? 1 : -1;
            float x = dx > 0 ? l : r, y = dy > 0 ? t : b;
            c.drawLine(x - dx * 1.5f * dp, y, x + dx * len, y, ink);
            c.drawLine(x, y, x, y + dy * len, ink);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (original == null || state == null || !isEnabled()) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            layoutPhoto();
            downX = lastX = e.getX();
            downY = lastY = e.getY();
            dragged = false;
            span = 0;
        }
        if (cropping) return cropGesture(e);
        taps.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (visible.contains(downX, downY)) postDelayed(compare, 165);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                stopCompare();
                dragged = true;
                span = 0;
                pinch(e);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                stopCompare();
                dragged = true;
                int remaining = e.getActionIndex() == 0 ? 1 : 0;
                lastX = e.getX(remaining);
                lastY = e.getY(remaining);
                span = 0;
                break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() > 1) {
                    pinch(e);
                } else {
                    float x = e.getX(), y = e.getY();
                    if (!dragged && Math.hypot(x - downX, y - downY) > slop) {
                        stopCompare();
                        dragged = true;
                    }
                    if (dragged && zoom > 1) {
                        panX += x - lastX;
                        panY += y - lastY;
                        invalidate();
                    }
                    lastX = x;
                    lastY = y;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (!dragged) performClick();
                stopCompare();
                break;
            case MotionEvent.ACTION_CANCEL:
                stopCompare();
                break;
        }
        return true;
    }

    private void pinch(MotionEvent e) {
        float x = (e.getX(0) + e.getX(1)) / 2, y = (e.getY(0) + e.getY(1)) / 2;
        float distance = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
        if (span > slop) {
            float old = zoom;
            zoom = limit(zoom * distance / span, 1, 8);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            panX = x - cx - (lastX - cx - panX) * zoom / old;
            panY = y - cy - (lastY - cy - panY) * zoom / old;
            invalidate();
        }
        span = distance;
        lastX = x;
        lastY = y;
    }

    private void stopCompare() {
        removeCallbacks(compare);
        if (comparing) {
            comparing = false;
            invalidate();
        }
    }

    @Override protected void onDetachedFromWindow() {
        stopCompare();
        super.onDetachedFromWindow();
    }

    private void resetZoom() {
        zoom = 1;
        panX = panY = 0;
        invalidate();
    }

    private int pickHandle(float x, float y) {
        float dx = Math.min(Math.abs(x - box.left), Math.abs(x - box.right));
        float dy = Math.min(Math.abs(y - box.top), Math.abs(y - box.bottom));
        if (dx > 24 * dp && (x < box.left || x > box.right)) return 0;
        if (dy > 24 * dp && (y < box.top || y > box.bottom)) return 0;
        int horizontal = x < box.centerX() ? LEFT : RIGHT;
        int vertical = y < box.centerY() ? TOP : BOTTOM;
        if (dx <= Math.min(24 * dp, box.width() / 3)
                && dy <= Math.min(24 * dp, box.height() / 3)) return horizontal | vertical;
        if (dx <= Math.min(14 * dp, box.width() / 4)) return horizontal;
        if (dy <= Math.min(14 * dp, box.height() / 4)) return vertical;
        return box.contains(x, y) ? MOVE : 0;
    }

    private boolean cropGesture(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handle = pickHandle(downX, downY);
                if (handle == 0) return false;
                start.set(box);
                if (begin != null) begin.run();
                break;
            case MotionEvent.ACTION_MOVE:
                if (handle == 0) break;
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!dragged && Math.hypot(dx, dy) < slop) break;
                dragged = true;
                dragFrame(dx, dy);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (handle != 0 && end != null) end.run();
                handle = 0;
                break;
        }
        return true;
    }

    private void dragFrame(float dx, float dy) {
        next.set(start);
        float min = Math.min(52 * dp, Math.min(start.width(), start.height()));
        if (handle == MOVE) {
            next.offset(limit(dx, image.left - start.left, image.right - start.right),
                    limit(dy, image.top - start.top, image.bottom - start.bottom));
        } else if (state.ratio() > 0) {
            dragLocked(dx, dy, min, state.ratio());
        } else {
            if ((handle & LEFT) != 0) next.left = limit(start.left + dx, image.left, start.right - min);
            if ((handle & RIGHT) != 0) next.right = limit(start.right + dx, start.left + min, image.right);
            if ((handle & TOP) != 0) next.top = limit(start.top + dy, image.top, start.bottom - min);
            if ((handle & BOTTOM) != 0) next.bottom = limit(start.bottom + dy, start.top + min, image.bottom);
        }
        if (next.equals(box)) return;
        box.set(next);
        state.left = limit((box.left - image.left) / image.width(), 0, 1);
        state.right = limit((box.right - image.left) / image.width(), 0, 1);
        state.top = limit((box.top - image.top) / image.height(), 0, 1);
        state.bottom = limit((box.bottom - image.top) / image.height(), 0, 1);
        invalidate();
        if (onChange != null) onChange.run();
    }

    private void dragLocked(float dx, float dy, float min, float ratio) {
        // Keep the opposite corner fixed. A side drag keeps the opposite side's center fixed.
        int sx = (handle & LEFT) != 0 ? -1 : (handle & RIGHT) != 0 ? 1 : 0;
        int sy = (handle & TOP) != 0 ? -1 : (handle & BOTTOM) != 0 ? 1 : 0;
        float maxW = sx < 0 ? start.right - image.left : sx > 0 ? image.right - start.left
                : 2 * Math.min(start.centerX() - image.left, image.right - start.centerX());
        float maxH = sy < 0 ? start.bottom - image.top : sy > 0 ? image.bottom - start.top
                : 2 * Math.min(start.centerY() - image.top, image.bottom - start.centerY());
        float wantW = start.width() + sx * dx, wantH = start.height() + sy * dy;
        float h = sx == 0 ? wantH : sy == 0 ? wantW / ratio
                : (ratio * wantW + wantH) / (ratio * ratio + 1);
        float bound = Math.min(maxW / ratio, maxH);
        h = limit(h, Math.min(bound, Math.max(min, min / ratio)), bound);
        float w = ratio * h;
        float x = sx < 0 ? start.right - w : sx > 0 ? start.left : start.centerX() - w / 2;
        float y = sy < 0 ? start.bottom - h : sy > 0 ? start.top : start.centerY() - h / 2;
        next.set(x, y, x + w, y + h);
    }
}
