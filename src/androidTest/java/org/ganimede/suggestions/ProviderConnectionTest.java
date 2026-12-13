package org.ganimede.suggestions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Capture the real provider request after Android's HTTP stack has added its headers. */
@RunWith(AndroidJUnit4.class)
public class ProviderConnectionTest {
    @Test
    public void connectionIsEmptyOrAbsentOnTheWire() throws Exception {
        ExecutorService work = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 1, LOOPBACK)) {
            server.setSoTimeout(5000);
            Future<List<String>> request = work.submit(() -> {
                try (Socket socket = server.accept()) {
                    List<String> lines = request(socket);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                            + "Content-Length: 12\r\nConnection: close\r\n\r\n[\"meteo\",[]]").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    return lines;
                }
            });
            // The provider's real fetch, pointed at the loopback server: Android's HTTP stack adds its headers on the way.
            assertEquals(Collections.emptyList(), SuggestProvider.fetch("http://127.0.0.1:" + server.getLocalPort() + "/?q=meteo", null));
            List<String> lines = request.get(5, TimeUnit.SECONDS);
            assertEquals("GET /?q=meteo HTTP/1.1", lines.get(0));
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (colon >= 0 && line.substring(0, colon).equalsIgnoreCase("Connection"))
                    assertEquals("Connection must be empty or absent; raw request: " + lines, "", line.substring(colon + 1).trim());
            }
        } finally {
            work.shutdownNow();
        }
    }

    private static final Inet4Address LOOPBACK = loopback();

    /**
     * On an IPv4-only network the refusal came over IPv4 already: a real rate limit is not asked twice. Loopback is
     * 127.0.0.1 alone, as an IPv4-only network's host; the retry for a dual-stack host is Ipv4GetTest's choice.
     */
    @Test
    public void aRefusedRequestOnAnIpv4OnlyHostIsNotAskedAgain() throws Exception {
        ExecutorService work = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 2, LOOPBACK)) {
            server.setSoTimeout(5000);
            Future<?> refused = work.submit(() -> {
                try (Socket socket = server.accept()) {
                    request(socket);
                    socket.getOutputStream().write(("HTTP/1.1 429 Too Many Requests\r\nContent-Length: 0\r\n"
                            + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                }
                return null;
            });
            assertThrows(IOException.class,
                    () -> SuggestProvider.fetch("http://127.0.0.1:" + server.getLocalPort() + "/?q=meteo", null));
            refused.get(5, TimeUnit.SECONDS);
            assertNull("asked again on an IPv4-only host", pending(server));
        } finally {
            work.shutdownNow();
        }
    }

    /** Testers' phones reach Brave over IPv6 and every request is refused: the retry over IPv4 asks the same request. */
    @Test
    public void theRetryIsTheSameRequestAndReadsAKeptAliveAnswer() throws Exception {
        ExecutorService work = Executors.newSingleThreadExecutor();
        CountDownLatch read = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 2, LOOPBACK)) {
            server.setSoTimeout(5000);
            Future<List<List<String>>> requests = work.submit(() -> {
                List<List<String>> both = new ArrayList<>();
                try (Socket first = server.accept()) {
                    both.add(request(first));
                    first.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                            + "Content-Length: 12\r\nConnection: close\r\n\r\n[\"meteo\",[]]").getBytes(StandardCharsets.US_ASCII));
                }
                try (Socket again = server.accept()) {
                    both.add(request(again));
                    // as Brave answers: a length, and the connection kept alive after the body
                    again.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 24\r\n"
                            + "Connection: keep-alive\r\n\r\n[\"meteo\",[\"meteo oggi\"]]").getBytes(StandardCharsets.US_ASCII));
                    again.getOutputStream().flush();
                    read.await(5, TimeUnit.SECONDS);
                }
                return both;
            });
            String url = "http://127.0.0.1:" + server.getLocalPort() + "/?q=meteo";
            assertEquals(Collections.emptyList(), SuggestProvider.fetch(url, null));
            List<String> rows = SuggestProvider.fetch(LOOPBACK, new URL(url), null);
            read.countDown();
            assertEquals(Collections.singletonList("meteo oggi"), rows);
            List<List<String>> both = requests.get(5, TimeUnit.SECONDS);
            // the same request, without the Connection that fetch empties: Brave refuses the hand-made one with any
            List<String> first = new ArrayList<>(both.get(0));
            first.removeIf(line -> line.regionMatches(true, 0, "Connection:", 0, 11));
            assertEquals("the same request once more", first, both.get(1));
        } finally {
            read.countDown();
            work.shutdownNow();
        }
    }

    /** A socket of the retry's own would skip the user's proxy: their real address, or a dial that cannot connect. */
    @Test
    public void theRetryNeverDialsPastTheSystemProxy() throws Exception {
        ProxySelector system = ProxySelector.getDefault();
        try (ServerSocket server = new ServerSocket(0, 1, LOOPBACK); ServerSocket proxy = new ServerSocket(0, 1, LOOPBACK)) {
            ProxySelector.setDefault(new ProxySelector() {
                @Override public List<Proxy> select(URI uri) {
                    return Collections.singletonList(new Proxy(Proxy.Type.HTTP, proxy.getLocalSocketAddress()));
                }

                @Override public void connectFailed(URI uri, SocketAddress address, IOException e) {}
            });
            URL url = new URL("http://127.0.0.1:" + server.getLocalPort() + "/?q=meteo");
            assertThrows(IOException.class, () -> SuggestProvider.fetch(LOOPBACK, url, null));
            assertNull("dialled the engine directly, past the proxy", pending(server));
            assertNull("asked once more through the proxy", pending(proxy));
        } finally {
            ProxySelector.setDefault(system);
        }
    }

    /** The retry ends within 3 s, handshake, headers and body, even if each byte comes within the read timeout. */
    @Test
    public void aDrippingAnswerEndsTheRetryWithinItsDeadline() throws Exception {
        ExecutorService work = Executors.newFixedThreadPool(2);
        try (ServerSocket server = new ServerSocket(0, 1, LOOPBACK)) {
            server.setSoTimeout(5000);
            work.submit(() -> {
                try (Socket socket = server.accept()) {
                    request(socket);
                    OutputStream out = socket.getOutputStream();
                    out.write("HTTP/1.1 200 OK\r\nX-Drip: ".getBytes(StandardCharsets.US_ASCII));
                    while (true) { // a header that never ends, a byte a second: the server's pace, not a wait of the test's
                        out.write('a');
                        out.flush();
                        Thread.sleep(1000);
                    }
                }
            });
            URL url = new URL("http://127.0.0.1:" + server.getLocalPort() + "/?q=meteo");
            Future<List<String>> retry = work.submit(() -> SuggestProvider.fetch(LOOPBACK, url, null));
            try {
                retry.get(3500, TimeUnit.MILLISECONDS);
                fail("rows from an answer that never ended");
            } catch (ExecutionException e) {
                assertTrue("an IOException, not " + e.getCause(), e.getCause() instanceof IOException);
            } catch (TimeoutException e) {
                fail("the retry still reads a dripping answer after 3.5 s; it must end within 3 s");
            }
        } finally {
            work.shutdownNow(); // the dripping server stops and closes its socket, which ends a retry still reading
        }
    }

    /**
     * Brave refuses with 429 a connection that resumes a TLS session (see the shared context's comment): the retry comes
     * within the refused try's session lifetime, so each retry gets a TLS context of its own, with no session to resume.
     */
    @Test
    public void everyRetryHasATlsContextOfItsOwn() throws Exception {
        assertNotSame("a retry's TLS context is shared, with the sessions of earlier connections",
                SuggestProvider.retryTls(), SuggestProvider.retryTls());
    }

    private static Inet4Address loopback() {
        try {
            return (Inet4Address) InetAddress.getByName("127.0.0.1"); // a literal: no DNS
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** A connection {@code server} already holds, closed; {@code null} if there is none. */
    private static Socket pending(ServerSocket server) throws IOException {
        server.setSoTimeout(1); // a connection made before this call is already queued: nothing is waited for
        try (Socket socket = server.accept()) {
            return socket;
        } catch (SocketTimeoutException e) {
            return null;
        }
    }

    /** The request line and the headers {@code socket} receives. */
    private static List<String> request(Socket socket) throws IOException {
        socket.setSoTimeout(5000);
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        List<String> lines = new ArrayList<>();
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) lines.add(line);
        return lines;
    }
}
