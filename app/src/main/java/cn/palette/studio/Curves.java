package cn.palette.studio;

/** Tone curves: four channels (RGB master, red, green, blue) with five fixed-x control points. */
public final class Curves {
    static final int CHANNELS = 4, POINTS = 5;
    static final int[] X = {0, 64, 128, 192, 255};
    static final int[] IDENTITY = {0, 64, 128, 192, 255};

    private Curves() {}

    public static int[] identity() {
        int[] out = new int[CHANNELS * POINTS];
        for (int c = 0; c < CHANNELS; c++) System.arraycopy(IDENTITY, 0, out, c * POINTS, POINTS);
        return out;
    }

    static boolean isIdentity(int[] curve) {
        if (curve == null || curve.length != CHANNELS * POINTS) return true;
        for (int i = 0; i < curve.length; i++) {
            if (curve[i] != IDENTITY[i % POINTS]) return false;
        }
        return true;
    }

    /** One 8-bit lookup for a single channel, used by the editor preview. */
    static byte[] channelLut(int[] curve, int channel) {
        int base = channel * POINTS;
        float[] y = new float[POINTS];
        for (int i = 0; i < POINTS; i++) {
            y[i] = Math.max(0, Math.min(255, curve[base + i])) / 255f;
        }
        float[] slope = slopes(y);
        byte[] out = new byte[256];
        int seg = 0;
        for (int v = 0; v < 256; v++) {
            float x = v / 255f;
            while (seg < POINTS - 2 && x > X[seg + 1] / 255f) seg++;
            float x0 = X[seg] / 255f, x1 = X[seg + 1] / 255f;
            float h = x1 - x0;
            float t = (x - x0) / h;
            float t2 = t * t, t3 = t2 * t;
            float h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t;
            float h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
            float value = h00 * y[seg] + h10 * h * slope[seg]
                    + h01 * y[seg + 1] + h11 * h * slope[seg + 1];
            out[v] = (byte) Math.round(Math.max(0, Math.min(1, value)) * 255);
        }
        return out;
    }

    /** 256 RGBA entries: master curve first, then the per-channel curve. Null when unchanged. */
    public static byte[] lut(int[] curve) {
        if (isIdentity(curve)) return null;
        byte[] master = channelLut(curve, 0);
        byte[] red = channelLut(curve, 1), green = channelLut(curve, 2), blue = channelLut(curve, 3);
        byte[] out = new byte[256 * 4];
        for (int v = 0; v < 256; v++) {
            int m = master[v] & 255;
            out[v * 4] = red[m];
            out[v * 4 + 1] = green[m];
            out[v * 4 + 2] = blue[m];
            out[v * 4 + 3] = (byte) 255;
        }
        return out;
    }

    // Fritsch-Carlson monotone slopes keep the curve smooth without overshoot between points.
    private static float[] slopes(float[] y) {
        float[] d = new float[POINTS - 1];
        for (int i = 0; i < d.length; i++) {
            d[i] = (y[i + 1] - y[i]) / ((X[i + 1] - X[i]) / 255f);
        }
        float[] m = new float[POINTS];
        m[0] = d[0];
        m[POINTS - 1] = d[POINTS - 2];
        for (int i = 1; i < POINTS - 1; i++) {
            m[i] = d[i - 1] * d[i] <= 0 ? 0 : (d[i - 1] + d[i]) * .5f;
        }
        for (int i = 0; i < d.length; i++) {
            if (d[i] == 0) {
                m[i] = 0;
                m[i + 1] = 0;
                continue;
            }
            float a = m[i] / d[i], b = m[i + 1] / d[i];
            float s = a * a + b * b;
            if (s > 9) {
                float k = 3f / (float) Math.sqrt(s);
                m[i] = k * a * d[i];
                m[i + 1] = k * b * d[i];
            }
        }
        return m;
    }
}