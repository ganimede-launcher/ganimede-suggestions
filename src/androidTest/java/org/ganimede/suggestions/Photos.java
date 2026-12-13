package org.ganimede.suggestions;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;

import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Test photos: real JPEG files written by the test in the plugin's cache, with the EXIF fields it asks for. */
final class Photos {
    private Photos() {}

    /**
     * A {@code width}×{@code height} JPEG, white, with a black band over the left fifth, and these EXIF fields
     * (name, value, name, value…); its debug provider address.
     */
    static Uri jpeg(String name, int width, int height, String... exif) throws IOException {
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565); // half the memory of ARGB: 4000×3000 fits API 26
        Canvas c = new Canvas(b);
        c.drawColor(Color.WHITE);
        Paint black = new Paint();
        black.setColor(Color.BLACK);
        c.drawRect(0, 0, width / 5f, height, black);
        return write(name, b, exif);
    }

    /** A {@code width}×{@code height} JPEG in four quarters: red top left, green top right, blue bottom left, white bottom right. */
    static Uri quarters(String name, int width, int height) throws IOException {
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        int[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.WHITE};
        for (int i = 0; i < 4; i++) {
            p.setColor(colors[i]);
            float x = i % 2 * width / 2f, y = i / 2 * height / 2f;
            c.drawRect(x, y, x + width / 2f, y + height / 2f, p);
        }
        return write(name, b);
    }

    private static Uri write(String name, Bitmap b, String... exif) throws IOException {
        File file = file(name);
        try (OutputStream out = new FileOutputStream(file)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, 95, out)) throw new IOException("JPEG not written");
        } finally {
            b.recycle();
        }
        if (exif.length > 0) {
            ExifInterface tags = new ExifInterface(file.getPath());
            for (int i = 0; i < exif.length; i += 2) tags.setAttribute(exif[i], exif[i + 1]);
            tags.saveAttributes();
        }
        return uri(name);
    }

    static Uri uri(String name) {
        return new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(PhotoFaultProvider.AUTHORITY)
                .appendPath("file").appendPath(name).build();
    }

    static File file(String name) {
        return new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), name);
    }

    /** Width and height of an encoded image. */
    static int[] size(byte[] image) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, o);
        return new int[] {o.outWidth, o.outHeight};
    }
}
