package org.ganimede.suggestions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** The vectors of CONTRACT.md §5, read by the provider's own SuggestProvider.address; no IPC, no network. */
@RunWith(AndroidJUnit4.class)
public class ContractVectorsTest {
    @Test
    public void braveSearchCittaPiuIsValid() {
        Uri u = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=Brave+Search&q=citt%C3%A0+pi%C3%B9");
        assertEquals("org.ganimede.suggestions", u.getAuthority());
        assertEquals("/v1/suggest", u.getPath());
        assertEquals("Brave Search", u.getQueryParameter("engine"));
        assertEquals("città più", u.getQueryParameter("q"));
        assertEquals("https://search.brave.com/api/suggest?q=citt%C3%A0+pi%C3%B9", SuggestProvider.address(u));
    }

    @Test
    public void encodedAmpersandAndEqualsStayInTheText() {
        Uri u = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a%26b%3Dc");
        assertEquals("DuckDuckGo", u.getQueryParameter("engine"));
        assertEquals("a&b=c", u.getQueryParameter("q"));
        assertEquals("https://duckduckgo.com/ac/?type=list&q=a%26b%3Dc", SuggestProvider.address(u));
    }

    @Test
    public void oneCharacterIsAnEmptyAnswer() {
        Uri u = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a");
        assertEquals("a", u.getQueryParameter("q"));
        assertEquals("empty cursor, no network request", "", SuggestProvider.address(u));
    }

    @Test
    public void spacesAroundTheTextDoNotReachTheEngine() {
        Uri u = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=+%20meteo+roma%20+");
        assertEquals("  meteo roma  ", u.getQueryParameter("q"));
        assertEquals("trimmed, the space inside stays", "https://duckduckgo.com/ac/?type=list&q=meteo+roma",
                SuggestProvider.address(u));
    }

    @Test
    public void missingTextIsNull() {
        assertNull("no q: the provider answers null",
                SuggestProvider.address(Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo")));
    }
}
