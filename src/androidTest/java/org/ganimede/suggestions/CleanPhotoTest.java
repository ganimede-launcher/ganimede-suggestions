package org.ganimede.suggestions;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.ExifInterface;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.ganimede.suggestions.core.Crop;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** CleanPhoto: what leaves for the engine is the crop's points from the full-size file, re-encoded, without metadata (v8.md «Foto pulita»). */
@RunWith(AndroidJUnit4.class)
public class CleanPhotoTest {
    private static final String MAKE = "Acme"; // a word of the test's, nobody's phone
    private static final String DATE = "2026:12:12 10:00:00";

    private static ContentResolver resolver() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext().getContentResolver();
    }

    private static Uri tagged(String name, String orientation) throws IOException {
        return Photos.jpeg(name, 800, 600,
                ExifInterface.TAG_MAKE, MAKE, ExifInterface.TAG_MODEL, MAKE + " One",
                ExifInterface.TAG_DATETIME, DATE, ExifInterface.TAG_DATETIME_ORIGINAL, DATE,
                ExifInterface.TAG_GPS_LATITUDE, "45/1,0/1,0/1", ExifInterface.TAG_GPS_LATITUDE_REF, "N",
                ExifInterface.TAG_GPS_LONGITUDE, "9/1,0/1,0/1", ExifInterface.TAG_GPS_LONGITUDE_REF, "E",
                ExifInterface.TAG_ORIENTATION, orientation);
    }

    private static boolean dark(Bitmap b, int x, int y) {
        int p = b.getPixel(x, y);
        return Color.red(p) < 64 && Color.green(p) < 64 && Color.blue(p) < 64;
    }

    @Test
    public void fullSizeCrop() throws IOException {
        Uri photo = Photos.quarters("quarters.jpg", 4000, 3000);
        byte[] out = CleanPhoto.jpeg(resolver(), photo, Crop.of(4000, 3000, 0, 0, 2000, 1500));
        // the quarter is 2000×1500 in the file: long side down to 1600, not the preview's points
        assertArrayEquals(new int[] {1600, 1200}, Photos.size(out));
        Bitmap b = BitmapFactory.decodeByteArray(out, 0, out.length);
        int middle = b.getPixel(800, 600);
        assertTrue("the top left quarter, red: #" + Integer.toHexString(middle),
                Color.red(middle) > 192 && Color.green(middle) < 64 && Color.blue(middle) < 64);
    }

    @Test
    public void aSmallCropKeepsItsSize() throws IOException {
        Uri photo = Photos.jpeg("small.jpg", 800, 600);
        assertArrayEquals(new int[] {400, 300}, Photos.size(CleanPhoto.jpeg(resolver(), photo, Crop.of(800, 600, 0, 0, 400, 300))));
    }

    @Test
    public void stripsMetadata() throws IOException {
        Uri photo = tagged("tagged.jpg", "6"); // rotate 90: shown 600×800
        byte[] out = CleanPhoto.jpeg(resolver(), photo, Crop.whole(600, 800));
        String bytes = new String(out, StandardCharsets.ISO_8859_1);
        assertFalse("no make or model", bytes.contains(MAKE));
        assertFalse("no date", bytes.contains("2026:12:12"));
        ExifInterface tags = new ExifInterface(new ByteArrayInputStream(out));
        assertFalse("no GPS", tags.getLatLong(new float[2]));
        assertNull("no date tag", tags.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL));
        // android.media.ExifInterface reports a missing orientation as 0 (undefined), not as the default given
        int orientation = tags.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
        assertTrue("the points are turned, no tag turns them again: " + orientation, orientation == 0 || orientation == 1);
        assertArrayEquals("width and height swapped", new int[] {600, 800}, Photos.size(out));
    }

    @Test
    public void mirroredPhotoComesOutMirrored() throws IOException {
        Uri photo = tagged("mirrored.jpg", "2"); // black band on the file's left fifth, flipped horizontally when shown
        byte[] out = CleanPhoto.jpeg(resolver(), photo, Crop.whole(800, 600));
        Bitmap b = BitmapFactory.decodeByteArray(out, 0, out.length);
        assertTrue("the band is on the right", dark(b, 720, 300));
        assertFalse("and no longer on the left", dark(b, 80, 300));
    }

    @Test
    public void anUnreadablePhotoIsAnIOException() throws IOException {
        File file = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), "broken.jpg");
        try (OutputStream out = new FileOutputStream(file)) {
            out.write("not a photo".getBytes(StandardCharsets.US_ASCII));
        }
        assertThrows(IOException.class, () -> CleanPhoto.jpeg(resolver(), Photos.uri(file.getName()), Crop.whole(800, 600)));
    }

    @Test public void fileUrisAreRefusedEvenForAValidJpeg() throws IOException {
        Photos.jpeg("file-jpeg.jpg", 800, 600);
        Uri file = Uri.fromFile(Photos.file("file-jpeg.jpg"));
        assertThrows(IOException.class, () -> CleanPhoto.jpeg(resolver(), file, Crop.whole(800, 600)));
    }

    @Test public void fileUrisAreRefusedBeforePreview() throws IOException {
        Photos.jpeg("file-preview.jpg", 800, 600);
        assertThrows(IOException.class, () -> CleanPhoto.preview(resolver(), Uri.fromFile(Photos.file("file-preview.jpg"))));
    }
}
