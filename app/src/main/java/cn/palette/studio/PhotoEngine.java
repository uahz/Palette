package cn.palette.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLUtils;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES20.*;

/** One instance per render thread. No context or GL resources are needed for a neutral edit. */
public final class PhotoEngine implements AutoCloseable {
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private final int[] textures = new int[3];
    private final FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
    private ByteBuffer pixels;
    private int program, maxEdge, outputW, outputH, inputW, inputH;
    private int tone, levels, color, details, radii, look, texCoords, frame, finish, curveLoc;
    private final int[] hslLoc = new int[8];
    private WeakReference<Bitmap> uploaded = new WeakReference<>(null);
    private int generation;

    /** Histogram on a small proxy so automatic correction stays inexpensive even for large photos. */
    public static int[] autoValues(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int sw = Math.min(144, w), sh = Math.min(144, h);
        Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
        int[] samples = new int[sw * sh], hist = new int[256], values = new int[17];
        small.getPixels(samples, 0, sw, 0, 0, sw, sh);
        if (small != src) small.recycle();
        int count = 0, sum = 0, chroma = 0;
        for (int pixel : samples) {
            if ((pixel >>> 24) < 128) continue;
            int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
            int l = (54 * r + 183 * g + 19 * b + 128) >> 8;
            hist[l]++;
            count++;
            sum += l;
            chroma += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        }
        if (count == 0) return values;
        int low = percentile(hist, count, 2), mid = percentile(hist, count, 50);
        int high = percentile(hist, count, 98);
        int center = (2 * sum / count + mid) / 3;
        // Keep the character of high-key and low-key scenes. Recover both ends independently.
        values[0] = clamp(Math.round((116 - center) * .28f), -22, 27);
        values[1] = clamp(17 + (124 - center) / 9, 10, 30);
        values[2] = -clamp((high - 196) / 2, 0, 29);
        values[3] = clamp((53 - low) / 4 + (135 - center) / 9, 0, 23);
        values[4] = clamp((223 - high + low) / 8, -3, 17);
        values[6] = clamp(low / 4, 0, 10);
        values[8] = clamp(21 - chroma / count / 7, 3, 20);
        return values;
    }

    private static int percentile(int[] hist, int count, int percent) {
        int remaining = (count * percent + 99) / 100;
        for (int i = 0; i < hist.length; i++) if ((remaining -= hist[i]) <= 0) return i;
        return 255;
    }

    private static int clamp(int x, int lo, int hi) {
        return Math.max(lo, Math.min(x, hi));
    }

    public Bitmap render(Bitmap src, int[] values, int filterIndex, int strength, int[] hsl,
                       byte[] curveLut) {
        if (values.length != 17) throw new IllegalArgumentException("Expected 17 adjustments");
        if (hsl != null && hsl.length != 24) throw new IllegalArgumentException("Expected 24 HSL controls");
        boolean curves = curveLut != null;
        if (curves && curveLut.length != 1024) throw new IllegalArgumentException("Expected 1024 LUT bytes");
        int filter = clamp(filterIndex, 0, 9);
        float mix = filter == 0 ? 0 : clamp(strength, 0, 100) * .01f;
        boolean changed = mix != 0;
        float[] a = new float[17];
        for (int i = 0; i < a.length; i++) {
            a[i] = clamp(values[i], i < 11 ? -100 : 0, 100) * .01f;
            changed |= a[i] != 0;
        }
        float[] band = new float[24];
        boolean bands = false;
        if (hsl != null) for (int i = 0; i < band.length; i++) {
            band[i] = clamp(hsl[i], -100, 100) * .01f;
            bands |= band[i] != 0;
        }
        if (!changed && !bands && !curves) {
            Bitmap copy = src.copy(Bitmap.Config.ARGB_8888, true);
            if (copy == null) throw new OutOfMemoryError("Could not copy photo");
            return copy;
        }

        try {
            if (program == 0) open();
            int w = src.getWidth(), h = src.getHeight();
            float radius = Math.min(4f, Math.max(1f, Math.max(w, h) / 1536f));
            glUniform4fv(tone, 1, a, 0);
            glUniform4fv(levels, 1, a, 4);
            glUniform4fv(color, 1, a, 8);
            glUniform3f(details, a[12], a[13], a[14]);
            // Nearest filtering has no defined tie-break between two texels. Resolve
            // each distance before normalizing by the (different) texture widths.
            if (src.hasAlpha()) {
                glUniform3f(radii, Math.round(radius), Math.round(2f * radius), Math.round(5.5f * radius));
            } else {
                glUniform3f(radii, radius, 2f * radius, 5.5f * radius);
            }
            int family = filter <= 0 ? 0 : filter <= 3 ? 1 : filter <= 6 ? 2 : filter - 4;
            int warmth = filter == 2 || filter == 5 ? 1 : filter == 3 || filter == 6 ? -1 : 0;
            glUniform3f(look, family, warmth, mix);
            glUniform4f(finish, a[15], curves ? 1f : 0f, a[16], bands ? 1f : 0f);
            if (bands) for (int i = 0; i < 8; i++) {
                glUniform3f(hslLoc[i], band[i * 3], band[i * 3 + 1], band[i * 3 + 2]);
            }
            if (curves) uploadCurve(curveLut);
            return renderTiles(src, w, h, (int) Math.ceil(radius * 6f) + 1);
        } catch (RuntimeException | OutOfMemoryError ex) {
            close(); // A later, smaller render can create a fresh context.
            throw ex;
        }
    }

    private Bitmap renderTiles(Bitmap src, int w, int h, int border) {
        boolean direct = w <= maxEdge && h <= maxEdge && w * (long) h <= 2_500_000
                && src.getConfig() == Bitmap.Config.ARGB_8888 && src.getRowBytes() == w * 4;
        // Uniform tile sizes let us reuse all buffers. Only the last row/column may overlap.
        int edge = Math.min(1024, maxEdge - 2 * border);
        int tw = direct ? w : ceilDiv(w, ceilDiv(w, edge));
        int th = direct ? h : ceilDiv(h, ceilDiv(h, edge));
        int iw = Math.min(w, tw + 2 * border), ih = Math.min(h, th + 2 * border);
        prepareOutput(tw, th);
        // Bilinear filtering can mix tiny fractions of adjacent texels on GPUs with
        // limited subpixel precision. Sample transparent originals at exact texel centres
        // to preserve the full alpha plane, including hair and anti-aliased edges.
        int mode = src.hasAlpha() ? GL_NEAREST : GL_LINEAR;
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, mode);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, mode);

        Bitmap dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true,
                ColorSpace.get(ColorSpace.Named.SRGB));
        dst.setDensity(src.getDensity());
        Bitmap patch = null, result = null;
        boolean success = false;
        try {
            if (direct) {
                if (uploaded.get() != src || generation != src.getGenerationId()) {
                    upload(src);
                    uploaded = new WeakReference<>(src);
                    generation = src.getGenerationId();
                }
                draw(dst, 0, 0, 0, 0, w, h);
            } else {
                uploaded.clear();
                patch = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888);
                result = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
                Canvas in = new Canvas(patch), out = new Canvas(dst);
                Rect patchBounds = new Rect(0, 0, iw, ih), bounds = new Rect();
                Paint replace = new Paint();
                replace.setFilterBitmap(false);
                replace.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
                for (int row = 0; row < h; row += th) {
                    for (int col = 0; col < w; col += tw) {
                        int x = Math.min(col, w - tw), y = Math.min(row, h - th);
                        int sx = clamp(x - border, 0, w - iw), sy = clamp(y - border, 0, h - ih);
                        bounds.set(sx, sy, sx + iw, sy + ih);
                        in.drawBitmap(src, bounds, patchBounds, replace);
                        upload(patch);
                        draw(result, x - sx, y - sy, x, y, w, h);
                        bounds.set(x, y, x + tw, y + th);
                        out.drawBitmap(result, null, bounds, replace);
                    }
                }
            }
            success = true;
            return dst;
        } finally {
            if (patch != null) patch.recycle();
            if (result != null) result.recycle();
            if (!success) dst.recycle();
        }
    }

    private static int ceilDiv(int size, int part) {
        return 1 + (size - 1) / part;
    }

    private void prepareOutput(int w, int h) {
        if (w == outputW && h == outputH) return;
        glBindTexture(GL_TEXTURE_2D, textures[1]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[1], 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Unavailable photo framebuffer");
        glViewport(0, 0, w, h);
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        if (pixels == null || pixels.capacity() < w * h * 4)
            pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        outputW = w;
        outputH = h;
    }

    private void upload(Bitmap bitmap) {
        if (bitmap.getWidth() != inputW || bitmap.getHeight() != inputH) {
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
            inputW = bitmap.getWidth();
            inputH = bitmap.getHeight();
        } else {
            GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bitmap);
        }
    }

    private void draw(Bitmap dst, int offsetX, int offsetY, int x, int y, int w, int h) {
        // Android ARGB_8888 storage and GL_RGBA bytes match. Uploaded row 0 is GL row 0,
        // and glReadPixels returns that same row first; no vertical flip or channel swap.
        glUniform4f(texCoords, 1f / inputW, 1f / inputH, offsetX, offsetY);
        glUniform4f(frame, 1f / w, 1f / h, x, y);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        pixels.clear();
        glReadPixels(0, 0, outputW, outputH, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        int error = glGetError();
        if (error != GL_NO_ERROR) throw new IllegalStateException("GL error " + error);
        pixels.rewind();
        dst.copyPixelsFromBuffer(pixels);
    }

    private void open() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2], count = new int[1];
        checkEgl(EGL14.eglInitialize(display, version, 0, version, 1));
        EGLConfig[] config = new EGLConfig[1];
        int[] spec = { EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE };
        checkEgl(EGL14.eglChooseConfig(display, spec, 0, config, 0, 1, count, 0) && count[0] > 0);
        int[] attrs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT, attrs, 0);
        checkEgl(context != EGL14.EGL_NO_CONTEXT);
        int[] size = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
        surface = EGL14.eglCreatePbufferSurface(display, config[0], size, 0);
        checkEgl(surface != EGL14.EGL_NO_SURFACE);
        checkEgl(EGL14.eglMakeCurrent(display, surface, surface, context));

        glGetIntegerv(GL_MAX_TEXTURE_SIZE, count, 0);
        maxEdge = Math.min(count[0], 2048);
        glGetShaderPrecisionFormat(GL_FRAGMENT_SHADER, GL_HIGH_FLOAT, version, 0, count, 0);
        if (count[0] < 16) maxEdge = Math.min(maxEdge, 512);
        program = glCreateProgram();
        attach(GL_VERTEX_SHADER, "attribute vec2 pos; void main(){ gl_Position=vec4(pos,0.,1.); }");
        attach(GL_FRAGMENT_SHADER, SHADER);
        glBindAttribLocation(program, 0, "pos");
        glLinkProgram(program);
        glGetProgramiv(program, GL_LINK_STATUS, count, 0);
        if (count[0] == 0) throw new IllegalStateException(glGetProgramInfoLog(program));
        glUseProgram(program);
        quad.rewind();
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, quad);
        glEnableVertexAttribArray(0);
        glDisable(GL_DITHER);
        tone = glGetUniformLocation(program, "tone");
        levels = glGetUniformLocation(program, "levels");
        color = glGetUniformLocation(program, "color");
        details = glGetUniformLocation(program, "details");
        radii = glGetUniformLocation(program, "radii");
        look = glGetUniformLocation(program, "look");
        texCoords = glGetUniformLocation(program, "texCoords");
        frame = glGetUniformLocation(program, "frame");
        finish = glGetUniformLocation(program, "finish");
        for (int i = 0; i < hslLoc.length; i++) hslLoc[i] = glGetUniformLocation(program, "hsl" + i);
        glGenTextures(3, textures, 0);
        for (int tex : textures) {
            glBindTexture(GL_TEXTURE_2D, tex);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        }
        // textures[2] is the 256x1 tone-curve lookup sampled on texture unit 1.
        glBindTexture(GL_TEXTURE_2D, textures[2]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 256, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        curveLoc = glGetUniformLocation(program, "curveLut");
        glUniform1i(curveLoc, 1);
        glActiveTexture(GL_TEXTURE0);
        glGenFramebuffers(1, count, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, count[0]);
    }

    private void uploadCurve(byte[] lut) {
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, textures[2]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 256, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                ByteBuffer.wrap(lut));
        glActiveTexture(GL_TEXTURE0);
    }

    private static void checkEgl(boolean ok) {
        if (!ok) throw new IllegalStateException("EGL error " + EGL14.eglGetError());
    }

    private void attach(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        int[] status = new int[1];
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(glGetShaderInfoLog(shader));
        glAttachShader(program, shader);
        glDeleteShader(shader);
    }

    @Override public void close() {
        if (display == EGL14.EGL_NO_DISPLAY) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
        EGL14.eglTerminate(display);
        EGL14.eglReleaseThread();
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        surface = EGL14.EGL_NO_SURFACE;
        program = outputW = outputH = inputW = inputH = 0;
        uploaded.clear();
        pixels = null;
    }

    private static final String SHADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            uniform highp sampler2D photo;
            #else
            precision mediump float;
            uniform mediump sampler2D photo;
            #endif
            uniform vec4 texCoords, frame; // inverse dimensions, origin offset
            uniform vec4 tone;            // exposure, brilliance, highlights, shadows
            uniform vec4 levels;          // contrast, brightness, black point, saturation
            uniform vec4 color;           // vibrance, warmth, tint, sharpness
            uniform vec3 details;         // definition, noise reduction, vignette
            uniform vec3 radii;           // pixel distances for fine and wide detail samples
            uniform vec3 look;            // filter family, warmth, strength
            uniform vec4 finish;          // grain, curve enabled, dehaze, HSL enabled
            uniform lowp sampler2D curveLut;
            uniform vec3 hsl0, hsl1, hsl2, hsl3, hsl4, hsl5, hsl6, hsl7; // band hue, saturation, luminance

            float luma(vec3 c) { return dot(c, vec3(.2126, .7152, .0722)); }

            float hash21(vec2 p) {
                return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
            }

            vec3 readColor(vec2 uv) {
                vec4 s = texture2D(photo, uv);
                return s.rgb / max(s.a, .00392);
            }

            vec4 neighbor(vec3 c, vec2 uv) {
                vec3 p = readColor(uv);
                vec3 d = p - c;
                float weight = 1.0 - smoothstep(.003, .105, dot(d,d));
                return vec4(p * weight, weight);
            }

            float surround(vec2 uv, vec2 d) {
                return .25 * (luma(readColor(uv + d)) + luma(readColor(uv - d))
                            + luma(readColor(uv + vec2(d.x, -d.y)))
                            + luma(readColor(uv + vec2(-d.x, d.y))));
            }

            vec3 textureDetail(vec3 c, vec2 uv) {
                vec2 stepSize = texCoords.xy * radii.x;
                if (details.y > .0) {
                    vec2 x = vec2(stepSize.x, .0), y = vec2(.0, stepSize.y);
                    vec4 sum = vec4(c, 1.)
                        + neighbor(c, uv + x) + neighbor(c, uv - x)
                        + neighbor(c, uv + y) + neighbor(c, uv - y)
                        + neighbor(c, uv + x + y) + neighbor(c, uv - x - y)
                        + neighbor(c, uv + x - y) + neighbor(c, uv - x + y);
                    c = mix(c, sum.rgb / sum.a, details.y);
                }
                float value = luma(c);
                float delta = .0;
                if (color.w > .0) {
                    float edge = value - surround(uv, stepSize);
                    delta += 1.45 * color.w * clamp(edge, -.125, .125);
                }
                if (details.x > .0) {
                    float local = .5 * (surround(uv, texCoords.xy * radii.zy)
                                      + surround(uv, texCoords.xy * radii.yz));
                    float midtones = value * (1. - value);
                    delta += details.x * 3.4 * midtones * clamp(value - local, -.2, .2);
                }
                return clamp(c + delta, .0, 1.);
            }

            // Keep the derivative below one so even full negative adjustments stay monotonic.
            float shadowWeight(float y) {
                return (1. - y) * (1. - y) * (.052 + 1.03 * y);
            }

            vec3 applyTone(vec3 c) {
                // Positive exposure rolls off near white; negative exposure scales all channels.
                float gain = exp2(tone.x);
                c *= gain / (1. + .92 * max(.0, gain - 1.) * c);
                float y = clamp(luma(c), .0, 1.);
                float brilliance = .68 * shadowWeight(y) - .48 * shadowWeight(1.-y) + .32 * y * (1.-y);
                float adjusted = clamp(y + tone.y * brilliance, .0, 1.);
                adjusted = clamp(adjusted + tone.z * shadowWeight(1.-adjusted), .0, 1.);
                adjusted = clamp(adjusted + tone.w * shadowWeight(adjusted), .0, 1.);
                adjusted = clamp(adjusted + levels.x * .75 * (adjusted - .46), .0, 1.);
                float midtones = 4. * adjusted * (1. - adjusted);
                adjusted = clamp(adjusted + levels.y * (.16 + .21 * midtones), .0, 1.);
                adjusted -= levels.z * .22 * (1. - adjusted) * (1. - adjusted);
                return clamp(c + (adjusted - y), .0, 1.);
            }

            vec3 applyColor(vec3 c) {
                vec3 whiteBalance = vec3(.19, .014, -.21) * color.y
                                  + vec3(.123, -.135, .108) * color.z;
                c = clamp(c + whiteBalance * smoothstep(.0, .58, luma(c)), .0, 1.);
                float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
                float warmSkin = smoothstep(.01, .14, c.r - c.g) * smoothstep(.0, .1, c.g - c.b);
                float vibrance = (1. - smoothstep(.0, .84, chroma)) * (1. - .55 * warmSkin);
                float saturation = (1. + levels.w) * (1. + color.x * vibrance) * (1. + tone.y * .135);
                return clamp(mix(vec3(luma(c)), c, saturation), .0, 1.);
            }

            vec3 applyFilter(vec3 c) {
                if (look.z <= .0) return c;
                vec3 f;
                if (look.x < 2.5) {
                    vec3 curve = smoothstep(vec3(.0), vec3(1.), c);
                    if (look.x < 1.5) {
                        f = mix(c, curve, .28);
                        f = mix(vec3(luma(f)), f, 1.28) + .125 * f * (1. - f);
                    } else {
                        f = mix(c, curve, .76);
                        f = mix(vec3(luma(f)), f, .72) * .96 - .024;
                        f += vec3(-.018, .007, .055) * (1. - luma(f));
                    }
                    f += look.y * vec3(.095, .013, -.112) * (.42 + .58 * smoothstep(.0,.5,luma(c)));
                } else if (look.x < 3.5) {
                    float mono = dot(c, vec3(.31, .58, .11));
                    f = vec3(mix(mono, smoothstep(.0, 1., mono), .28));
                } else if (look.x < 4.5) {
                    float silver = dot(c, vec3(.25, .54, .21));
                    f = vec3(.061 + .893 * pow(silver, .84));
                } else {
                    float noir = dot(c, vec3(.37, .54, .09));
                    f = vec3(smoothstep(.13, .9, noir));
                }
                return mix(c, clamp(f, .0, 1.), look.z);
            }

            vec3 applyCurve(vec3 c) {
                return vec3(texture2D(curveLut, vec2(c.r, .5)).r,
                            texture2D(curveLut, vec2(c.g, .5)).g,
                            texture2D(curveLut, vec2(c.b, .5)).b);
            }

            vec3 applyDehaze(vec3 c) {
                float d = finish.z;
                float k = d * .18;
                c = clamp((c - k) / max(1. - k, .25), .0, 1.);
                return clamp(mix(vec3(luma(c)), c, 1. + d * .18), .0, 1.);
            }

            vec3 rgbToHsl(vec3 c) {
                float mx = max(c.r, max(c.g, c.b));
                float mn = min(c.r, min(c.g, c.b));
                float l = (mx + mn) * .5;
                float d = mx - mn;
                float h = .0;
                float s = .0;
                if (d > .0001) {
                    s = d / max(1. - abs(2. * l - 1.), .0001);
                    if (mx == c.r) h = mod((c.g - c.b) / d, 6.);
                    else if (mx == c.g) h = (c.b - c.r) / d + 2.;
                    else h = (c.r - c.g) / d + 4.;
                    h /= 6.;
                }
                return vec3(h, clamp(s, .0, 1.), l);
            }

            float hueChannel(float p, float q, float t) {
                t = fract(t);
                if (t < .1666667) return p + (q - p) * 6. * t;
                if (t < .5) return q;
                if (t < .6666667) return p + (q - p) * (.6666667 - t) * 6.;
                return p;
            }

            vec3 hslToRgb(vec3 c) {
                if (c.y <= .0001) return vec3(c.z);
                float q = c.z < .5 ? c.z * (1. + c.y) : c.z + c.y - c.z * c.y;
                float p = 2. * c.z - q;
                return vec3(hueChannel(p, q, c.x + .3333333), hueChannel(p, q, c.x),
                            hueChannel(p, q, c.x - .3333333));
            }

            float bandWeight(float h, float center, float width) {
                float d = abs(h - center);
                d = min(d, 1. - d);
                return max(.0, 1. - d / width);
            }

            vec3 applyHsl(vec3 c) {
                vec3 t = rgbToHsl(c);
                float w0 = bandWeight(t.x, .0, .085);
                float w1 = bandWeight(t.x, .0833, .085);
                float w2 = bandWeight(t.x, .1667, .13);
                float w3 = bandWeight(t.x, .3333, .13);
                float w4 = bandWeight(t.x, .5, .13);
                float w5 = bandWeight(t.x, .6667, .11);
                float w6 = bandWeight(t.x, .7639, .085);
                float w7 = bandWeight(t.x, .875, .085);
                float total = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7;
                if (total <= .0001) return c;
                vec3 shift = (hsl0 * w0 + hsl1 * w1 + hsl2 * w2 + hsl3 * w3
                            + hsl4 * w4 + hsl5 * w5 + hsl6 * w6 + hsl7 * w7) / total;
                t.x = fract(t.x + shift.x * .085);
                t.y = clamp(t.y * (1. + shift.y * .85), .0, 1.);
                t.z = clamp(t.z + shift.z * .22 * (1. - abs(2. * t.z - 1.) * .55), .0, 1.);
                return hslToRgb(t);
            }

            void main() {
                vec2 uv = (gl_FragCoord.xy + texCoords.zw) * texCoords.xy;
                vec4 source = texture2D(photo, uv);
                vec3 c = source.rgb / max(source.a, .00392);
                if (color.w + details.x + details.y > .0) c = textureDetail(c, uv);
                if (finish.z > .0) c = applyDehaze(c);
                c = applyTone(c);
                c = applyColor(c);
                if (finish.y > .5) c = applyCurve(c);
                if (finish.w > .5) c = applyHsl(c);
                c = applyFilter(c);
                vec2 radial = ((gl_FragCoord.xy + frame.zw) * frame.xy) * 2. - 1.;
                c *= 1. - .78 * details.z * smoothstep(.16, 1.92, dot(radial, radial));
                if (finish.x > .0) {
                    // frame.zw is the tile origin in the full image, so grain never shifts per tile.
                    vec2 cell = floor((gl_FragCoord.xy + frame.zw) * .8);
                    float noise = hash21(cell) + hash21(cell + 31.7) - 1.;
                    float weight = .35 + .65 * (1. - clamp(luma(c), .0, 1.));
                    c += noise * finish.x * .1 * weight;
                }
                c = clamp(c, .0, 1.);
                gl_FragColor = vec4(c * source.a, source.a);
            }
            """;
}
