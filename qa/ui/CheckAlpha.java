import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Run on the host JDK against a transparent input and the full-resolution edited PNG. */
public final class CheckAlpha {
    public static void main(String[] args) throws Exception {
        boolean rotated = args.length == 3 && "--clockwise".equals(args[2]);
        BufferedImage source = ImageIO.read(new File(args[0]));
        BufferedImage output = ImageIO.read(new File(args[1]));
        int w = source.getWidth(), h = source.getHeight();
        if (output.getWidth() != (rotated ? h : w) || output.getHeight() != (rotated ? w : h))
            throw new AssertionError("Unexpected output dimensions");
        if (!output.getColorModel().hasAlpha()) throw new AssertionError("Missing alpha channel");
        int transparent = 0, partial = 0, opaque = 0, changed = 0, errors = 0, maxDelta = 0;
        for (int y=0; y<h; ++y) for (int x=0; x<w; ++x) {
            int a = source.getRGB(x,y);
            int b = rotated ? output.getRGB(h-1-y,x) : output.getRGB(x,y);
            int alpha = a >>> 24;
            int delta = Math.abs(alpha - (b >>> 24));
            if (delta != 0) errors++;
            maxDelta = Math.max(delta,maxDelta);
            if (alpha == 0) transparent++;
            else if (alpha < 255) partial++;
            else {
                opaque++;
                if (a!=b) changed++;
            }
        }
        System.out.printf("%dx%d, transparent %d, partial %d, opaque %d, RGB changed %d, alpha mismatches %d, max alpha error %d%n",
                output.getWidth(),output.getHeight(),transparent,partial,opaque,changed,errors,maxDelta);
        if (errors!=0 || partial==0 || transparent==0 || changed<opaque/10)
            throw new AssertionError("Expected a color change without an alpha change");
    }
}
