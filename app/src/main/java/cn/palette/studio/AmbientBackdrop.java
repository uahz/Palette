package cn.palette.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

/**
 * Full-screen ambient backdrop derived from the edited photo; every glass surface samples it.
 * Two aligned textures are produced: a crisp copy for the refracting bevel and a softly diffused
 * copy for the readable centre of each control. Both copies are deliberately desaturated and
 * darkened: the photo on the canvas must remain the hero, while the ambient field behind floating
 * chrome should feel like quiet frosted light rather than a second, equally loud copy of the image.
 */
final class AmbientBackdrop extends View {
    private static final int TARGET_LONG_EDGE = 960;
    private static final int DIFFUSE_EDGE = 56;
    private final Paint detailPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint diffusePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint drawPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint shade = new Paint();
    private Bitmap source;
    private Bitmap detail;
    private Bitmap diffuse;
    private final int[] location = new int[2];
    private final Rect dst = new Rect();

    AmbientBackdrop(Context context) {
        super(context);
        setBackgroundColor(0xff08090d);
        detailPaint.setColorFilter(tone(.70f, .93f));
        diffusePaint.setColorFilter(tone(.56f, .90f));
        shade.setShader(new LinearGradient(0, 0, 0, 1, 0x00000000, 0x5f05060a,
                Shader.TileMode.CLAMP));
    }

    private static ColorMatrixColorFilter tone(float saturation, float brightness) {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(saturation);
        ColorMatrix scale = new ColorMatrix();
        scale.setScale(brightness, brightness, brightness, 1f);
        matrix.postConcat(scale);
        return new ColorMatrixColorFilter(matrix);
    }

    void show(Bitmap source) {
        this.source = source == null || source.isRecycled() ? null : source;
        rebuild();
    }

    private void rebuild() {
        int vw = getWidth(), vh = getHeight();
        if (source == null || vw <= 0 || vh <= 0) {
            detail = null;
            diffuse = null;
        } else {
            int[] size = fitAspect(vw, vh, TARGET_LONG_EDGE);
            detail = render(source, size[0], size[1], 0x3606070b, detailPaint);

            int[] small = fitAspect(vw, vh, DIFFUSE_EDGE);
            Bitmap low = render(source, small[0], small[1], 0x4805060a, diffusePaint);
            diffuse = Bitmap.createScaledBitmap(low, size[0], size[1], true);
            if (diffuse != low) low.recycle();
        }
        publish();
        invalidate();
    }

    private static int[] fitAspect(int viewW, int viewH, int longEdge) {
        int w, h;
        if (viewW >= viewH) {
            w = longEdge;
            h = Math.max(16, Math.round(longEdge * viewH / (float) viewW));
        } else {
            h = longEdge;
            w = Math.max(16, Math.round(longEdge * viewW / (float) viewH));
        }
        return new int[]{w, h};
    }

    private Bitmap render(Bitmap src, int w, int h, int veil, Paint paint) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xff08090d);
        float scale = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
        float dw = src.getWidth() * scale, dh = src.getHeight() * scale;
        dst.set(Math.round((w - dw) * .5f), Math.round((h - dh) * .5f),
                Math.round((w + dw) * .5f), Math.round((h + dh) * .5f));
        c.drawBitmap(src, null, dst, paint);
        c.drawColor(veil);
        return out;
    }

    private void publish() {
        getLocationInWindow(location);
        Glass.setBackdrop(diffuse, detail, location[0], location[1], getWidth(), getHeight());
        View root = getRootView();
        Glass.setBackdropRoot(root);
        if (root != null) invalidateGlass(root);
    }

    private static void invalidateGlass(View view) {
        if (view.getBackground() instanceof GlassDrawable || view instanceof CurveView) view.invalidate();
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) invalidateGlass(group.getChildAt(i));
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shade.setShader(new LinearGradient(0, 0, 0, Math.max(1, h), 0x00000000, 0x5f05060a,
                Shader.TileMode.CLAMP));
        rebuild();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (diffuse != null) post(this::publish);
    }

    @Override protected void onDetachedFromWindow() {
        Glass.clearBackdrop(diffuse);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (diffuse != null) {
            dst.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(diffuse, null, dst, drawPaint);
        }
        canvas.drawRect(0, 0, getWidth(), getHeight(), shade);
    }
}
