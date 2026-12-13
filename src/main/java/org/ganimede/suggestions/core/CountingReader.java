package org.ganimede.suggestions.core;

import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.IOException;

/** A stream that stops with an IOException once more than {@code limit} bytes have been read through it. */
public final class CountingReader extends FilterInputStream {
    private final long limit;
    private long count;

    public CountingReader(InputStream in, long limit) {
        super(in);
        if (limit < 0) throw new IllegalArgumentException("negative limit");
        this.limit = limit;
    }

    private void counted(long n) throws IOException {
        if (n > 0 && (count += n) > limit) throw new IOException("body over limit");
    }

    @Override public int read() throws IOException {
        int b = in.read();
        if (b != -1) counted(1);
        return b;
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
        // Read at most one byte past the limit, including on an unbounded source.
        long remaining = Math.max(0, limit - count);
        int n = in.read(b, off, remaining >= len ? len : (int) remaining + 1);
        counted(n);
        return n;
    }

    @Override public long skip(long n) throws IOException {
        byte[] buffer = new byte[8192];
        long skipped = 0;
        while (skipped < n) {
            int got = read(buffer, 0, (int) Math.min(buffer.length, n - skipped));
            if (got == -1) break;
            skipped += got;
        }
        return skipped;
    }

    @Override public boolean markSupported() { return false; }
    @Override public synchronized void mark(int readLimit) { }
    @Override public synchronized void reset() throws IOException { throw new IOException("no mark"); }
}
