package org.ganimede.suggestions.core;

import java.util.ArrayList;
import java.util.List;

/** The limits of the answer's rows (CONTRACT.md §2). */
public final class Rows {
    private static final int MAX_ROWS = 20;
    private static final int MAX_UNITS = 100;

    private Rows() {}

    /** The engine's rows in its order, at most 20, each at most 100 UTF-16 units; nothing else changes. */
    public static List<String> limit(List<String> rows) {
        List<String> out = new ArrayList<>();
        for (String row : rows.subList(0, Math.min(rows.size(), MAX_ROWS)))
            out.add(row.length() <= MAX_UNITS ? row : row.substring(0, MAX_UNITS)); // a cut pair is the caller's to clean
        return out;
    }
}
