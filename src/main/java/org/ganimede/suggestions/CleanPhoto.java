package org.ganimede.suggestions;

import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import androidx.exifinterface.media.ExifInterface;

import org.ganimede.suggestions.core.Body;
import org.ganimede.suggestions.core.Crop;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Re-encodes the crop's points, never the source bytes or metadata. All work runs off the main thread. */
public final class CleanPhoto {
    private static final int LIMIT = 32 * 1024 * 1024, LONG_SIDE = 1600;

    private CleanPhoto() {}

    /** Sampled, oriented pixels and the dimensions of the full oriented photo. */
    record Preview(Bitmap bitmap, int width, int height) {}

    static Preview preview(ContentResolver resolver, Uri photo) throws IOException {
        try {
            Source source = read(resolver, photo, new CancellationSignal());
            Bitmap bitmap = BitmapFactory.decodeByteArray(source.bytes, 0, source.bytes.length,
                    options(source.width, source.height));
            if (bitmap == null) throw new IOException("unreadable photo");
            bitmap = orient(fit(bitmap), source.orientation);
            boolean swap = source.orientation >= 5 && source.orientation <= 8;
            return new Preview(bitmap, swap ? source.height : source.width, swap ? source.width : source.height);
        } catch (RuntimeException | OutOfMemoryError e) {
            throw new IOException("unreadable photo", e);
        }
    }

    public static byte[] jpeg(ContentResolver resolver, Uri photo, Crop crop) throws IOException {
        return jpeg(resolver, photo, crop, new CancellationSignal());
    }

    static byte[] jpeg(ContentResolver resolver, Uri photo, Crop crop, CancellationSignal stop) throws IOException {
        Bitmap pixels = null;
        try {
            Source source = read(resolver, photo, stop);
            Crop file = crop.inFile(source.orientation);
            if (file.width != source.width || file.height != source.height) throw new IOException("photo dimensions changed");
            Rect region = new Rect(file.left, file.top, file.right, file.bottom);
            BitmapRegionDecoder decoder = null;
            try {
                decoder = BitmapRegionDecoder.newInstance(source.bytes, 0, source.bytes.length, false);
                if (decoder != null) pixels = decoder.decodeRegion(region, options(region.width(), region.height()));
            } catch (IOException | RuntimeException e) {
                // Some formats (notably HEIC on older devices) have no region decoder.
            } finally {
                if (decoder != null) decoder.recycle();
            }
            if (pixels == null) {
                Bitmap whole = BitmapFactory.decodeByteArray(source.bytes, 0, source.bytes.length, options(source.width, source.height));
                if (whole == null) throw new IOException("unreadable photo");
                try {
                    int l = (int) ((long) file.left * whole.getWidth() / file.width);
                    int t = (int) ((long) file.top * whole.getHeight() / file.height);
                    int r = Math.max(l + 1, (int) Math.ceil(file.right * (double) whole.getWidth() / file.width));
                    int b = Math.max(t + 1, (int) Math.ceil(file.bottom * (double) whole.getHeight() / file.height));
                    pixels = Bitmap.createBitmap(whole, l, t, r - l, b - t);
                } finally {
                    if (pixels != whole) whole.recycle();
                }
            }
            pixels = fit(pixels);
            pixels = orient(pixels, source.orientation);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!pixels.compress(Bitmap.CompressFormat.JPEG, 85, out)) throw new IOException("JPEG not written");
            return out.toByteArray();
        } catch (RuntimeException | OutOfMemoryError e) {
            throw new IOException("unreadable photo", e);
        } finally {
            if (pixels != null) pixels.recycle();
        }
    }

    private record Source(byte[] bytes, int width, int height, int orientation) {}

    private static Source read(ContentResolver resolver, Uri photo, CancellationSignal stop) throws IOException {
        byte[] bytes = bytes(resolver, photo, stop);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("unreadable photo");
        int orientation = 1;
        try {
            orientation = new ExifInterface(new ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
        } catch (IOException e) {
            // A decodable format may not support EXIF.
        }
        return new Source(bytes, bounds.outWidth, bounds.outHeight, orientation);
    }

    private static byte[] bytes(ContentResolver resolver, Uri photo, CancellationSignal stop) throws IOException {
        stop.throwIfCanceled();
        // Only a provider's photo, as the caller grants it: never a file:// or android.resource:// of the plugin's own.
        if (!ContentResolver.SCHEME_CONTENT.equals(photo.getScheme())) throw new IOException("photo not found");
        try (ContentProviderClient client = resolver.acquireUnstableContentProviderClient(photo)) {
            if (client == null) throw new IOException("photo not found");
            try (ParcelFileDescriptor file = client.openFile(photo, "r", stop)) {
                if (file == null) throw new IOException("photo not found");
                return bytes(new ParcelFileDescriptor.AutoCloseInputStream(file), stop);
            }
        } catch (RemoteException e) {
            throw new IOException("unreadable photo", e);
        }
    }

    private static byte[] bytes(InputStream in, CancellationSignal stop) throws IOException {
        if (in == null) throw new IOException("photo not found");
        try (in) {
            // Closing the descriptor also interrupts a read already blocked in the provider.
            stop.setOnCancelListener(() -> {
                try { in.close(); }
                catch (IOException e) { /* Cancellation still stops the send. */ }
            });
            try {
                stop.throwIfCanceled();
                byte[] bytes = Body.bytes(in, LIMIT);
                stop.throwIfCanceled();
                return bytes;
            } finally {
                stop.setOnCancelListener(null);
            }
        }
    }

    private static BitmapFactory.Options options(int width, int height) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        // Keep enough source pixels for an exact 1600px result, then scale only once.
        int sample = 1;
        while (Math.max(width, height) / (sample * 2L) >= LONG_SIDE) sample *= 2;
        options.inSampleSize = sample;
        return options;
    }

    private static Bitmap fit(Bitmap bitmap) {
        int longest = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (longest <= LONG_SIDE) return bitmap;
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * (float) LONG_SIDE / longest)),
                Math.max(1, Math.round(bitmap.getHeight() * (float) LONG_SIDE / longest)), true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }

    private static Bitmap orient(Bitmap bitmap, int orientation) {
        Matrix matrix = new Matrix();
        // File -> shown pixels, matching the inverse transforms in core/Crop.inFile.
        float[] linear = switch (orientation) {
            case 2 -> new float[] {-1, 0, 0, 0, 1, 0, 0, 0, 1};
            case 3 -> new float[] {-1, 0, 0, 0, -1, 0, 0, 0, 1};
            case 4 -> new float[] {1, 0, 0, 0, -1, 0, 0, 0, 1};
            case 5 -> new float[] {0, 1, 0, 1, 0, 0, 0, 0, 1};
            case 6 -> new float[] {0, -1, 0, 1, 0, 0, 0, 0, 1};
            case 7 -> new float[] {0, -1, 0, -1, 0, 0, 0, 0, 1};
            case 8 -> new float[] {0, 1, 0, -1, 0, 0, 0, 0, 1};
            default -> null;
        };
        if (linear == null) return bitmap;
        matrix.setValues(linear);
        Bitmap turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (turned != bitmap) bitmap.recycle();
        return turned;
    }
}
