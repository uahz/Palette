package cn.palette.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Liquid-glass material shared by every surface in Palette.
 * Layers from bottom to top: blurred ambient backdrop magnified across the whole rounded rect
 * (edge refraction ring), the same backdrop at 1x inside an inset rounded rect (clear centre),
 * tint + accent gradient, diagonal sheen, gradient rim light, inner ridge and a top specular line.
 * Pure framework Canvas so it works on every supported API level without shader fallbacks.
 */
final class Glass {
    static final float R_PILL = 18f, R_CARD = 26f, R_SHEET = 28f, R_CHIP = 16f;
    private static final float LENS_DP = 8f;
    private static final int[] RIM = {0x9EFFFFFF, 0x26FFFFFF, 0x59FFFFFF};

    private static Bitmap backdrop;
    private static float originX, originY, spanW, spanH;

    private static final Paint BITMAP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG | Paint.ANTI_ALIAS_FLAG);
    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint STROKE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH = new Path(), INNER = new Path();
    private static final Rect SRC = new Rect();
    private static final RectF DST = new RectF();

    private Glass() {}

    static void setBackdrop(Bitmap bitmap, int windowX, int windowY, int width, int height) {
        backdrop = bitmap;
        originX = windowX;
        originY = windowY;
        spanW = width;
        spanH = height;
    }

    static Bitmap backdrop() { return backdrop; }

    static void draw(Canvas canvas, int windowX, int windowY, float l, float t, float r, float b,
                     float radius, float density, int accent, float accentAlpha, float press, float strength) {
        if (r - l <= 0f || b - t <= 0f) return;
        float w = r - l, h = b - t;
        float rad = Math.min(radius, Math.min(w, h) * .5f);
        float lens = Math.min(LENS_DP * density, Math.min(w, h) * .22f);
        PATH.rewind();
        PATH.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(PATH);

        Bitmap bg = backdrop;
        if (bg != null && spanW > 0f && spanH > 0f) {
            float s = bg.getWidth() / spanW;
            SRC.set(Math.round((windowX - originX) * s), Math.round((windowY - originY) * s),
                    Math.round((windowX - originX + w) * s), Math.round((windowY - originY + h) * s));
            float zx = w * .055f, zy = h * .07f;
            DST.set(l - zx, t - zy, r + zx, b + zy);
            canvas.drawBitmap(bg, SRC, DST, BITMAP);
            if (lens > 0.5f && w > lens * 2.5f && h > lens * 2.5f) {
                float inner = Math.max(0f, rad - lens);
                INNER.rewind();
                INNER.addRoundRect(l + lens, t + lens, r - lens, b - lens, inner, inner, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(INNER);
                DST.set(l, t, r, b);
                canvas.drawBitmap(bg, SRC, DST, BITMAP);
                canvas.restore();
            }
        } else {
            FILL.setShader(new LinearGradient(l, t, r, b, 0xff2a2d3a, 0xff11131a, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }

        float tint = (0.10f + 0.07f * press) * strength;
        FILL.setShader(new LinearGradient(l, t, l, b,
                new int[]{argb(tint * 1.9f), argb(tint * .7f), argb(tint * 1.35f)},
                new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        if (accentAlpha > 0.001f) {
            FILL.setShader(new LinearGradient(l, t, l, b,
                    new int[]{withAlpha(accent, accentAlpha), withAlpha(accent, accentAlpha * .5f)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }

        FILL.setShader(new LinearGradient(l, t, l + w * .55f, t + h * .9f,
                new int[]{argb((.16f + .12f * press) * strength), 0x00FFFFFF},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        STROKE.setStyle(Paint.Style.STROKE);
        STROKE.setStrokeWidth(Math.max(1f, .9f * density));
        STROKE.setShader(new LinearGradient(l, t, l, b, RIM, new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(PATH, STROKE);
        STROKE.setShader(null);

        if (lens > 0.5f && w > lens * 2.5f && h > lens * 2.5f) {
            STROKE.setStrokeWidth(Math.max(.8f, .8f * density));
            STROKE.setColor(0x24FFFFFF);
            canvas.drawPath(INNER, STROKE);
        }

        canvas.save();
        canvas.clipRect(l, t, r, t + h * .32f);
        STROKE.setStrokeWidth(Math.max(1f, 1.1f * density));
        STROKE.setColor(argb(.5f + .28f * press));
        canvas.drawPath(PATH, STROKE);
        canvas.restore();
        canvas.restore();
    }

    /** Updates the accent tint of a view whose background is a [GlassDrawable]. */
    static void accent(android.view.View view, int color, float alpha) {
        if (view != null && view.getBackground() instanceof GlassDrawable d) d.setAccent(color, alpha);
    }

    static int argb(float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return a << 24 | 0xFFFFFF;
    }

    static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return color & 0xFFFFFF | a << 24;
    }
}