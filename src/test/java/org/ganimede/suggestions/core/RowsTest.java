package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Rows.limit: at most 20 rows of at most 100 UTF-16 units; cleaning is the caller's (CONTRACT.md §2). */
public class RowsTest {
    private static List<String> numbered(int from, int to) {
        List<String> rows = new ArrayList<>();
        for (int i = from; i <= to; i++) rows.add("meteo " + i);
        return rows;
    }

    @Test
    public void twentyFiveRowsBecomeTheFirstTwenty() {
        assertEquals(numbered(1, 20), Rows.limit(numbered(1, 25)));
    }

    @Test
    public void aRowOf150UnitsIsCutTo100() {
        String row = "q m " + "x".repeat(146);
        assertEquals(Collections.singletonList("q m " + "x".repeat(96)), Rows.limit(Collections.singletonList(row)));
    }

    @Test
    public void duplicatesAndTheTypedTextStay() {
        List<String> rows = Arrays.asList("meteo", "meteo roma", "meteo roma", "Meteo", "", " meteo ");
        assertEquals("not cleaned, deduplicated or compared with q", rows, Rows.limit(rows));
    }

    @Test
    public void noRowsGiveNoRows() {
        assertEquals(Collections.emptyList(), Rows.limit(Collections.emptyList()));
    }
}
