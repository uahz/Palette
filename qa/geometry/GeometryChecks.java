package cn.palette.studio;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.test.mock.MockContentResolver;
import android.test.mock.MockContext;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Run with run.ps1 on a dedicated Android emulator, outside the installed application. */
@SuppressWarnings("deprecation")
public final class GeometryChecks {
    private static final class FilesOnly extends MockContext {
        private final ContentResolver resolver = new MockContentResolver(this);
        @Override public String getPackageName() { return "cn.palette.geometry"; }
        @Override public String getOpPackageName() { return getPackageName(); }
        @Override public ApplicationInfo getApplicationInfo() {
            ApplicationInfo info = new ApplicationInfo();
            info.targetSdkVersion = Build.VERSION.SDK_INT;
            return info;
        }
        @Override public ContentResolver getContentResolver() { return resolver; }
    }

    private static final Context context = new FilesOnly();
    private final File file;
    private interface Check { String run() throws Exception; }

    private GeometryChecks(String path) {
        file = new File(path);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void writePng(int w, int h) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.BLUE);
        try (FileOutputStream out = new FileOutputStream(file)) {
            check(b.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG encoding");
        } finally {
            b.recycle();
        }
    }

    private void expectSize(int side, int pixels, int w, int h) throws Exception {
        Bitmap decoded = PhotoIO.load(context, Uri.fromFile(file), side, pixels);
        check(decoded.getWidth() == w && decoded.getHeight() == h, "decoded " + decoded.getWidth()
                + "x" + decoded.getHeight() + ", expected " + w + "x" + h);
        check(decoded.getConfig() == Bitmap.Config.ARGB_8888 && decoded.getPixel(0, 0) == Color.BLUE,
                "software blue image");
        decoded.recycle();
    }

    private String budget() throws Exception {
        Method fit = PhotoIO.class.getDeclaredMethod("fit", int.class, int.class, int.class, long.class);
        fit.setAccessible(true);
        Random random = new Random(722);
        for (int i = 0; i < 20_000; i++) {
            int W = random.nextInt(160000) + 1, H = random.nextInt(160000) + 1;
            int edge = random.nextInt(8192) + 1;
            long pixels = random.nextInt(24_000_000) + 1;
            Size dim = (Size) fit.invoke(null, W, H, edge, pixels);
            int w = dim.getWidth(), h = dim.getHeight();
            check(w <= Math.min(W, edge) && h <= Math.min(H, edge) && w >= 1 && h >= 1
                    && (long) w * h <= pixels, "fit bounds");
        }
        writePng(800, 600);
        expectSize(1600, 2200000, 800, 600);
        expectSize(400, 2200000, 400, 300);
        expectSize(1600, 30000, 200, 150);
        expectSize(320, 120000, 320, 240);
        return "20000 dimension budgets, 4 real PNG decodes";
    }

    private String extreme() throws Exception {
        for (int[] c : new int[][]{
                {1, 8191, 1, 1600}, {8191, 1, 1600, 1}, {13, 5200, 4, 1600},
                {6400, 16, 1600, 4}, {1, 1, 1, 1}, {32, 31, 32, 31}
        }) {
            writePng(c[0], c[1]);
            expectSize(1600, 2200000, c[2], c[3]);
            expectSize(8192, 1, 1, 1);
        }
        return "6 aspect ratios, including 8191:1 and 1:8191, 12 real PNG decodes";
    }

    private String orientations() throws Exception {
        int[][] corners = {{0,1,2,3}, {1,0,3,2}, {3,2,1,0}, {2,3,0,1},
                {0,2,1,3}, {2,0,3,1}, {3,1,2,0}, {1,3,0,2}};
        int[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        Bitmap sample = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 96; x++) {
            sample.setPixel(x, y, colors[(y / 32) * 2 + x / 48]);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        check(sample.compress(Bitmap.CompressFormat.JPEG, 99, out), "JPEG encoding");
        sample.recycle();
        byte[] jpeg = out.toByteArray();
        Method legacy = PhotoIO.class.getDeclaredMethod("decodeLegacy",
                Context.class, Uri.class, int.class, long.class);
        legacy.setAccessible(true);
        for (int tag = 1; tag <= 8; tag++) {
            // APP1 with a single big-endian IFD entry, Orientation (0x0112).
            byte[] exif = {-1,-31,0,34,69,120,105,102,0,0,77,77,0,42,0,0,0,8,0,1,
                    1,18,0,3,0,0,0,1,0,(byte)tag,0,0,0,0,0,0};
            try (FileOutputStream stream = new FileOutputStream(file)) {
                stream.write(jpeg, 0, 2);
                stream.write(exif);
                stream.write(jpeg, 2, jpeg.length - 2);
            }
            Uri uri = Uri.fromFile(file);
            for (int pass = 0; pass < 2; pass++) {
                Bitmap b = pass == 0 ? PhotoIO.load(context, uri, 96, 8000)
                        : (Bitmap) legacy.invoke(null, context, uri, 96, 8000L);
                int w = b.getWidth(), h = b.getHeight();
                check(w == (tag < 5 ? 96 : 64) && h == (tag < 5 ? 64 : 96), "EXIF size " + tag);
                for (int k = 0; k < 4; k++) {
                    int a = b.getPixel((k % 2 == 0 ? 1 : 3) * w / 4, (k < 2 ? 1 : 3) * h / 4);
                    int c = colors[corners[tag - 1][k]];
                    int error = Math.abs(Color.red(a) - Color.red(c))
                            + Math.abs(Color.green(a) - Color.green(c))
                            + Math.abs(Color.blue(a) - Color.blue(c));
                    check(error < 16, "EXIF " + tag + ", pass " + pass + ", quadrant " + k);
                }
                b.recycle();
            }
        }
        return "8 EXIF orientations x 2 decoder paths on API " + Build.VERSION.SDK_INT;
    }

    private static Bitmap pattern(int w, int h) {
        Bitmap src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            src.setPixel(x, y, Color.rgb(x % 256, y % 256, (x + y) % 256));
        }
        return src;
    }

    private static EditState crop(float l, float t, float r, float b) {
        EditState s = new EditState();
        s.left = l; s.top = t; s.right = r; s.bottom = b;
        return s;
    }

    private static String boundaries() {
        Bitmap src = pattern(20, 12);
        for (int[] box : new int[][]{
                {0,0,1,1}, {19,0,20,1}, {0,11,1,12}, {19,11,20,12},
                {0,1,20,2}, {15,0,16,12}, {0,0,20,12}, {3,4,19,11}
        }) {
            EditState s = crop(box[0]/20f, box[1]/12f, box[2]/20f, box[3]/12f);
            Bitmap b = PhotoCanvas.exportCrop(src, s);
            check(b.getWidth() == box[2] - box[0] && b.getHeight() == box[3] - box[1], "free crop size");
            for (int y=0; y<b.getHeight(); y++) for (int x=0; x<b.getWidth(); x++) {
                check(b.getPixel(x,y) == src.getPixel(x+box[0],y+box[1]), "crop position");
            }
            if (b != src) b.recycle();
        }
        check(src.sameAs(PhotoCanvas.exportCrop(src, crop(-1,-1,2,2))), "clipped overflow");
        Bitmap pixel = PhotoCanvas.exportCrop(src, crop(.999f,.999f,1,1));
        check(pixel.getWidth()==1 && pixel.getHeight()==1 && pixel.getPixel(0,0)==src.getPixel(19,11),
                "minimum crop at bottom right");
        pixel.recycle();
        src.recycle();
        return "10 cases including 1 px strips, four corners, subpixel and out-of-bounds selections";
    }

    private static String locked() {
        float[] ratios = {0, 1, 3f/4, 4f/3, 9f/16, 16f/9, 2f/3, 3f/2};
        int count = 0;
        for (int[] wh : new int[][]{{320,240},{117,256},{215,215},{400,60}}) {
            Bitmap src = pattern(wh[0],wh[1]);
            EditState s = new EditState();
            for (int i=0; i<4; i++) {
                for (int index=1; index<ratios.length; index++) {
                    s.selectAspect(index,wh[0]/(float)wh[1]);
                    float ratio = ratios[index];
                    check(s.left >= 0 && s.top >= 0 && s.right <= 1 && s.bottom <= 1, "locked bounds");
                    check(s.ratio()==ratio && s.left<s.right && s.top<s.bottom, "locked state");
                    Bitmap b = PhotoCanvas.exportCrop(src,s);
                    check(Math.abs(b.getWidth()-ratio*b.getHeight()) < 1+ratio, "rounding tolerance");
                    if (src!=b) b.recycle();
                    EditState locked = new EditState(s);
                    s.selectAspect(0,wh[0]/(float)wh[1]);
                    locked.aspect = 0;
                    check(s.ratio()==0 && s.equals(locked),"unlock keeps selection");
                    count++;
                }
                s.rotate();
            }
            src.recycle();
        }
        return count + " locked/free switches, 7 aspect ratios, 4 source shapes, 4 rotations";
    }

    private static int verifyPixels(Bitmap src, EditState s) throws Exception {
        int W=src.getWidth(), H=src.getHeight();
        int w=(s.turns&1)==0?W:H, h=(s.turns&1)==0?H:W;
        int l=Math.round(s.left*w),t=Math.round(s.top*h),r=Math.round(s.right*w),b=Math.round(s.bottom*h);
        Bitmap cropped=PhotoCanvas.exportCrop(src,s);
        check(cropped.getWidth()==r-l && cropped.getHeight()==b-t,"oriented size");
        Method place=PhotoCanvas.class.getDeclaredMethod("place",Matrix.class,Bitmap.class,EditState.class,RectF.class);
        place.setAccessible(true);
        Matrix transform=new Matrix();
        place.invoke(null,transform,src,s,new RectF(-l*3,-t*3,(w-l)*3,(h-t)*3));
        for (int y=t; y<b; ++y) for(int x=l;x<r;++x) {
            int ix=s.mirror ? w-1-x : x;
            int sx=s.turns==0?ix:s.turns==1?y:s.turns==2?W-1-ix:W-1-y;
            int sy=s.turns==0?y:s.turns==1?H-1-ix:s.turns==2?H-1-y:ix;
            check(cropped.getPixel(x-l,y-t)==src.getPixel(sx,sy), "export pixel mismatch");
            float[] coords={sx+.5f,sy+.5f};
            transform.mapPoints(coords);
            check(Math.abs(coords[0]-3*(x-l+.5f))<.001f && Math.abs(coords[1]-3*(y-t+.5f))<.001f,
                    "preview coordinates");
        }
        if(cropped!=src) cropped.recycle();
        return (r-l)*(b-t);
    }

    private static String correspondence() throws Exception {
        int count=0;
        for (int w=5;w<=8;w++) for (int h=7;h<=9;h++) {
            Bitmap src=pattern(w,h);
            for (int a=0;a<2;a++) for (int i=0;i<4;i++) {
                EditState s=new EditState();
                for (int t=0;t<i;t++) s.rotate();
                if(a>0) s.flip();
                count+=verifyPixels(src,s);
                s.left=.23f; s.right=.83f; s.top=.2f; s.bottom=.72f;
                count+=verifyPixels(src,s);
                s.rotate();
                count+=verifyPixels(src,s);
                s.flip();
                count+=verifyPixels(src,s);
            }
            src.recycle();
        }
        return count + " export pixels and preview coordinates across all 8 orientations";
    }

    private static String reversible() {
        Bitmap src=pattern(160,120);
        EditState s=crop(.125f,.25f,.75f,.875f);
        EditState before=new EditState(s);
        Bitmap saved=PhotoCanvas.exportCrop(src,s);
        for (int n=0; n<1000; n++) {
            for(int i=0; i<4; i++) s.rotate();
            s.flip(); s.flip();
            s.flip(); s.rotate(); s.flip(); s.rotate();
            check(before.equals(s), "reversible state");
        }
        Bitmap result=PhotoCanvas.exportCrop(src,s);
        check(saved.sameAs(result), "reversible export");
        saved.recycle();
        result.recycle();
        src.recycle();
        // An odd width places both 1:1 crop boundaries exactly between pixels.
        Bitmap odd = pattern(163,120);
        EditState centered = new EditState();
        centered.selectAspect(1, 163f/120);
        Bitmap once = PhotoCanvas.exportCrop(odd,centered);
        centered.flip();
        centered.flip();
        Bitmap twice = PhotoCanvas.exportCrop(odd,centered);
        check(once.sameAs(twice) && once.getWidth()==120,
                "163x120 square crop, before and after two flips: "
                        + once.getWidth()+"x"+once.getHeight()+" vs "
                        + twice.getWidth()+"x"+twice.getHeight());
        once.recycle();
        twice.recycle();
        odd.recycle();
        return "1000 cycles / 10000 transforms plus half-pixel 1:1 crop round trip";
    }

    private static String unchanged() {
        Bitmap src=pattern(256,160);
        Bitmap before=src.copy(Bitmap.Config.ARGB_8888,false);
        for (int n=0; n<8; n++) {
            EditState s=crop(.125f,.35f,.9f,.98f);
            s.turns=n%4;
            s.mirror=n>=4;
            EditState snapshot = new EditState(s);
            Bitmap exported=PhotoCanvas.exportCrop(src,s);
            check(exported!=src, "transformed output aliases input");
            exported.eraseColor(Color.BLACK);
            exported.recycle();
            check(!src.isRecycled() && src.sameAs(before), "source mutated");
            check(snapshot.equals(s), "state mutated");
        }
        Bitmap same=PhotoCanvas.exportCrop(src,new EditState());
        check(!src.isRecycled() && before.sameAs(same) && before.sameAs(src), "no-op export");
        if (same!=src) same.recycle();
        before.recycle();
        src.recycle();
        return "8 independent edited copies plus no-op export";
    }

    public static void main(String[] args) throws Exception {
        Check[] checks = {
                new GeometryChecks(args[0] + ".9")::budget,
                new GeometryChecks(args[0] + ".10")::extreme,
                new GeometryChecks(args[0] + ".11")::orientations,
                GeometryChecks::boundaries, GeometryChecks::locked, GeometryChecks::correspondence,
                GeometryChecks::reversible, GeometryChecks::unchanged
        };
        String[] names = {"size budget", "extreme ratios", "EXIF including reflection", "free crop",
                "aspect switches", "rotate then mirror", "round trips", "source preservation"};
        ExecutorService pool = Executors.newFixedThreadPool(checks.length);
        CyclicBarrier start = new CyclicBarrier(checks.length);
        List<Future<String>> results = new ArrayList<>();
        int failed = 0;
        try {
            for (Check check : checks) {
                results.add(pool.submit(() -> {
                    start.await();
                    return check.run();
                }));
            }
            for (int i = 0; i < results.size(); i++) {
                String title = (i + 9) + " " + names[i] + " / ";
                try {
                    System.out.println("PASS " + title + results.get(i).get());
                } catch (java.util.concurrent.ExecutionException e) {
                    failed++;
                    System.out.println("FAIL " + title + e.getCause());
                    e.getCause().printStackTrace(System.out);
                }
            }
        } finally {
            pool.shutdown();
            check(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS), "worker shutdown");
        }
        // Exit from the managed entry point while ART is still attached. On some
        // app_process builds a normal return tears down JNI ahead of native cleanup.
        System.exit(failed == 0 ? 0 : 1);
    }
}
