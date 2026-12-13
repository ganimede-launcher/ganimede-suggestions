package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/** Body.read: the answer as UTF-8 text, at most 64 KiB (CONTRACT.md §2: larger is a network failure). */
public class BodyTest {
    private static final int LIMIT = 64 * 1024;
    // the clock starts where a phone's nanoTime could be (seconds since boot), not at 0
    private static final long BOOT = TimeUnit.SECONDS.toNanos(5000);

    private static String read(byte[] bytes) throws IOException {
        return Body.read(new ByteArrayInputStream(bytes), LIMIT);
    }

    /** Refused = null or IOException: either way the provider answers null. */
    private static boolean refused(byte[] bytes) {
        try {
            return read(bytes) == null;
        } catch (IOException e) {
            return true;
        }
    }

    @Test
    public void exactly64KiBIsReadWhole() throws IOException {
        // "a" + 21845 × "€" (3 bytes each) = 65536 bytes: characters cross every 2^n boundary a buffer could have
        String text = "a" + "€".repeat(21845);
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        assertEquals("fixture is 64 KiB", LIMIT, bytes.length);
        assertEquals(text, read(bytes));
    }

    @Test
    public void oneByteOver64KiBIsRefused() {
        assertTrue("65537 bytes are refused", refused("x".repeat(LIMIT + 1).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void utf8IsDecoded() throws IOException {
        String text = "[\"città\",[\"più – 東京 😀\"]]";
        assertEquals(text, read(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void emptyBodyIsEmptyText() throws IOException {
        assertEquals("", read(new byte[0]));
    }

    /** {@code text} one byte per read, each read (the end too) moving {@code clock} on by {@code stepMs}; no real time passes. */
    private static InputStream slow(String text, long[] clock, long stepMs) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new InputStream() {
            private int next;

            @Override
            public int read() {
                clock[0] += TimeUnit.MILLISECONDS.toNanos(stepMs);
                return next == bytes.length ? -1 : bytes[next++] & 0xff;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                int c = read();
                if (c == -1) return -1;
                b[off] = (byte) c;
                return 1;
            }
        };
    }

    @Test
    public void slowAnswerWithin3SecondsIsReadWhole() throws IOException {
        long[] clock = {BOOT};
        // 10 bytes + the end = 11 reads of 250 ms: 2750 ms in all
        assertEquals("0123456789", Body.read(slow("0123456789", clock, 250), LIMIT, () -> clock[0]));
    }

    @Test
    public void slowAnswerPast3SecondsIsRefused() {
        long[] clock = {BOOT};
        // one byte a second: each read is within the connection's 1500 ms, the whole answer is not within 3000 ms
        assertThrows("10 bytes at one a second: refused after 3000 ms in all", IOException.class,
                () -> Body.read(slow("0123456789", clock, 1000), LIMIT, () -> clock[0]));
    }
}
