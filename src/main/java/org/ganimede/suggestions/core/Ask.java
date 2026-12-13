package org.ganimede.suggestions.core;

/** What the provider does with a request (CONTRACT.md §2). */
public enum Ask {
    /** Valid: ask the engine. */
    NETWORK,
    /** Unknown engine or text outside the limits: empty cursor, no network request. */
    EMPTY;

    private static final String PATH = "/v1/suggest";

    /** For the request's decoded path, engine and text; {@code null} (the provider answers {@code null}) for a malformed request. */
    public static Ask of(String path, String engine, String q) {
        if (!PATH.equals(path) || engine == null || q == null) return null;
        int units = q.trim().length();
        return units >= 2 && units <= 100 && Engines.known(engine) ? NETWORK : EMPTY;
    }
}
