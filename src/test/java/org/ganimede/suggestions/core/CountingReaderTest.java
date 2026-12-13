package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import org.junit.Test;

/** CountingReader: the photo is read through it, and it stops at 32 MiB (v8.md «Limiti»). */
public class CountingReaderTest {
    private static final long MIB_32 = 32L * 1024 * 1024; // 33 554 432

    /** {@code size} zero bytes, without holding them. */
    private static final class Zeros extends InputStream {
        private long left;

        Zeros(long size) {
            left = size;
        }

        @Override
        public int read() {
            if (left == 0) return -1;
            left--;
            return 0;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (left == 0) return -1;
            int n = (int) Math.min(len, left);
            Arrays.fill(b, off, off + n, (byte) 0);
            left -= n;
            return n;
        }
    }

    private static long drain(InputStream in) throws IOException {
        long total = 0;
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer, 0, buffer.length)) != -1; ) total += n;
        return total;
    }

    @Test
    public void exactly32MiBPass() throws IOException {
        try (InputStream in = new CountingReader(new Zeros(MIB_32), MIB_32)) {
            assertEquals(MIB_32, drain(in));
        }
    }

    @Test
    public void oneByteMoreStops() {
        assertThrows(IOException.class, () -> {
            try (InputStream in = new CountingReader(new Zeros(MIB_32 + 1), MIB_32)) {
                drain(in);
            }
        });
    }

    @Test
    public void theByteAfter32MiBStopsASingleByteReadToo() throws IOException {
        try (InputStream in = new CountingReader(new Zeros(MIB_32 + 1), MIB_32)) {
            byte[] buffer = new byte[8192];
            for (long read = 0; read < MIB_32; ) {
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, MIB_32 - read));
                assertTrue("the first 32 MiB are read", n > 0);
                read += n;
            }
            assertThrows("read() counts too", IOException.class, in::read);
        }
    }
}
