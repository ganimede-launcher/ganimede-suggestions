package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import org.junit.Test;

/** Ipv4Get: the request SuggestProvider asks once more over IPv4 when an engine refuses it, and the answer's body. */
public class Ipv4GetTest {
    private static final String UA = "Dalvik/2.1.0 (Linux; U; Android 14)";

    private static InetAddress ip(String literal) throws IOException {
        return InetAddress.getByName(literal); // a literal: no DNS
    }

    private static InputStream wire(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String body(InputStream in) throws IOException {
        return Body.read(Ipv4Get.body(in), 64 * 1024);
    }

    private static String body(String answer) throws IOException {
        return body(wire(answer));
    }

    @Test
    public void theFirstIpv4AddressIsDialled() throws IOException {
        assertEquals(ip("192.0.2.1"), Ipv4Get.address(429, ip("2001:db8::1"), ip("192.0.2.1"), ip("198.51.100.1")));
    }

    @Test
    public void aHostWithOnlyIpv6HasNoAddress() throws IOException {
        assertNull(Ipv4Get.address(429, ip("2001:db8::1"), ip("2001:db8::2")));
    }

    @Test
    public void anIpv4OnlyHostIsNotAskedAgain() throws IOException {
        // on an IPv4-only network the refusal came over IPv4 already: a real rate limit is not asked twice
        assertNull(Ipv4Get.address(429, ip("192.0.2.1")));
        assertNull(Ipv4Get.address(429, ip("192.0.2.1"), ip("198.51.100.1")));
    }

    @Test public void onlyTooManyRequestsIsRetried() throws IOException {
        InetAddress v6 = ip("2001:db8::1"), v4 = ip("192.0.2.1");
        for (int status : new int[] {503, 403, 301}) assertNull(String.valueOf(status), Ipv4Get.address(status, v6, v4));
        assertEquals(v4, Ipv4Get.address(429, v6, v4));
    }

    @Test
    public void theRequestIsTheOneHttpUrlConnectionSends() throws IOException {
        // no Connection: Brave refuses this request with any, even the empty one HttpURLConnection is answered with
        assertEquals("GET /api/suggest?q=meteo HTTP/1.1\r\nUser-Agent: " + UA + "\r\nHost: search.example\r\n"
                        + "Accept-Encoding: gzip\r\n\r\n",
                new String(Ipv4Get.request(new URL("https://search.example/api/suggest?q=meteo"), UA), StandardCharsets.ISO_8859_1));
    }

    @Test
    public void aPortOtherThanTheSchemesIsInTheHost() throws IOException {
        assertEquals("GET / HTTP/1.1\r\nUser-Agent: " + UA + "\r\nHost: 127.0.0.1:8080\r\nAccept-Encoding: gzip\r\n\r\n",
                new String(Ipv4Get.request(new URL("http://127.0.0.1:8080"), UA), StandardCharsets.ISO_8859_1));
    }

    @Test
    public void theStatusIsReadOffTheStatusLine() throws IOException {
        assertEquals(429, Ipv4Get.status(wire("HTTP/1.1 429 Too Many Requests\r\n")));
        assertEquals(200, Ipv4Get.status(wire("HTTP/1.1 200 \r\n"))); // Startpage sends no reason phrase
    }

    @Test
    public void anythingButAnHttpStatusLineIsRefused() {
        for (String line : new String[] {"", "SSH-2.0-OpenSSH\r\n", "HTTP/1.1 2x0 OK\r\n", "HTTP/1.1\r\n"})
            assertThrows(line, IOException.class, () -> Ipv4Get.status(wire(line)));
    }

    @Test
    public void interimAnswersBeforeTheFinalOneAreSkipped() throws IOException {
        // 100 Continue and 103 Early Hints (RFC 9110 §15.2) come before the final answer, headers and all
        InputStream in = wire("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 103 Early Hints\r\nLink: </app.css>; rel=preload\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Length: 12\r\n\r\n[\"meteo\",[]]");
        assertEquals("the final answer's status", 200, Ipv4Get.status(in));
        assertEquals("the final answer's body", "[\"meteo\",[]]", body(in));
    }

    @Test
    public void contentLengthEndsTheBodyOnAKeptAliveConnection() throws IOException {
        // Brave: Content-Length, Connection: keep-alive; what follows belongs to no answer of ours
        assertEquals("[\"meteo\",[]]", body("Content-Type: application/json\r\nContent-Length: 12\r\n\r\n[\"meteo\",[]]NEXT"));
    }

    @Test
    public void chunksAreJoinedAndTheLastOneEndsTheBody() throws IOException {
        // DuckDuckGo and Google: chunked; a chunk extension is ignored
        assertEquals("[\"meteo\",[]]", body("transfer-encoding: chunked\r\n\r\n5\r\n[\"met\r\n7;x=y\r\neo\",[]]\r\n0\r\n\r\nNEXT"));
    }

    @Test
    public void gzipIsInflated() throws IOException {
        // Google with Accept-Encoding: gzip: gzip inside chunks
        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(zipped)) {
            gzip.write("[\"meteo\",[\"meteo oggi\"]]".getBytes(StandardCharsets.UTF_8));
        }
        byte[] data = zipped.toByteArray();
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        answer.write(("Content-Encoding: gzip\r\nTransfer-Encoding: chunked\r\n\r\n" + Integer.toHexString(data.length) + "\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        answer.write(data);
        answer.write("\r\n0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        assertEquals("[\"meteo\",[\"meteo oggi\"]]", body(new ByteArrayInputStream(answer.toByteArray())));
    }

    @Test
    public void withoutLengthTheBodyEndsWithTheConnection() throws IOException {
        assertEquals("[\"meteo\",[]]", body("Content-Type: application/json\r\n\r\n[\"meteo\",[]]"));
    }

    @Test
    public void aBrokenAnswerIsRefused() {
        for (String answer : new String[] {
                "Content-Length: 12\r\n\r\n[\"meteo\"", // cut short
                "Content-Length: -1\r\n\r\n",
                "Content-Length: x\r\n\r\n",
                "Transfer-Encoding: chunked\r\n\r\nzz\r\n",
                "Transfer-Encoding: chunked\r\n\r\n-1\r\n",
                "Transfer-Encoding: chunked\r\n\r\n2\r\nabXY\r\n0\r\n\r\n", // no CRLF after the chunk
                "Transfer-Encoding: chunked\r\n\r\n5\r\nab", // cut short
                "Content-Encoding: br\r\nContent-Length: 2\r\n\r\n[]", // never asked for
                "Content-Length: 2\r\n", // headers cut short
        })
            assertThrows(answer, IOException.class, () -> body(answer));
    }

    @Test
    public void aFramedBodyCannotBeRewound() throws IOException {
        // a reset under the body's own count of what is left would read past its end, or short of it
        for (String answer : new String[] {
                "Content-Length: 12\r\n\r\n[\"meteo\",[]]",
                "Transfer-Encoding: chunked\r\n\r\nc\r\n[\"meteo\",[]]\r\n0\r\n\r\n",
        }) {
            InputStream body = Ipv4Get.body(wire(answer));
            assertFalse(answer, body.markSupported());
            body.mark(64);
            assertEquals(answer, '[', body.read());
            assertThrows(answer, IOException.class, body::reset);
        }
    }
}
