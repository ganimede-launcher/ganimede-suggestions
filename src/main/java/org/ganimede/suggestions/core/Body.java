package org.ganimede.suggestions.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** The engine's answer as text. */
public final class Body {
    private static final long DEADLINE_NS = TimeUnit.MILLISECONDS.toNanos(3000);

    private Body() {}

    /** The UTF-8 text of {@code in}; refused (CONTRACT.md §2: network failure) past {@code limit} bytes or 3000 ms in all. */
    public static String read(InputStream in, int limit) throws IOException {
        return read(in, limit, System::nanoTime);
    }

    /** As {@link #read(InputStream, int)}, with the time read from {@code nanoTime}. */
    public static String read(InputStream in, int limit, LongSupplier nanoTime) throws IOException {
        return new String(bytes(in, limit, nanoTime), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** A binary body, with the same byte limit as text; the caller sets its own read timeout. */
    public static byte[] bytes(InputStream in, int limit) throws IOException {
        return bytes(in, limit, null);
    }

    private static byte[] bytes(InputStream in, int limit, LongSupplier nanoTime) throws IOException {
        long start = nanoTime == null ? 0 : nanoTime.getAsLong();
        InputStream counted = new CountingReader(in, limit);
        ByteArrayOutputStream body = new ByteArrayOutputStream(); // InputStream.readAllBytes is API 33
        byte[] buffer = new byte[8192];
        while (true) {
            int n = counted.read(buffer);
            // each read is bounded by the connection's read timeout, the whole answer only here
            if (nanoTime != null && nanoTime.getAsLong() - start > DEADLINE_NS) throw new IOException("answer slower than 3000 ms");
            if (n == -1) return body.toByteArray();
            body.write(buffer, 0, n);
        }
    }
}
