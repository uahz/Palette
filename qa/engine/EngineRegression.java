import android.graphics.Bitmap;
import cn.palette.studio.Curves;
import cn.palette.studio.PhotoEngine;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Standalone Android runtime checks. Each case owns its GL context and all its synthetic images. */
public final class EngineRegression {
    private static final int[] NEUTRAL = new int[17];
    private static final int[] NEUTRAL_HSL = new int[24];

    public static void main(String[] args) throws Exception {
        if (args.length == 0) args = new String[]{"1","2","3","4","5","6","7","8"};
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, args.length));
        List<Future<String>> checks = new ArrayList<>();
        for (String arg : args) {
            final int id = Integer.parseInt(arg);
            checks.add(pool.submit(() -> {
                try (PhotoEngine e = new PhotoEngine()) {
                    return switch (id) {
                        case 1 -> neutral(e);
                        case 2 -> adjustments(e);
                        case 3 -> monotonic(e);
                        case 4 -> colorAxes(e);
                        case 5 -> filters(e);
                        case 6 -> tiles(e);
                        case 7 -> alpha(e);
                        case 8 -> auto(e);
                        default -> throw new IllegalArgumentException("Unknown case " + id);
                    };
                }
            }));
        }
        pool.shutdown();
        int passed = 0;
        for (int i = 0; i < checks.size(); i++) {
            try {
                System.out.println("PASS " + args[i] + "  " + checks.get(i).get());
                passed++;
            } catch (java.util.concurrent.ExecutionException ex) {
                System.out.println("FAIL " + args[i]);
                ex.getCause().printStackTrace(System.out);
            }
        }
        System.out.println("Engine checks " + passed + "/" + checks.size());
        check(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS), "worker shutdown");
        // Return the test result to app_process before ART unloads native libraries.
        System.exit(passed == checks.size() ? 0 : 1);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static int[] pixels(Bitmap image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] out = new int[w*h];
        image.getPixels(out, 0, w, 0, 0, w, h);
        return out;
    }

    private static int[] render(PhotoEngine e, Bitmap image, int[] values, int filter, int strength) {
        return render(e, image, values, filter, strength, NEUTRAL_HSL, null);
    }

    private static int[] render(PhotoEngine e, Bitmap image, int[] values, int filter, int strength,
                                int[] hsl) {
        return render(e, image, values, filter, strength, hsl, null);
    }

    private static int[] render(PhotoEngine e, Bitmap image, int[] values, int filter, int strength,
                                int[] hsl, byte[] lut) {
        Bitmap out = e.render(image, values, filter, strength, hsl, lut);
        check(out != image && out.getConfig() == Bitmap.Config.ARGB_8888
                && out.getWidth() == image.getWidth() && out.getHeight() == image.getHeight(),
                "Expected independent ARGB_8888 output at source dimensions");
        int[] result = pixels(out);
        out.recycle();
        return result;
    }

    private static int[] setting(int id, int value) {
        int[] a = new int[17];
        a[id] = value;
        return a;
    }

    // Different red and green ramps expose flips and channel swaps. Fine texture exercises detail tools.
    private static Bitmap pattern(int w, int h) {
        Random noise = new Random(1769);
        int[] p = new int[w*h];
        for (int y=0; y<h; y++) for (int x=0; x<w; x++) {
            int offset = noise.nextInt(39) - 19;
            int r = 28 + x*198/w + offset, g = 28 + y*198/h + offset;
            int b = 95 + ((x/9 + y/7) % 2)*62 + offset;
            p[y*w+x] = 0xff000000 | r << 16 | g << 8 | b;
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap ramp(int start, int stop) {
        int[] p = new int[256*4];
        for (int i=0; i<p.length; i++)
            p[i] = 0xff000000 | (start + (stop-start)*(i%256)/255)*0x010101;
        return Bitmap.createBitmap(p, 256, 4, Bitmap.Config.ARGB_8888);
    }

    private static int delta(int a, int b) {
        int max = 0;
        for (int shift=0; shift<=24; shift+=8)
            max = Math.max(max, Math.abs(((a >>> shift)&255) - ((b >>> shift)&255)));
        return max;
    }

    private static String neutral(PhotoEngine e) {
        Bitmap image = pattern(137, 91);
        int[] before = pixels(image);
        int[] result = render(e, image, NEUTRAL, 0, 100);
        check(Arrays.equals(before, result) && Arrays.equals(before, pixels(image)), "Neutral edit changed pixels");
        return "identity, separate copy, exact pixels=" + result.length;
    }

    private static String adjustments(PhotoEngine e) {
        Bitmap image = pattern(137, 91);
        int[] before = pixels(image), peaks = new int[17];
        for (int i=0; i<17; i++) {
            int[] after = render(e, image, setting(i,80), 0, 0);
            int changed = 0;
            for (int p=0; p<before.length; p++) {
                int d = delta(before[p], after[p]);
                peaks[i] = Math.max(peaks[i], d);
                if (d >= 5) changed++;
            }
            check(changed > before.length/100, "Adjustment " + i + " changed only " + changed + " pixels");
        }
        check(Arrays.equals(before,pixels(image)), "Source mutated");
        return "17 independent controls, peak changes=" + Arrays.toString(peaks);
    }

    private static String monotonic(PhotoEngine e) {
        Bitmap image = ramp(0,255);
        int count = 0;
        for (int b : new int[]{-100,0,100}) for (int h : new int[]{-100,0,100})
            for (int s : new int[]{-100,0,100}) {
                int[] values = setting(1,b);
                values[2] = h;
                values[3] = s;
                int[] p = render(e,image,values,0,0);
                int peak = 0;
                for (int x=0; x<256; x++) {
                    int y = p[x]&255;
                    check(y >= peak, "Gray reversal at x=" + x + " for " + b + "/" + h + "/" + s
                            + " from " + peak + " to " + y);
                    peak = y;
                }
                check(peak-(p[0]&255) > 64, "Collapsed gradient");
                count++;
            }
        return "monotone grayscale ramps=" + count + " x 256";
    }

    private static String colorAxes(PhotoEngine e) {
        Bitmap gray = ramp(128,128);
        int[] shifts = new int[4];
        for (int i=0; i<4; i++) {
            int sign = (i%2==0) ? 1 : -1;
            int c = render(e,gray,setting(i<2 ? 9 : 10,sign*80),0,0)[128];
            int r = (c>>16)&255, g = (c>>8)&255, b = c&255;
            shifts[i] = i<2 ? r-b : (r+b)/2-g;
            check(sign*shifts[i] > 20, "Incorrect temperature or tint, case " + i);
        }
        // HSL: a red patch responds to the red band only; hue, saturation and luminance move
        // in the expected direction and neutral grey stays neutral.
        Bitmap red = Bitmap.createBitmap(new int[]{0xffe03030}, 1, 1, Bitmap.Config.ARGB_8888);
        int base = pixels(red)[0];
        int[] redHue = new int[24]; redHue[0] = 100;
        int[] blueHue = new int[24]; blueHue[15] = 100;
        check(delta(base, render(e,red,NEUTRAL,0,0,redHue)[0]) > 20, "Red band hue shift too small");
        check(delta(base, render(e,red,NEUTRAL,0,0,blueHue)[0]) <= 2, "Blue band changed red");
        int[] redSat = new int[24]; redSat[1] = -100;
        int dull = render(e,red,NEUTRAL,0,0,redSat)[0];
        check(((dull>>16)&255)-((dull>>8)&255) < ((base>>16)&255)-((base>>8)&255) - 10,
                "Red band desaturation failed");
        int[] redLum = new int[24]; redLum[2] = 100;
        int bright = render(e,red,NEUTRAL,0,0,redLum)[0];
        check(((bright>>16)&255) > ((base>>16)&255) + 10, "Red band luminance failed");
        check(delta(render(e,gray,NEUTRAL,0,0,redHue)[0], pixels(gray)[0]) <= 1,
                "HSL tinted neutral grey");
        // Curves: an inverted master curve reverses tone; a red-channel curve only shifts red.
        int[] invert = Curves.identity();
        invert[0] = 255; invert[1] = 191; invert[2] = 127; invert[3] = 63; invert[4] = 0;
        int[] inverted = render(e, ramp(0, 255), NEUTRAL, 0, 0, NEUTRAL_HSL, Curves.lut(invert));
        check((inverted[0] & 255) > (inverted[255] & 255) + 200, "Master curve did not reverse tone");
        int[] redOnly = Curves.identity();
        redOnly[5] = 0; redOnly[6] = 32; redOnly[7] = 64; redOnly[8] = 96; redOnly[9] = 128;
        int middle = render(e, ramp(0, 255), NEUTRAL, 0, 0, NEUTRAL_HSL, Curves.lut(redOnly))[128];
        check(((middle >> 16) & 255) < 100 && ((middle >> 8) & 255) > 100,
                "Red channel curve leaked into other channels");
        return "warm/cool R-B, magenta/green (R+B)/2-G=" + Arrays.toString(shifts) + ", HSL bands and curves ok";
    }

    private static String filters(PhotoEngine e) {
        Bitmap image = pattern(137,91);
        int[] before = pixels(image);
        int[][] full = new int[10][];
        full[0] = before;
        for (int i=1; i<=9; i++) {
            check(Arrays.equals(before,render(e,image,NEUTRAL,i,0)), "Non-neutral filter " + i + " at 0%");
            full[i] = render(e,image,NEUTRAL,i,100);
            for (int j=0; j<i; j++)
                check(!Arrays.equals(full[i],full[j]), "Identical filters " + i + " and " + j);
            if (i>=7) for (int c : full[i])
                check(((c>>16)&255)==(c&255) && ((c>>8)&255)==(c&255), "Tinted grayscale filter " + i);
        }
        return "9 neutral at 0%, 9 distinct at 100%, 3 monochrome";
    }

    private static String tiles(PhotoEngine e) throws Exception {
        int w=743, h=509;
        Bitmap image = pattern(w,h);
        int[] original = pixels(image);
        int[] values = {4,13,-21,12,9,3,1,10,1,7,3,38,44,22,44,36,28};
        int[] hsl = {0,0,0, 18,-20,10, 0,0,0, 0,0,0, 0,0,0, 0,0,0, 0,0,0, 0,0,0};
        int[] curve = Curves.identity();
        curve[1] = 52; curve[2] = 134; curve[3] = 208;
        byte[] lut = Curves.lut(curve);
        int[] full = render(e,image,values,2,37,hsl,lut);
        // Force real tile boundaries on a small, odd-sized image, without allocating a full camera frame.
        Field cap = PhotoEngine.class.getDeclaredField("maxEdge");
        cap.setAccessible(true);
        check(cap.getInt(e)>=w,"Cannot create single-pass reference on this GL device");
        cap.setInt(e,256);
        int[] tiled = render(e,image,values,2,37,hsl,lut);
        int[] near = render(e,image,setting(14,1),0,0);
        int max = 0, orientation = 0;
        long sum = 0;
        for (int i=0; i<full.length; i++) {
            int d = delta(full[i],tiled[i]);
            max = Math.max(max,d);
            sum += d;
            orientation = Math.max(orientation,delta(original[i],near[i]));
        }
        double mean = (double)sum / full.length;
        check(max<=6 && mean<.5, "Tile seam or position mismatch: peak=" + max + " mean=" + mean);
        check(orientation<=5, "Flipped or swapped channels: peak=" + orientation);
        return String.format(Locale.ROOT,"single-pass vs tiled max=%d mean=%.4f, orientation delta=%d",max,mean,orientation);
    }

    private static String alpha(PhotoEngine e) throws Exception {
        int[] p = new int[256], opaque = new int[256];
        for (int i=0; i<256; i++) p[i] = i<<24 | 0x49ae83;
        Bitmap rgba = Bitmap.createBitmap(p,256,1,Bitmap.Config.ARGB_8888);
        int[] before = pixels(rgba);
        for (int i=0; i<256; i++) opaque[i] = before[i] | 0xff000000;
        Bitmap solid = Bitmap.createBitmap(opaque,256,1,Bitmap.Config.ARGB_8888);
        int[] semi = render(e,rgba,setting(9,25),3,65);
        int[] ref = render(e,solid,setting(9,25),3,65);
        int peak = 0;
        for (int i=0; i<256; i++) {
            check((semi[i]>>>24)==i, "Changed alpha at " + i);
            for (int shift=0; shift<24; shift+=8) {
                int d = Math.abs(((semi[i]>>shift)&255)-((ref[i]>>shift)&255));
                peak = Math.max(peak, Math.round(d*i/255f));
            }
        }
        check(semi[0]==0 && peak<=2, "Incorrect premultiplied RGB, delta=" + peak);
        check(Arrays.equals(before,pixels(rgba)), "Modified RGBA source");
        // Odd/non-power-of-two width and height expose small bilinear alpha errors
        // invisible on a 256x1 ramp. Also exercise overlapping export tiles.
        int width=1122, height=1402;
        int[] edges=new int[width*height];
        for(int j=0;j<edges.length;j++) {
            int x=j%width,y=j/width;
            int a=(x*17+y*19)&255;
            if((x+y)%5==0)a=0;
            if((x-y)%7==0)a=255;
            edges[j]=(a<<24)|0x996633;
        }
        Bitmap arbitrary=Bitmap.createBitmap(edges,width,height,Bitmap.Config.ARGB_8888);
        int[] processed=render(e,arbitrary,setting(9,25),3,65);
        int mismatches=0;
        for(int j=0;j<edges.length;j++) if((edges[j]>>>24)!=(processed[j]>>>24))mismatches++;
        check(mismatches==0, "Changed opacity in "+mismatches+" non-power-of-two pixels");
        Field cap = PhotoEngine.class.getDeclaredField("maxEdge");
        cap.setAccessible(true);
        cap.setInt(e,512);
        int[] tiled=render(e,arbitrary,setting(9,25),3,65);
        for(int j=0;j<edges.length;j++) if((edges[j]>>>24)!=(tiled[j]>>>24))mismatches++;
        check(mismatches==0, "Tiled rendering changed opacity in "+mismatches+" pixels");
        arbitrary.recycle();
        return "alpha 0..255 and 1122x1402 arbitrary edges preserved, premultiplied RGB max=" + peak;
    }

    private static int mean(int[] p) {
        int sum=0;
        for (int c : p) sum += c&255;
        return sum / p.length;
    }

    private static String auto(PhotoEngine e) {
        Bitmap dark = ramp(14,80), light = ramp(173,245);
        int[] lo = PhotoEngine.autoValues(dark), hi = PhotoEngine.autoValues(light);
        int d0=mean(pixels(dark)), d1=mean(render(e,dark,lo,0,0));
        int l0=mean(pixels(light)), l1=mean(render(e,light,hi,0,0));
        check(lo[0]>0 && hi[0]<0 && d1>d0 && l1<l0 && d1<l1,"Auto failed to balance exposure");
        return "auto mean dark=" + d0 + "->" + d1 + " bright=" + l0 + "->" + l1;
    }
}
