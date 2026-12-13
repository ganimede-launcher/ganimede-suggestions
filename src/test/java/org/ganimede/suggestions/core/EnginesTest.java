package org.ganimede.suggestions.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Engines.url: the eight suggestion services of CONTRACT.md §2, addresses written out (issue 273, facts of 11/12). */
public class EnginesTest {
    private static final String CITTA_PIU = "citt%C3%A0+pi%C3%B9"; // "città più", URLEncoder UTF-8

    @Test
    public void eachEngineHasItsHttpsAddressWithTheTextEncoded() {
        assertEquals("https://duckduckgo.com/ac/?type=list&q=" + CITTA_PIU, Engines.url("DuckDuckGo", "città più"));
        assertEquals("https://search.brave.com/api/suggest?q=" + CITTA_PIU, Engines.url("Brave Search", "città più"));
        assertEquals("https://www.startpage.com/osuggestions?q=" + CITTA_PIU, Engines.url("Startpage", "città più"));
        assertEquals("https://kagisuggest.com/api/autosuggest?q=" + CITTA_PIU, Engines.url("Kagi", "città più"));
        assertEquals("https://ac.ecosia.org/autocomplete?type=list&q=" + CITTA_PIU, Engines.url("Ecosia", "città più"));
        assertEquals("https://api.qwant.com/v3/suggest/?client=opensearch&q=" + CITTA_PIU, Engines.url("Qwant", "città più"));
        assertEquals("https://api.bing.com/osjson.aspx?query=" + CITTA_PIU, Engines.url("Bing", "città più"));
        assertEquals("https://suggestqueries.google.com/complete/search?client=firefox&q=" + CITTA_PIU,
                Engines.url("Google", "città più"));
    }

    @Test
    public void reservedCharactersOfTheTextStayInsideTheParameter() {
        assertEquals("a&b=c must not add a parameter", "https://duckduckgo.com/ac/?type=list&q=a%26b%3Dc",
                Engines.url("DuckDuckGo", "a&b=c"));
    }

    @Test
    public void perplexityUnknownAndEmptyNamesHaveNoAddress() {
        assertNull("Perplexity has no suggestion service", Engines.url("Perplexity", "meteo"));
        assertNull("an unknown name", Engines.url("Yahoo", "meteo"));
        assertNull("names are exact: duckduckgo is not DuckDuckGo", Engines.url("duckduckgo", "meteo"));
        assertNull("an empty name", Engines.url("", "meteo"));
    }
}
