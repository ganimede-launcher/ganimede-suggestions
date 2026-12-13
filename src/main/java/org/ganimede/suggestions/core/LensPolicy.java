package org.ganimede.suggestions.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lens's network boundary and the upload's individual Set-Cookie fields. */
public final class LensPolicy {
    /** The CDN hosts recorded searches used (CONTRACT.md): cookieless, static files on any path, never a page. */
    private static final List<String> CDNS = List.of("www.gstatic.com", "fonts.gstatic.com");
    /**
     * Lens's own hosts, the only ones that can be a page, and the paths a search needs, from recorded real searches
     * (CONTRACT.md): a prefix if it ends with '/', else exact. Every other path (telemetry, logs, AI overview, lazy
     * scripts) is blocked.
     */
    private static final Map<String, List<String>> PATHS = Map.of(
            "google.com", List.of("/search"),
            // results; a result's link (an opaque redirect to its site); Google's captcha when it suspects automation
            "www.google.com", List.of("/search", "/goto", "/sorry/", "/recaptcha/"),
            "lens.google.com", List.of("/search"),
            "consent.google.com", List.of("/"));
    private LensPolicy() {}
    public enum Navigation { WEBVIEW, BROWSER, BLOCK }

    private static URI web(String url) {
        if (url == null) return null;
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme(), host = uri.getHost();
            if (scheme == null || host == null || uri.getRawUserInfo() != null || host.endsWith(".")) return null;
            boolean https = "https".equalsIgnoreCase(scheme);
            if (!https && !"http".equalsIgnoreCase(scheme)) return null;
            String authority = uri.getRawAuthority();
            // Reject empty, alternate and non-default ports, encoded hosts and parser ambiguities.
            if (!authority.equalsIgnoreCase(host) && !authority.equalsIgnoreCase(host + (https ? ":443" : ":80"))) return null;
            return uri;
        } catch (URISyntaxException e) { return null; }
    }

    private static boolean host(String host) { return PATHS.containsKey(host) || CDNS.contains(host); }

    /** Every host Lens may reach, for the WebView's network (its proxy bypass list). */
    public static List<String> hosts() {
        List<String> hosts = new ArrayList<>(PATHS.keySet());
        hosts.addAll(CDNS);
        return hosts;
    }

    public static boolean allowed(String url) {
        URI uri = web(url);
        return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && host(uri.getHost().toLowerCase(Locale.ROOT));
    }

    private static boolean needed(String host, String path) {
        List<String> paths = PATHS.get(host);
        if (paths == null) return true; // a CDN
        for (String p : paths) if (path.equals(p) || p.endsWith("/") && path.startsWith(p)) return true;
        return false;
    }

    /** The page's request ({@code mainFrame}) or a file's. */
    public static Navigation navigation(String url, boolean mainFrame) { return navigation(url, mainFrame, mainFrame); }

    /**
     * Only Lens's pages are documents, of the page or of a frame ({@code document}): a CDN page would show anyone's HTML
     * under the "Google Lens" title.
     */
    public static Navigation navigation(String url, boolean mainFrame, boolean document) {
        URI uri = web(url);
        String host = uri == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        if (allowed(url) && (!document || PATHS.containsKey(host)) && needed(host, uri.normalize().getRawPath())) return Navigation.WEBVIEW;
        if (!mainFrame || uri == null) return Navigation.BLOCK;
        // Unneeded Google services and downgraded Google URLs stay blocked inside the plugin.
        if (host(host) || host.endsWith(".google.com")) return Navigation.BLOCK;
        return Navigation.BROWSER;
    }

    /** Whether a request with this Accept header loads a document (a frame's navigation asks for HTML first), not a file. */
    public static boolean document(String accept) { return accept != null && accept.startsWith("text/html"); }

    /** The WebView's User-Agent as Chrome's reduced one: no model, build or Android version, Chrome's major version only. */
    public static String userAgent(String userAgent) {
        return userAgent.replaceFirst("^Mozilla/5\\.0 \\(.*?\\) AppleWebKit", "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit")
                .replaceFirst(" Chrome/(\\d+)[.\\d]*", " Chrome/$1.0.0.0");
    }

    /** Preserve each field verbatim: commas in Expires and '=' in values are not cookie separators. */
    public static List<String> cookies(Map<String, List<String>> headers) {
        List<String> result = new ArrayList<>();
        if (headers != null) headers.forEach((name, values) -> {
            if (!"Set-Cookie".equalsIgnoreCase(name) || values == null) return;
            for (String value : values) {
                if (value != null && !value.isEmpty() && value.indexOf('\r') < 0 && value.indexOf('\n') < 0) result.add(value);
            }
        });
        return List.copyOf(result);
    }
}
