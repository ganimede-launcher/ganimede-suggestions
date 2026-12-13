package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Ask.of: the provider's decision on a decoded request, before any network (CONTRACT.md §2). */
public class AskTest {
    private static final String PATH = "/v1/suggest";

    private static String units(int n) {
        return "x".repeat(n);
    }

    @Test
    public void validRequestGoesToTheNetwork() {
        assertEquals(Ask.NETWORK, Ask.of(PATH, "Brave Search", "città più"));
        assertEquals(Ask.NETWORK, Ask.of(PATH, "DuckDuckGo", "a&b=c"));
        for (String engine : new String[] {"DuckDuckGo", "Brave Search", "Startpage", "Kagi", "Ecosia", "Qwant", "Bing", "Google"})
            assertEquals(engine + " is one of the eight", Ask.NETWORK, Ask.of(PATH, engine, "meteo"));
    }

    @Test
    public void twoAndHundredUnitsGoToTheNetwork() {
        assertEquals("2 units", Ask.NETWORK, Ask.of(PATH, "DuckDuckGo", units(2)));
        assertEquals("100 units", Ask.NETWORK, Ask.of(PATH, "DuckDuckGo", units(100)));
        assertEquals("one emoji is 2 UTF-16 units", Ask.NETWORK, Ask.of(PATH, "DuckDuckGo", "😀"));
    }

    @Test
    public void textOutsideTheLimitsGetsAnEmptyAnswer() {
        assertEquals("0 units", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", ""));
        assertEquals("1 unit", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", "a"));
        assertEquals("101 units", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", units(101)));
        assertEquals("51 emoji are 102 UTF-16 units", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", "😀".repeat(51)));
    }

    @Test
    public void textIsCountedAfterTrim() {
        assertEquals("  a  is 1 unit after trim", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", "  a  "));
        assertEquals("spaces only", Ask.EMPTY, Ask.of(PATH, "DuckDuckGo", "     "));
        assertEquals("100 units with spaces around", Ask.NETWORK, Ask.of(PATH, "DuckDuckGo", " " + units(100) + " "));
    }

    @Test
    public void unknownEngineGetsAnEmptyAnswer() {
        assertEquals("Perplexity: the caller sends DuckDuckGo instead", Ask.EMPTY, Ask.of(PATH, "Perplexity", "meteo"));
        assertEquals("an unknown name", Ask.EMPTY, Ask.of(PATH, "Yahoo", "meteo"));
        assertEquals("names are exact", Ask.EMPTY, Ask.of(PATH, "duckduckgo", "meteo"));
    }

    @Test
    public void missingParameterOrOtherPathGetsNull() {
        assertNull("no engine", Ask.of(PATH, null, "meteo"));
        assertNull("no text", Ask.of(PATH, "DuckDuckGo", null));
        assertNull("no engine beats the text limits", Ask.of(PATH, null, "a"));
        assertNull("another version", Ask.of("/v2/suggest", "DuckDuckGo", "meteo"));
        assertNull("trailing slash is another path", Ask.of("/v1/suggest/", "DuckDuckGo", "meteo"));
        assertNull("no path", Ask.of("", "DuckDuckGo", "meteo"));
        assertNull("null path", Ask.of(null, "DuckDuckGo", "meteo"));
    }
}
