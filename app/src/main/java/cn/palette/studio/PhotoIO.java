package cn.palette.studio;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Size;

import androidx.annotation.RequiresApi;
import androidx.exifinterface.media.ExifInterface;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Blocking photo I/O. Call from a worker thread. The caller owns the returned bitmap. */
public final class PhotoIO {
    private static final String SAMPLE = "sample.jpg";
    private static final String ALBUM = "调色盘";
    private static final String JPEG = "image/jpeg";
    private static final String PNG = "image/png";

    private PhotoIO() {}

    public static Bitmap load(Context context, Uri uri, int maxSide, long maxPixels)
            throws IOException {
        if (maxSide <= 0 || maxPixels <= 0) throw new IllegalArgumentException("图片尺寸无效");
        try {
            Bitmap image;
            if (Build.VERSION.SDK_INT >= 28) {
                image = decode(context, uri, maxSide, maxPixels);
            } else {
                image = decodeLegacy(context, uri, maxSide, maxPixels);
            }
            // Previews and exports use the same SDR pixels, including on HDR screens.
            if (Build.VERSION.SDK_INT >= 34 && image.hasGainmap()) image.setGainmap(null);
            if (image.getConfig() != Bitmap.Config.ARGB_8888) {
                Bitmap converted = image.copy(Bitmap.Config.ARGB_8888, false);
                image.recycle();
                if (converted == null) throw new IOException("无法转换照片颜色");
                image = converted;
            }
            image.setDensity(Bitmap.DENSITY_NONE);
            return image;
        } catch (OutOfMemoryError e) {
            throw new IOException("内存不足，请选择尺寸较小的照片", e);
        } catch (RuntimeException e) {
            throw new IOException("无法读取照片，请重新选择", e);
        }
    }

    private static Size fit(int width, int height, int maxSide, long maxPixels) {
        if (width < 1 || height < 1) throw new IllegalArgumentException("无效的图片尺寸");
        // A panoramic image still needs at least one pixel on its short edge.
        double sideLimit = Math.min(maxSide, maxPixels) / (double) Math.max(width, height);
        double areaLimit = Math.sqrt(maxPixels / ((double) width * height));
        double scale = Math.min(1, Math.min(sideLimit, areaLimit));
        // A divide followed by a multiply may round an exact integer down by one ULP.
        return new Size(Math.max(1, (int) Math.nextUp(width * scale)),
                Math.max(1, (int) Math.nextUp(height * scale)));
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static Bitmap decode(Context context, Uri uri, int maxSide, long maxPixels)
            throws IOException {
        // ImageDecoder applies EXIF rotation and reflection during decoding.
        ImageDecoder.Source source = uri == null
                ? ImageDecoder.createSource(context.getAssets(), SAMPLE)
                : ImageDecoder.createSource(context.getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            Size dimensions = info.getSize();
            Size size = fit(dimensions.getWidth(), dimensions.getHeight(), maxSide, maxPixels);
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            if (!size.equals(dimensions)) decoder.setTargetSize(size.getWidth(), size.getHeight());
        });
    }

    private static InputStream open(Context context, Uri uri) throws IOException {
        InputStream in = uri == null ? context.getAssets().open(SAMPLE)
                : context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("无法打开照片");
        return in;
    }

    private static Bitmap decodeLegacy(Context context, Uri uri, int maxSide, long maxPixels)
            throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = open(context, uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        int w = options.outWidth, h = options.outHeight;
        Size target = fit(w, h, maxSide, maxPixels);
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = open(context, uri)) {
            orientation = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException ignored) {
            // Some decodable formats don't carry EXIF on Android 8.
        }

        // Decode near the final size first. Apply the remaining scale and EXIF in one pass.
        int sample = Integer.highestOneBit(Math.max(w, h)
                / Math.max(target.getWidth(), target.getHeight()));
        if ((double) w * h / sample / sample > 2.0 * maxPixels && sample < (1 << 30)) {
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
        Bitmap raw;
        try (InputStream in = open(context, uri)) {
            raw = BitmapFactory.decodeStream(in, null, options);
        }
        if (raw == null) throw new IOException("照片格式不受支持或文件已损坏");
        Matrix transform = new Matrix();
        transform.setScale(Math.min(1f, target.getWidth() / (float) raw.getWidth()),
                Math.min(1f, target.getHeight() / (float) raw.getHeight()));
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: transform.postRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                transform.postRotate(90);
                transform.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90: transform.postRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                transform.postRotate(-90);
                transform.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270: transform.postRotate(-90); break;
            default: break;
        }
        if (transform.isIdentity()) return raw;
        Bitmap result = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(),
                transform, true);
        if (raw != result) raw.recycle();
        return result;
    }

    /** Save a copy without the source location data. Choose the format before rendering,
     * since an opaque JPEG can pass through an RGBA framebuffer on the way to export. */
    public static Uri save(Context context, Bitmap bitmap, boolean preserveAlpha) throws IOException {
        String name = "Palette_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                .format(new Date()) + (preserveAlpha ? ".png" : ".jpg");
        if (Build.VERSION.SDK_INT >= 29) {
            // Some vendor ROMs ship a MediaStore that rejects or drops inserts. Try the primary
            // volume, then the generic external collection, then a plain file in Pictures.
            Throwable first = null;
            try {
                return savePending(context.getContentResolver(),
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        bitmap, values(name, preserveAlpha));
            } catch (IOException | RuntimeException e) {
                first = e;
            }
            try {
                return savePending(context.getContentResolver(),
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        bitmap, values(name, preserveAlpha));
            } catch (IOException | RuntimeException e) {
                if (first == null) first = e;
            }
            try {
                return saveFile(context, bitmap, values(name, preserveAlpha), name);
            } catch (IOException | RuntimeException e) {
                if (first == null) first = e;
            }
            throw new IOException("无法写入相册，请检查存储权限和剩余空间", first);
        }
        try {
            return saveLegacy(context, bitmap, values(name, preserveAlpha), name);
        } catch (RuntimeException e) {
            throw new IOException("无法写入相册，请检查存储权限和剩余空间", e);
        }
    }

    private static ContentValues values(String name, boolean preserveAlpha) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, preserveAlpha ? PNG : JPEG);
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        return values;
    }

    private static void encode(Bitmap bitmap, OutputStream stream, ContentValues values) throws IOException {
        if (stream == null) throw new IOException("无法打开输出文件");
        try (BufferedOutputStream out = new BufferedOutputStream(stream)) {
            boolean png=PNG.equals(values.getAsString(MediaStore.Images.Media.MIME_TYPE));
            Bitmap.CompressFormat format=png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
            if (!bitmap.compress(format, 96, out)) {
                throw new IOException("照片编码失败");
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static Uri savePending(ContentResolver resolver, Uri collection, Bitmap bitmap,
                                   ContentValues values) throws IOException {
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM);
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("无法在相册中新建照片");
        boolean published = false;
        try {
            encode(bitmap, resolver.openOutputStream(uri, "w"), values);
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, done, null, null) < 1) {
                throw new IOException("无法将照片添加到相册");
            }
            published = true;
            return uri;
        } finally {
            if (!published) {
                try {
                    resolver.delete(uri, null, null);
                } catch (RuntimeException ignored) {
                    // Leave the failed row pending for MediaStore's expiry cleanup.
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static Uri saveLegacy(Context context, Bitmap bitmap, ContentValues values, String name)
            throws IOException {
        File album = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), ALBUM);
        if (!album.mkdirs() && !album.isDirectory()) throw new IOException("无法创建相册");
        File file = new File(album, name);
        if (!file.createNewFile()) throw new IOException("已存在同名照片，请重试");
        Uri uri = null;
        try {
            encode(bitmap, new FileOutputStream(file), values);
            values.put(MediaStore.Images.Media.DATA, file.getAbsolutePath());
            values.put(MediaStore.Images.Media.SIZE, file.length());
            values.put(MediaStore.Images.Media.WIDTH, bitmap.getWidth());
            values.put(MediaStore.Images.Media.HEIGHT, bitmap.getHeight());
            uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("无法将照片添加到相册");
        } finally {
            if (uri == null) file.delete();
        }
        try {
            MediaScannerConnection.scanFile(context, new String[]{file.getAbsolutePath()},
                    new String[]{values.getAsString(MediaStore.Images.Media.MIME_TYPE)}, null);
        } catch (RuntimeException ignored) {
            // The MediaStore URI already exists even if the scanner service is unavailable.
        }
        return uri;
    }

    /** Last resort for ROMs whose MediaStore rejects inserts: write into the public Pictures folder
     * directly and let the media scanner index the file. */
    @SuppressWarnings("deprecation")
    private static Uri saveFile(Context context, Bitmap bitmap, ContentValues values, String name)
            throws IOException {
        File album = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), ALBUM);
        if (!album.mkdirs() && !album.isDirectory()) throw new IOException("无法创建相册");
        File file = new File(album, name);
        if (!file.createNewFile()) throw new IOException("已存在同名照片，请重试");
        boolean written = false;
        try {
            encode(bitmap, new FileOutputStream(file), values);
            written = true;
        } finally {
            if (!written) file.delete();
        }
        try {
            MediaScannerConnection.scanFile(context, new String[]{file.getAbsolutePath()},
                    new String[]{values.getAsString(MediaStore.Images.Media.MIME_TYPE)}, null);
        } catch (RuntimeException ignored) {
            // The file is saved even if the scanner service is unavailable.
        }
        return Uri.fromFile(file);
    }
}