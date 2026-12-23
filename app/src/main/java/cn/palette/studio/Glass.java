package cn.palette.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * Layered liquid-glass material used by Palette.
 *
 * <p>Only floating chrome uses the full optical lens. On API 33+ the backdrop is sampled
 * through {@link GlassLens}: an SDF lens bends a crisp copy inward at the rim, applies very
 * light spectral separation, mutes the face of the sheet and lights a directional specular
 * edge from the same surface normal. A pressed surface gets a local finger bulge.</p>
 *
 * <p>API 26–32 keeps a Canvas fallback: a magnified crisp backdrop ring, a softly diffused
 * inset centre, directional rim and a press highlight. It is a close approximation rather
 * than shader parity on devices without AGSL.</p>
 *
 * <p>Controls inside the sheet use {@link #drawEmbedded}: a restrained smoked or accent
 * surface without a second refraction lens. This hierarchy keeps labels legible and avoids
 * the noisy "glass inside glass inside glass" look.</p>
 */
final class Glass {
    static final float R_PILL = 22f, R_CARD = 28f, R_SHEET = 34f, R_CHIP = 18f;
    private static final float FALLBACK_LENS_DP = 9f;
    private static final int[] RIM = {0x3AFFFFFF, 0x01FFFFFF, 0x0EFFFFFF};

    interface Lens {
        void bind(Bitmap crisp, Bitmap diffuse, float scaleX, float scaleY,
                  float offsetX, float offsetY);
        Shader shader();
        void set(float shapeX, float shapeY, float w, float h, float radius, float height,
                 float amount, float dispersion, float saturation, float brightness,
                 float adaptive, float specStrength, float press, float pixelScale,
                 float touchX, float touchY);
    }

    private static Bitmap backdrop, crispBackdrop;
    private static WeakReference<android.view.View> backdropRoot = new WeakReference<>(null);
    private static Method lensCreator;
    private static boolean lensUnavailable, lensLogged;
    private static Lens directLens;
    private static float originX, originY, spanW, spanH;

    private static final Paint BITMAP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG | Paint.ANTI_ALIAS_FLAG);
    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint STROKE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH = new Path(), INNER = new Path();
    private static final Rect SRC = new Rect(), SRC_IN = new Rect();
    private static final RectF DST = new RectF();

    private Glass() {}

    static void setBackdrop(Bitmap diffuse, Bitmap crisp, int windowX, int windowY,
                            int width, int height) {
        backdrop = diffuse;
        crispBackdrop = crisp;
        originX = windowX;
        originY = windowY;
        spanW = width;
        spanH = height;
    }

    static void setBackdropRoot(android.view.View root) {
        backdropRoot = new WeakReference<>(root);
    }

    static boolean samplesRoot(android.view.View root) {
        return backdrop != null && root != null && backdropRoot.get() == root;
    }
    static void clearBackdrop(Bitmap diffuse) {
        if (backdrop != diffuse) return;
        backdrop = null;
        crispBackdrop = null;
        backdropRoot = new WeakReference<>(null);
        originX = originY = spanW = spanH = 0f;
    }

    /** Creates an isolated RuntimeShader lens for one control, or null below API 33. */
    static Lens createLens() {
        if (Build.VERSION.SDK_INT < 33 || lensUnavailable) return null;
        try {
            if (lensCreator == null) {
                // Kept behind reflection so API 26–32 never resolves the API-33 class.
                Class<?> cls = Class.forName("cn.palette.studio.GlassLens");
                Method create = cls.getDeclaredMethod("create");
                create.setAccessible(true);
                lensCreator = create;
            }
            Lens created = (Lens) lensCreator.invoke(null);
            if (!lensLogged) {
                lensLogged = true;
                Log.i("PaletteGlass", "AGSL liquid-glass lens ready");
            }
            return created;
        } catch (Throwable failure) {
            lensUnavailable = true;
            Log.w("PaletteGlass", "AGSL lens unavailable; using Canvas fallback", failure);
            return null;
        }
    }

    private static Lens directLens() {
        if (directLens == null && !lensUnavailable) directLens = createLens();
        return directLens;
    }

    static void draw(Canvas canvas, int windowX, int windowY, float l, float t, float r, float b,
                     float radius, float density, int accent, float accentAlpha, float press,
                     float strength) {
        draw(canvas, windowX, windowY, l, t, r, b, radius, density, accent, accentAlpha, press,
                strength, 0f, 0f, null, true);
    }

    static void draw(Canvas canvas, int windowX, int windowY, float l, float t, float r, float b,
                     float radius, float density, int accent, float accentAlpha, float press,
                     float strength, float touchX, float touchY, Lens ownLens) {
        draw(canvas, windowX, windowY, l, t, r, b, radius, density, accent, accentAlpha, press,
                strength, touchX, touchY, ownLens, true);
    }

    static void draw(Canvas canvas, int windowX, int windowY, float l, float t, float r, float b,
                     float radius, float density, int accent, float accentAlpha, float press,
                     float strength, float touchX, float touchY, Lens ownLens, boolean allowBackdrop) {
        if (r - l <= 0f || b - t <= 0f) return;
        float w = r - l, h = b - t;
        float minDim = Math.min(w, h);
        float rad = Math.min(radius, minDim * .5f);
        float fallbackLens = Math.min(FALLBACK_LENS_DP * density, minDim * .22f);
        PATH.rewind();
        PATH.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(PATH);

        Bitmap soft = allowBackdrop ? backdrop : null;
        Bitmap sharp = allowBackdrop ? (crispBackdrop != null ? crispBackdrop : soft) : null;
        boolean shader = false;
        float bevel = Math.min(12f * density, minDim * .18f);
        if (soft != null && sharp != null && spanW > 0f && spanH > 0f) {
            Lens lens = ownLens != null ? ownLens : directLens();
            if (lens != null) {
                float sx = sharp.getWidth() / spanW, sy = sharp.getHeight() / spanH;
                float ox = windowX - originX, oy = windowY - originY;
                lens.bind(sharp, soft, sx, sy, ox, oy);

                // Size-adaptive optics: pills use a crisp narrow band, while a tall sheet
                // gets a slightly deeper lens without swallowing its labels.
                float amount = Math.min(8.5f * density, minDim * .11f);
                float dispersion = .072f + .022f * press;
                float saturation = .86f + .04f * press;
                float brightness = .94f + .025f * press;
                float adaptive = .95f * Math.max(.35f, Math.min(1f, strength));
                float spec = .68f + .20f * press;
                lens.set(l, t, w, h, rad, bevel, amount, dispersion, saturation, brightness,
                        adaptive, spec, press, density, touchX, touchY);
                FILL.setShader(lens.shader());
                canvas.drawRect(l, t, r, b, FILL);
                FILL.setShader(null);
                shader = true;
            } else {
                // API 26–32 Canvas fallback. Crisp texture fills the magnified rim; the
                // softly diffused texture is clipped back into the inner face.
                float sx = sharp.getWidth() / spanW, sy = sharp.getHeight() / spanH;
                fillSource(SRC, sharp, sx, sy, windowX, windowY, l, t, r, b);
                float zx = w * .06f, zy = h * .075f;
                DST.set(l - zx, t - zy, r + zx, b + zy);
                canvas.drawBitmap(sharp, SRC, DST, BITMAP);

                if (fallbackLens > 0.5f && w > fallbackLens * 2.3f && h > fallbackLens * 2.3f) {
                    float inner = Math.max(0f, rad - fallbackLens);
                    INNER.rewind();
                    INNER.addRoundRect(l + fallbackLens, t + fallbackLens, r - fallbackLens,
                            b - fallbackLens, inner, inner, Path.Direction.CW);
                    canvas.save();
                    canvas.clipPath(INNER);
                    fillSource(SRC_IN, soft, soft.getWidth() / spanW,
                            soft.getHeight() / spanH, windowX, windowY, l, t, r, b);
                    DST.set(l, t, r, b);
                    canvas.drawBitmap(soft, SRC_IN, DST, BITMAP);
                    canvas.restore();
                }
            }
        } else {
            FILL.setShader(new LinearGradient(l, t, r, b, 0xe820232c, 0xdc0d0f15,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }

        // Neutral smoke undercoat is what turns a bright photo backdrop into a calm,
        // readable dark-mode glass. It stays translucent, so colour still drifts through.
        float smoke = Math.max(.35f, Math.min(1f, strength));
        FILL.setShader(new LinearGradient(l, t, l, b,
                new int[]{withAlpha(0xff11141b, .15f * smoke),
                        withAlpha(0xff090b10, .24f * smoke)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        if (accentAlpha > 0.001f) {
            FILL.setShader(new LinearGradient(l, t, l, b,
                    new int[]{withAlpha(accent, Math.min(1f, accentAlpha + .03f)),
                            withAlpha(accent, accentAlpha * .86f)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }

        // One restrained diagonal sheen and a low bottom shade give the surface depth.
        float sheenAlpha = (shader ? .032f : .065f) + .022f * press;
        FILL.setShader(new LinearGradient(l, t, l + w * .48f, t + h,
                new int[]{argb(sheenAlpha * strength), 0x00FFFFFF},
                new float[]{0f, .72f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        int shade = shader ? 0x10000000 : 0x36000000;
        FILL.setShader(new LinearGradient(l, b - h * .26f, l, b,
                new int[]{0x00000000, shade}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        // A single thin physical rim replaces the old double border/bubble treatment.
        STROKE.setStyle(Paint.Style.STROKE);
        STROKE.setAlpha(255);
        STROKE.setStrokeWidth(Math.max(1f, .50f * density));
        STROKE.setShader(new LinearGradient(l, t, l, b, RIM, new float[]{0f, .46f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawPath(PATH, STROKE);
        STROKE.setShader(null);

        if (press > 0.015f) {
            float inset = Math.max(1.5f * density, Math.min(bevel, minDim * .16f));
            if (w > inset * 2.4f && h > inset * 2.4f) {
                float inner = Math.max(0f, rad - inset);
                INNER.rewind();
                INNER.addRoundRect(l + inset, t + inset, r - inset, b - inset,
                        inner, inner, Path.Direction.CW);
                STROKE.setStrokeWidth(Math.max(.8f, .72f * density));
                STROKE.setColor(argb((.04f + .11f * press) * strength));
                canvas.drawPath(INNER, STROKE);
            }
        }
        canvas.restore();
    }

    /**
     * Embedded smoked-glass surface for controls that sit inside a larger glass sheet.
     * It deliberately avoids a second refraction lens and heavy rim, preventing the
     * "glass inside glass inside glass" demo look while retaining a translucent material.
     */
    static void drawEmbedded(Canvas canvas, float l, float t, float r, float b,
                             float radius, float density, int accent, float accentAlpha,
                             float press, float strength) {
        drawEmbedded(canvas, l, t, r, b, radius, density, accent, accentAlpha, press,
                strength, (l + r) * .5f, (t + b) * .5f);
    }

    static void drawEmbedded(Canvas canvas, float l, float t, float r, float b,
                             float radius, float density, int accent, float accentAlpha,
                             float press, float strength, float touchX, float touchY) {
        if (r - l <= 0f || b - t <= 0f) return;
        float minDim = Math.min(r - l, b - t);
        float rad = Math.min(radius, minDim * .5f);
        PATH.rewind();
        PATH.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(PATH);

        float surface = Math.max(.45f, Math.min(1f, strength));
        FILL.setShader(new LinearGradient(l, t, l, b,
                new int[]{withAlpha(0xff171b24, .19f * surface),
                        withAlpha(0xff090b10, .29f * surface)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        if (accentAlpha > 0.001f) {
            FILL.setShader(new LinearGradient(l, t, l, b,
                    new int[]{withAlpha(accent, Math.min(1f, accentAlpha + .04f)),
                            withAlpha(accent, accentAlpha * .84f)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }

        float sheen = (accentAlpha > .01f ? .14f : .045f) + .055f * press;
        FILL.setShader(new LinearGradient(l, t, l + (r - l) * .42f, t + (b - t) * .72f,
                new int[]{argb(sheen * strength), 0x00FFFFFF}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        FILL.setShader(new LinearGradient(l, b - (b - t) * .30f, l, b,
                new int[]{0x00000000, accentAlpha > .01f ? 0x26000000 : 0x16000000},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, FILL);
        FILL.setShader(null);

        STROKE.setStyle(Paint.Style.STROKE);
        STROKE.setAlpha(255);
        STROKE.setStrokeWidth(Math.max(1f, (accentAlpha > .01f ? .62f : .44f) * density));
        STROKE.setShader(new LinearGradient(l, t, l, b,
                accentAlpha > .01f
                        ? new int[]{0x5cffffff, 0x08ffffff, 0x1cffffff}
                        : new int[]{0x24ffffff, 0x00ffffff, 0x0bffffff},
                new float[]{0f, .48f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(PATH, STROKE);
        STROKE.setShader(null);

        if (press > .015f) {
            float cx = Math.max(l, Math.min(r, touchX));
            float cy = Math.max(t, Math.min(b, touchY));
            float glowRadius = Math.max(r - l, b - t) * .72f;
            FILL.setShader(new RadialGradient(cx, cy, Math.max(1f, glowRadius),
                    new int[]{argb(.16f * press * strength), argb(.055f * press * strength),
                            0x00FFFFFF},
                    new float[]{0f, .48f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, r, b, FILL);
            FILL.setShader(null);
        }
        canvas.restore();
    }
    private static void fillSource(Rect out, Bitmap bitmap, float sx, float sy,
                                   int windowX, int windowY, float l, float t, float r, float b) {
        int bw = bitmap.getWidth(), bh = bitmap.getHeight();
        int left = Math.round((windowX + l - originX) * sx);
        int top = Math.round((windowY + t - originY) * sy);
        int right = Math.round((windowX + r - originX) * sx);
        int bottom = Math.round((windowY + b - originY) * sy);
        if (right <= left) right = left + 1;
        if (bottom <= top) bottom = top + 1;
        out.set(Math.max(0, Math.min(bw - 1, left)), Math.max(0, Math.min(bh - 1, top)),
                Math.max(1, Math.min(bw, right)), Math.max(1, Math.min(bh, bottom)));
        if (out.right <= out.left) out.right = Math.min(bw, out.left + 1);
        if (out.bottom <= out.top) out.bottom = Math.min(bh, out.top + 1);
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
