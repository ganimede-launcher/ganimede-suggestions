package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

/**
 * PhotoEngines: the three engines of CONTRACT.md §3 and their answers, written out from the curl of 12/12 (issue 273, v8.md
 * «Ricerca da foto»: Google Lens 303 + Location, Bing 302 + a relative Location, TinEye 200 + JSON with query_hash).
 */
public class PhotoEnginesTest {
    private static final String BOUNDARY = "GanimedeBoundary";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9}; // SOI + EOI
    private static final String JPEG_BASE64 = "/9j/2Q=="; // the four bytes above, by hand: 111111|111101|100011|111111|110110|01(0000)
    private static final String HASH = "0123456789abcdef0123456789abcdef01234567"; // 40 hex digits

    private static String latin1(byte[] body) {
        return new String(body, StandardCharsets.ISO_8859_1); // one char per byte: the JPEG's bytes stay findable
    }

    // known

    @Test
    public void theThreeEnginesAreKnown() {
        assertTrue(PhotoEngines.known("Google Lens"));
        assertTrue(PhotoEngines.known("Bing"));
        assertTrue(PhotoEngines.known("TinEye"));
    }

    @Test
    public void noneYandexUnknownAndNullAreNotKnown() {
        assertFalse("None is Ganimede's off, never sent", PhotoEngines.known("None"));
        assertFalse("Yandex was dropped (decision 20)", PhotoEngines.known("Yandex"));
        assertFalse("names are exact", PhotoEngines.known("bing"));
        assertFalse("an unknown name", PhotoEngines.known("Picsearch"));
        assertFalse("no engine extra", PhotoEngines.known(null));
    }

    // upload

    @Test
    public void googleLensGetsTheFileAsEncodedImage() {
        PhotoEngines.Upload up = PhotoEngines.upload("Google Lens", BOUNDARY, JPEG);
        assertEquals("https://lens.google.com/v3/upload", up.url());
        String body = latin1(up.body());
        assertTrue("file part encoded_image named photo.jpg: " + body,
                body.contains("Content-Disposition: form-data; name=\"encoded_image\"; filename=\"photo.jpg\"\r\n"));
        assertTrue("the JPEG's own bytes", body.contains(latin1(JPEG)));
    }

    @Test
    public void bingGetsTheJpegAsBase64TextInImageBin() {
        PhotoEngines.Upload up = PhotoEngines.upload("Bing", BOUNDARY, JPEG);
        assertEquals("https://www.bing.com/images/search?view=detailv2&iss=sbiupload&FORM=SBIHMP&sbisrc=ImgDropper&idpbck=1",
                up.url());
        String body = latin1(up.body());
        assertTrue("text part imageBin, no file name: " + body,
                body.contains("Content-Disposition: form-data; name=\"imageBin\"\r\n\r\n" + JPEG_BASE64 + "\r\n"));
        assertFalse("never the raw bytes", body.contains(latin1(JPEG)));
    }

    @Test
    public void tinEyeGetsTheFileAsImage() {
        PhotoEngines.Upload up = PhotoEngines.upload("TinEye", BOUNDARY, JPEG);
        assertEquals("https://tineye.com/api/v1/result_json/", up.url());
        String body = latin1(up.body());
        assertTrue("file part image named photo.jpg: " + body,
                body.contains("Content-Disposition: form-data; name=\"image\"; filename=\"photo.jpg\"\r\n"));
        assertTrue("the JPEG's own bytes", body.contains(latin1(JPEG)));
    }

    @Test
    public void anUnknownEngineHasNoUpload() {
        assertNull(PhotoEngines.upload("Yandex", BOUNDARY, JPEG));
        assertNull(PhotoEngines.upload(null, BOUNDARY, JPEG));
    }

    // result: the three saved answers

    @Test
    public void googleLensResultIsItsLocation() {
        String page = "https://www.google.com/search?vsrid=CKmG7Yjq2YSkARCB&gsessionid=Qm9vaw";
        assertEquals(page, PhotoEngines.result("Google Lens", 303, page, ""));
    }

    @Test
    public void bingResultIsItsRelativeLocationOnBing() {
        assertEquals("https://www.bing.com/images/search?view=detailV2&insightsToken=bcid_TmV3",
                PhotoEngines.result("Bing", 302, "/images/search?view=detailV2&insightsToken=bcid_TmV3", ""));
    }

    @Test
    public void tinEyeResultIsTheSearchOfItsQueryHash() {
        assertEquals("https://tineye.com/search/" + HASH,
                PhotoEngines.result("TinEye", 200, null, "{\"query_hash\": \"" + HASH + "\"}"));
    }

    // result: refused

    @Test
    public void anotherHostIsRefused() {
        assertNull(PhotoEngines.result("Google Lens", 303, "https://evil.example/search?vsrid=x", ""));
        assertNull("a longer host that starts like Google's",
                PhotoEngines.result("Google Lens", 303, "https://www.google.com.evil.example/search?vsrid=x", ""));
        assertNull("user info before another host",
                PhotoEngines.result("Google Lens", 303, "https://www.google.com@evil.example/search?vsrid=x", ""));
        assertNull("Bing answers with a path, never another host",
                PhotoEngines.result("Bing", 302, "https://evil.example/images/search?view=detailV2&insightsToken=x", ""));
        assertNull("a network-path reference leaves Bing",
                PhotoEngines.result("Bing", 302, "//evil.example/images/search?view=detailV2&insightsToken=x", ""));
    }

    @Test
    public void anotherPathOnTheEnginesHostIsRefused() {
        assertNull("Google's redirector would open any page",
                PhotoEngines.result("Google Lens", 303, "https://www.google.com/url?q=https://evil.example/", ""));
        assertNull("Bing's redirector would open any page",
                PhotoEngines.result("Bing", 302, "/ck/a?u=https://evil.example/", ""));
    }

    @Test
    public void httpIsRefused() {
        assertNull(PhotoEngines.result("Google Lens", 303, "http://www.google.com/search?vsrid=x", ""));
    }

    @Test
    public void aMissingLocationIsRefused() {
        assertNull(PhotoEngines.result("Google Lens", 303, null, ""));
        assertNull(PhotoEngines.result("Bing", 302, null, ""));
    }

    @Test
    public void aWrongStatusIsRefused() {
        assertNull("Lens answers 303", PhotoEngines.result("Google Lens", 200, "https://www.google.com/search?vsrid=x", ""));
        assertNull("Bing answers 302",
                PhotoEngines.result("Bing", 200, "/images/search?view=detailV2&insightsToken=x", ""));
        assertNull("TinEye answers 200",
                PhotoEngines.result("TinEye", 500, null, "{\"query_hash\": \"" + HASH + "\"}"));
    }

    @Test
    public void aQueryHashThatIsNotFortyHexDigitsIsRefused() {
        assertNull("not hex", PhotoEngines.result("TinEye", 200, null,
                "{\"query_hash\": \"../../../../evil.example/0123456789abcdef0123\"}"));
        assertNull("39 digits", PhotoEngines.result("TinEye", 200, null,
                "{\"query_hash\": \"" + HASH.substring(1) + "\"}"));
        assertNull("41 digits", PhotoEngines.result("TinEye", 200, null,
                "{\"query_hash\": \"" + HASH + "0\"}"));
    }

    @Test
    public void brokenJsonIsRefused() {
        assertNull("cut short", PhotoEngines.result("TinEye", 200, null, "{\"query_hash\": \"" + HASH + "\""));
        assertNull("an HTML page", PhotoEngines.result("TinEye", 200, null, "<html><body>" + HASH + "</body></html>"));
        assertNull("no body", PhotoEngines.result("TinEye", 200, null, null));
    }

    @Test
    public void anUnknownEngineHasNoResult() {
        assertNull(PhotoEngines.result("Yandex", 303, "https://www.google.com/search?vsrid=x", ""));
    }
}
