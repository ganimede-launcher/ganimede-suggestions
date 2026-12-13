package org.ganimede.suggestions.core;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * An engine's request asked once more over IPv4, by hand: HttpURLConnection cannot choose the address family. Its HTTP/1.1
 * GET, and the answer read to the end the answer gives, as the connection stays open.
 */
public final class Ipv4Get {
    private Ipv4Get() {}

    /**
     * The first IPv4 address of a dual-stack host's {@code all}, for a refusal with {@code status} 429 only; {@code null}
     * for any other status, if there is none, or if all are IPv4: then the refusal came over IPv4 already, and a real rate
     * limit is not asked twice.
     */
    public static Inet4Address address(int status, InetAddress... all) {
        if (status != 429) return null;
        Inet4Address first = null;
        boolean other = false;
        for (InetAddress a : all)
            if (!(a instanceof Inet4Address ipv4)) other = true;
            else if (first == null) first = ipv4;
        return other ? first : null;
    }

    /** The bytes of the GET of {@code url}, with the headers Android's HttpURLConnection sends for SuggestProvider.fetch. */
    public static byte[] request(URL url, String userAgent) {
        String file = url.getFile().isEmpty() ? "/" : url.getFile();
        String host = url.getPort() == -1 || url.getPort() == url.getDefaultPort() ? url.getHost() : url.getHost() + ":" + url.getPort();
        // in HttpURLConnection's order, without the empty Connection fetch sets: Brave refuses this request with any
        return ("GET " + file + " HTTP/1.1\r\nUser-Agent: " + userAgent + "\r\nHost: " + host
                + "\r\nAccept-Encoding: gzip\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
    }

    /** The status code of the final answer's first line, past any interim (1xx) answer and its header lines. */
    public static int status(InputStream in) throws IOException {
        while (true) {
            String line = line(in);
            if (!line.matches("HTTP/1\\.[01] [0-9]{3}( .*)?")) throw new IOException("not an HTTP/1.1 status line");
            int status = Integer.parseInt(line.substring(9, 12));
            if (status >= 200) return status;
            while (!line(in).isEmpty()) { } // the interim answer's header lines
        }
    }

    /** The body after the header lines left on {@code in} by {@link #status}: to its length, its last chunk or the end. */
    public static InputStream body(InputStream in) throws IOException {
        long length = -1;
        boolean chunked = false, gzip = false;
        for (String line = line(in); !line.isEmpty(); line = line(in)) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
            switch (name) {
                case "content-length" -> length = number(value, 10);
                case "transfer-encoding" -> chunked = value.endsWith("chunked");
                case "content-encoding" -> {
                    gzip = value.equals("gzip");
                    if (!gzip && !value.equals("identity")) throw new IOException("an encoding never asked for");
                }
                default -> { }
            }
        }
        // Transfer-Encoding wins over Content-Length (RFC 9112 §6.3); with neither, the body ends with the connection
        InputStream body = chunked || length >= 0 ? new Framed(in, chunked, chunked ? 0 : length) : in;
        return gzip ? new GZIPInputStream(body) : body;
    }

    private static long number(String text, int radix) throws IOException {
        try {
            long n = Long.parseLong(text, radix);
            if (n < 0) throw new IOException("negative length");
            return n;
        } catch (NumberFormatException e) {
            throw new IOException("not a length", e);
        }
    }

    /** A line up to LF, without CR and LF; an answer cut short is an IOException. */
    private static String line(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b == -1) throw new EOFException("answer cut short");
            line.append((char) b); // headers are ISO-8859-1
        }
        int end = line.length();
        return end > 0 && line.charAt(end - 1) == '\r' ? line.substring(0, end - 1) : line.toString();
    }

    /** The body's bytes, never a read past its end: a kept-alive connection would wait there until the read timeout. */
    private static final class Framed extends FilterInputStream {
        private boolean chunked;
        private long left; // bytes left in this chunk, or in the whole body when it has a length
        private boolean first = true;

        Framed(InputStream in, boolean chunked, long length) {
            super(in);
            this.chunked = chunked;
            left = length;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (left == 0) {
                if (!chunked) return -1;
                if (!first && !line(in).isEmpty()) throw new IOException("no CRLF after the chunk");
                first = false;
                String size = line(in);
                int extension = size.indexOf(';');
                left = number((extension < 0 ? size : size.substring(0, extension)).trim(), 16);
                if (left == 0) { // the last chunk: its trailer is never read, so nothing waits for it
                    chunked = false;
                    return -1;
                }
            }
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n == -1) throw new EOFException("answer cut short");
            left -= n;
            return n;
        }

        @Override public int available() throws IOException {
            return (int) Math.min(in.available(), left);
        }

        @Override public long skip(long n) throws IOException {
            return n <= 0 ? 0 : Math.max(0, read(new byte[(int) Math.min(n, 8192)], 0, (int) Math.min(n, 8192)));
        }

        // a reset would rewind the stream under the count of what is left: past the body's end, or short of it
        @Override public boolean markSupported() { return false; }
        @Override public synchronized void mark(int readLimit) { }
        @Override public synchronized void reset() throws IOException { throw new IOException("no mark"); }
    }
}
