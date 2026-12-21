package cn.palette.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

/** Full-screen blurred ambient derived from the photo; every glass surface samples this layer. */
final class AmbientBackdrop extends View {
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint shade = new Paint();
    private Bitmap ambient;
    private final int[] location = new int[2];
    private final Rect dst = new Rect();

    AmbientBackdrop(Context context) {
        super(context);
        setBackgroundColor(0xff08090d);
        shade.setShader(new LinearGradient(0, 0, 0, 1, 0x00000000, 0xcc05060a, Shader.TileMode.CLAMP));
    }

    void show(Bitmap source) {
        ambient = source == null || source.isRecycled() ? null : build(source);
        publish();
        invalidate();
    }

    private Bitmap build(Bitmap source) {
        int w = 72;
        int h = Math.max(24, Math.round(w * getHeight() / (float) Math.max(1, getWidth())));
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        float scale = Math.max(w / (float) source.getWidth(), h / (float) source.getHeight());
        float dw = source.getWidth() * scale, dh = source.getHeight() * scale;
        Rect dst = new Rect(Math.round((w - dw) * .5f), Math.round((h - dh) * .5f),
                Math.round((w + dw) * .5f), Math.round((h + dh) * .5f));
        Paint blur = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        blur.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[]{
                .92f, .08f, 0f, 0f, 0f,
                .05f, .90f, .05f, 0f, 0f,
                0f, .08f, .92f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f}));
        c.drawBitmap(source, null, dst, blur);
        c.drawColor(0x6605060a);
        return small;
    }

    private void publish() {
        getLocationInWindow(location);
        Glass.setBackdrop(ambient, location[0], location[1], getWidth(), getHeight());
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shade.setShader(new LinearGradient(0, 0, 0, Math.max(1, h), 0x00000000, 0xd905060a, Shader.TileMode.CLAMP));
        publish();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (ambient != null) {
            dst.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(ambient, null, dst, photo);
        }
        canvas.drawRect(0, 0, getWidth(), getHeight(), shade);
    }
}