package org.ganimede.suggestions.core;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/** The suggestion services of the eight engines of CONTRACT.md §2. */
public final class Engines {
    /** Fixed: neither the phone's model nor its build reaches the engine. */
    public static final String USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 14)";
    private Engines() {}

    /** Whether {@code engine} is one of the eight. */
    public static boolean known(String engine) {
        return base(engine) != null;
    }

    /** The https address that asks {@code engine} for suggestions of {@code q} (encoded); {@code null} for any other name. */
    public static String url(String engine, String q) {
        String base = base(engine);
        if (base == null) return null;
        try {
            return base + URLEncoder.encode(q, "UTF-8"); // the Charset overload is API 33
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError("UTF-8 is always there", e);
        }
    }

    private static String base(String engine) {
        if (engine == null) return null;
        return switch (engine) {
            case "DuckDuckGo" -> "https://duckduckgo.com/ac/?type=list&q=";
            case "Brave Search" -> "https://search.brave.com/api/suggest?q=";
            case "Startpage" -> "https://www.startpage.com/osuggestions?q=";
            case "Kagi" -> "https://kagisuggest.com/api/autosuggest?q=";
            case "Ecosia" -> "https://ac.ecosia.org/autocomplete?type=list&q=";
            case "Qwant" -> "https://api.qwant.com/v3/suggest/?client=opensearch&q=";
            case "Bing" -> "https://api.bing.com/osjson.aspx?query=";
            case "Google" -> "https://suggestqueries.google.com/complete/search?client=firefox&q=";
            default -> null;
        };
    }
}
