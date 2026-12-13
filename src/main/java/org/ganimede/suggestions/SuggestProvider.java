package org.ganimede.suggestions;

import android.app.SearchManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.security.NetworkSecurityPolicy;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URISyntaxException;
import java.security.GeneralSecurityException;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.ganimede.suggestions.core.Ask;
import org.ganimede.suggestions.core.Body;
import org.ganimede.suggestions.core.CountingReader;
import org.ganimede.suggestions.core.Engines;
import org.ganimede.suggestions.core.Ipv4Get;
import org.ganimede.suggestions.core.Rows;

/** The engine's suggestions for the caller's text (CONTRACT.md §2); Android lets in only callers holding the permission (§1). */
public final class SuggestProvider extends ContentProvider {
    private static final String TAG = "Suggestions";
    private static final String[] COLUMNS = {SearchManager.SUGGEST_COLUMN_TEXT_1};
    private static final int TIMEOUT_MS = 1500;
    private static final int RETRY_MS = 3000; // the whole IPv4 retry: connect, handshake, headers and body
    private static final int MAX_BODY = 64 * 1024;

    /** The process starts here: what a Lens Android killed left (cookies, storage, cache) goes, before any WebView starts. */
    @Override
    public boolean onCreate() {
        delete(new File(getContext().getDataDir(), "app_webview"));
        delete(new File(getContext().getCacheDir(), "WebView"));
        return true;
    }

    private static void delete(File dir) {
        if (!dir.exists()) return;
        try (Stream<Path> paths = Files.walk(dir.toPath())) { // links are not followed
            paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        } catch (IOException | UncheckedIOException e) {
            Log.w(TAG, e.getClass().getName());
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return query(uri, projection, selection, selectionArgs, sortOrder, null);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder,
                        CancellationSignal stop) {
        try {
            String address = address(uri);
            if (address == null) return null;
            MatrixCursor cursor = new MatrixCursor(COLUMNS);
            if (!address.isEmpty())
                for (String row : Rows.limit(fetch(address, stop))) cursor.addRow(new Object[] {row});
            if (stop != null) stop.throwIfCanceled();
            return cursor;
        } catch (OperationCanceledException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            if (stop != null) stop.throwIfCanceled();
            Log.w(TAG, e.getClass().getName()); // never the text, the rows or the address
            return null;
        }
    }

    /** The engine's address for the request; {@code ""} for an empty answer without network, {@code null} if malformed. */
    public static String address(Uri uri) {
        String engine = uri.getQueryParameter("engine");
        String q = uri.getQueryParameter("q");
        Ask ask = Ask.of(uri.getPath(), engine, q);
        if (ask == null) return null;
        return ask == Ask.NETWORK ? Engines.url(engine, q.trim()) : "";
    }

    // Brave refuses with 429 a connection that resumes an earlier TLS session, as the plugin's do after a pause; sessions
    // that expire at once also keep the engines from linking one search to the next.
    private static final SSLContext TLS;
    static {
        try {
            TLS = retryTls();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    /**
     * A new TLS context whose sessions expire at once, as the shared one's: the IPv4 retry comes within the refused try's
     * session lifetime, so it has a context of its own, with no session to resume.
     */
    static SSLContext retryTls() throws GeneralSecurityException {
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, null, null);
        tls.getClientSessionContext().setSessionTimeout(1);
        return tls;
    }

    /** The engine's rows; IOException for any answer other than 200 with the expected JSON within the limits. */
    static List<String> fetch(String url, CancellationSignal stop) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        if (connection instanceof HttpsURLConnection https) https.setSSLSocketFactory(TLS.getSocketFactory());
        try {
            if (stop != null) {
                stop.setOnCancelListener(connection::disconnect);
                stop.throwIfCanceled();
            }
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", Engines.USER_AGENT);
            // Brave rejects HTTP/1.1 requests with Connection: Keep-Alive.
            connection.setRequestProperty("Connection", "");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                // Testers' phones, which reach Brave's CloudFront over IPv6, are refused every request while their browser is
                // answered: the request is asked once more over the host's IPv4 address, if it has one.
                Inet4Address ipv4 = Ipv4Get.address(status, InetAddress.getAllByName(connection.getURL().getHost()));
                if (ipv4 == null) throw new IOException("not 200");
                return fetch(ipv4, connection.getURL(), stop);
            }
            return rows(connection.getInputStream());
        } catch (IOException | RuntimeException e) {
            connection.disconnect(); // only a failed connection is closed: a good one goes back to the keep-alive pool
            throw e;
        } finally {
            if (stop != null) stop.setOnCancelListener(null);
        }
    }

    /** As {@link #fetch(String, CancellationSignal)}, by hand over {@code ipv4} alone: the same request and limits. */
    static List<String> fetch(Inet4Address ipv4, URL url, CancellationSignal stop) throws IOException {
        String host = url.getHost();
        int port = url.getPort() == -1 ? url.getDefaultPort() : url.getPort();
        boolean https = url.getProtocol().equals("https");
        // a socket of our own skips the check HttpURLConnection makes; only the tests' loopback server is plain HTTP
        if (!https && !NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(host)) throw new IOException("cleartext");
        // and the user's proxy: a direct dial would show their own address, or not connect at all
        try {
            if (!ProxySelector.getDefault().select(url.toURI()).equals(Collections.singletonList(Proxy.NO_PROXY)))
                throw new IOException("proxy");
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
        SSLContext context;
        try {
            context = retryTls();
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        Socket raw = new Socket();
        Socket socket = raw;
        // the read timeout bounds each read alone: a dripping answer is ended by closing the socket at the deadline
        ScheduledExecutorService deadline = Executors.newSingleThreadScheduledExecutor();
        try {
            deadline.schedule(() -> close(raw), RETRY_MS, TimeUnit.MILLISECONDS);
            if (stop != null) {
                stop.setOnCancelListener(() -> close(raw));
                stop.throwIfCanceled();
            }
            raw.connect(new InetSocketAddress(ipv4, port), TIMEOUT_MS);
            raw.setSoTimeout(TIMEOUT_MS);
            if (https) {
                SSLSocket tls = (SSLSocket) context.getSocketFactory().createSocket(raw, host, port, true); // host: SNI
                socket = tls;
                tls.startHandshake();
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.getSession()))
                    throw new SSLPeerUnverifiedException("not " + host + "'s certificate");
            }
            socket.getOutputStream().write(Ipv4Get.request(url, Engines.USER_AGENT));
            InputStream in = new BufferedInputStream(new CountingReader(socket.getInputStream(), MAX_BODY)); // headers too
            int status = Ipv4Get.status(in);
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("not 200");
            return rows(Ipv4Get.body(in));
        } finally {
            deadline.shutdownNow();
            close(socket);
            if (stop != null) stop.setOnCancelListener(null);
        }
    }

    /** The rows of a 200 answer's {@code body}, which is closed; IOException if it is not the expected JSON within the limits. */
    private static List<String> rows(InputStream body) throws IOException {
        List<String> rows;
        try (InputStream in = body) {
            rows = Reply.rows(Body.read(in, MAX_BODY));
        }
        if (rows == null) throw new IOException("not the expected JSON");
        return rows;
    }

    private static void close(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            Log.w(TAG, e.getClass().getName());
        }
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }
}
