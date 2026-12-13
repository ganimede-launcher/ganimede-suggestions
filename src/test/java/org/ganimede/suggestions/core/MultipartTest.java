package org.ganimede.suggestions.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

/** Multipart: the exact bytes of a one-part multipart/form-data body (RFC 7578), and their count for setFixedLengthStreamingMode. */
public class MultipartTest {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    public void theContentTypeNamesTheBoundary() {
        assertEquals("multipart/form-data; boundary=b0und4ry", Multipart.type("b0und4ry"));
    }

    @Test
    public void aFilePartIsPhotoJpgOfTypeImageJpeg() throws Exception {
        ByteArrayOutputStream want = new ByteArrayOutputStream();
        want.write(ascii("--b0und4ry\r\n"
                + "Content-Disposition: form-data; name=\"encoded_image\"; filename=\"photo.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n"
                + "\r\n"));
        want.write(JPEG);
        want.write(ascii("\r\n--b0und4ry--\r\n"));
        byte[] body = Multipart.file("b0und4ry", "encoded_image", JPEG);
        assertArrayEquals(want.toByteArray(), body);
        // 12 + 76 + 26 + 2 header bytes, 4 of JPEG, 2 + 14 closing: the length the connection declares
        assertEquals(136, body.length);
    }

    @Test
    public void aTextPartHasNoFileNameAndNoType() {
        byte[] body = Multipart.text("b0und4ry", "imageBin", "/9j/2Q==");
        assertArrayEquals(ascii("--b0und4ry\r\n"
                + "Content-Disposition: form-data; name=\"imageBin\"\r\n"
                + "\r\n"
                + "/9j/2Q==\r\n"
                + "--b0und4ry--\r\n"), body);
        assertEquals(12 + 49 + 2 + 10 + 14, body.length);
    }
}
