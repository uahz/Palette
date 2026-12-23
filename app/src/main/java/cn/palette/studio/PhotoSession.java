package cn.palette.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Worker owns the GL context. The UI never queues a backlog of renders during gestures. */
final class PhotoSession {
    interface Listener {
        void loaded(Uri uri, Bitmap original, int[] auto);
        void preview(Bitmap result, boolean finalPass);
        void thumbnails(Bitmap[] result);
        void saved(Uri location, int width, int height, boolean png);
        void error(String message, boolean blocking);
    }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Context context;
    private final PhotoEngine engine = new PhotoEngine();
    private final Listener listener;
    private Bitmap original, quick;
    private Uri source;
    private boolean rendering, closed;
    private Request pending;
    private int generation, thumbVersion;

    private static final class Request {
        final int[] values, hsl;
        final byte[] lut;
        final int filter, mix;
        final Bitmap bitmap;
        final boolean finalPass;
        Request(EditState s, Bitmap bitmap, boolean finalPass) {
            values = s.effective();
            hsl = s.effectiveHsl();
            lut = s.curveLut();
            filter = s.filter;
            mix = s.filterStrength;
            this.bitmap = bitmap;
            this.finalPass = finalPass;
        }
    }

    PhotoSession(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    private static Bitmap scale(Bitmap src, int edge) {
        int w = src.getWidth(), h = src.getHeight();
        float factor = (float) edge / Math.max(w,h);
        if (factor >= 1) return src;
        return Bitmap.createScaledBitmap(src, Math.max(1,Math.round(w*factor)),
                Math.max(1,Math.round(h*factor)),true);
    }

    void load(Uri uri) {
        int ticket = ++generation;
        thumbVersion++;
        pending = null;
        worker.execute(() -> {
            try {
                Bitmap photo = PhotoIO.load(context, uri, 1600, 2_200_000);
                Bitmap fast = scale(photo,768);
                int[] auto = PhotoEngine.autoValues(photo);
                ui.post(() -> {
                    if (closed || generation != ticket) return;
                    original = photo;
                    source = uri;
                    quick = fast;
                    listener.loaded(uri,photo,auto);
                });
            } catch (IOException exception) {
                boolean lowMemory = exception.getCause() instanceof OutOfMemoryError;
                fail(lowMemory ? "内存不足，请选择尺寸较小的照片" : "无法打开照片，请换一张图片重试",
                        exception, true);
            } catch (RuntimeException | OutOfMemoryError exception) {
                fail("无法打开照片，请换一张图片重试", exception, true);
            }
        });
    }

    void preview(EditState state, boolean interactive) {
        if (original == null || closed) return;
        pending = new Request(state,interactive ? quick : original,!interactive);
        if (!rendering) runNext();
    }

    private void runNext() {
        if (closed || pending == null) return;
        Request job = pending;
        boolean finalPass = job.finalPass;
        int ticket = generation;
        pending = null;
        rendering = true;
        worker.execute(() -> {
            Bitmap output = null;
            try {
                output = engine.render(job.bitmap, job.values, job.filter, job.mix, job.hsl, job.lut);
            } catch (RuntimeException | OutOfMemoryError ex) {
                fail("无法生成预览，请重试或换一张照片", ex, false);
            }
            Bitmap result = output;
            ui.post(() -> {
                rendering = false;
                if (closed) return;
                if (result != null && ticket == generation) listener.preview(result, finalPass);
                runNext();
            });
        });
    }

    void thumbnails(EditState state) {
        if (original == null || closed) return;
        int ticket = ++thumbVersion;
        EditState snap = new EditState(state);
        Bitmap photo = original;
        worker.execute(() -> {
            try {
                Bitmap small = scale(photo,192);
                int[] values = snap.effective(), hsl = snap.effectiveHsl();
                byte[] lut = snap.curveLut();
                Bitmap[] results = new Bitmap[EditState.FILTERS.length];
                for (int i=0; i<results.length; i++) {
                    Bitmap filtered = engine.render(small,values,i,100,hsl,lut);
                    results[i] = PhotoCanvas.exportCrop(filtered,snap);
                    if (results[i] != filtered) filtered.recycle();
                }
                ui.post(() -> {
                    if (!closed && thumbVersion == ticket) listener.thumbnails(results);
                });
            } catch (RuntimeException | OutOfMemoryError ex) {
                Log.w("Palette","Unable to generate thumbnails",ex);
            }
        });
    }

    private static final long MIN_SAVE_PIXELS = 4_000_000L;

    void save(EditState state) {
        EditState snap = new EditState(state);
        Uri photo = source;
        worker.execute(() -> {
            long memory = Runtime.getRuntime().maxMemory();
            long pixels = Math.min(24_000_000L, Math.max(MIN_SAVE_PIXELS, memory / 18));
            for (int attempt = 0; ; attempt++) {
                Bitmap sourceBitmap = null, result = null, output = null;
                try {
                    sourceBitmap = PhotoIO.load(context, photo, 8192, pixels);
                    boolean png = sourceBitmap.hasAlpha();
                    int[] values = snap.effective();
                    if ((snap.filter == 0 || snap.filterStrength == 0)
                            && Arrays.equals(values, new int[EditState.TOOLS.length]) && !snap.hslChanged()
                            && !snap.curveChanged())
                        result = sourceBitmap;
                    else {
                        result = engine.render(sourceBitmap, values, snap.filter, snap.filterStrength,
                                snap.effectiveHsl(), snap.curveLut());
                        sourceBitmap.recycle();
                    }
                    output = PhotoCanvas.exportCrop(result, snap);
                    if (output != result) result.recycle();
                    Uri location = PhotoIO.save(context, output, png);
                    int width = output.getWidth(), height = output.getHeight();
                    ui.post(() -> { if (!closed) listener.saved(location, width, height, png); });
                    return;
                } catch (OutOfMemoryError out) {
                    // Low-memory devices: retry at a smaller working size before giving up.
                    if (attempt >= 2 || pixels <= MIN_SAVE_PIXELS) {
                        fail("保存失败：内存不足，请关闭其他应用或换一张较小的照片", out, true);
                        return;
                    }
                    pixels = Math.max(MIN_SAVE_PIXELS, pixels / 2);
                } catch (IOException | RuntimeException ex) {
                    if (ex.getCause() instanceof OutOfMemoryError) {
                        if (attempt >= 2 || pixels <= MIN_SAVE_PIXELS) {
                            fail("保存失败：内存不足，请关闭其他应用或换一张较小的照片", ex, true);
                            return;
                        }
                        pixels = Math.max(MIN_SAVE_PIXELS, pixels / 2);
                    } else {
                        fail("保存失败，请检查可用空间和照片访问权限", ex, true);
                        return;
                    }
                } finally {
                    if (sourceBitmap != null && !sourceBitmap.isRecycled()) sourceBitmap.recycle();
                    if (result != null && !result.isRecycled()) result.recycle();
                    if (output != null && !output.isRecycled()) output.recycle();
                }
            }
        });
    }
    private void fail(String message, Throwable err, boolean blocking) {
        Log.e("Palette",message,err);
        ui.post(() -> { if (!closed) listener.error(message,blocking); });
    }

    void close() {
        closed=true;
        pending=null;
        worker.execute(engine::close);
        worker.shutdown();
    }
}
