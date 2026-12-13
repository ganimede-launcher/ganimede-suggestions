package org.ganimede.suggestions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;

import org.ganimede.suggestions.core.Body;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Reply.rows on the engines' real answers to «meteo» (assets/replies, see its README.txt). On the device because org.json is
 * Android's.
 */
@RunWith(AndroidJUnit4.class)
public class ReplyTest {
    private static String saved(String engine) throws IOException {
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("replies/" + engine + ".json")) {
            return Body.read(in, Integer.MAX_VALUE);
        }
    }

    @Test
    public void duckDuckGo() throws IOException {
        assertEquals(Arrays.asList("meteo france", "meteo paris", "meteociel", "meteo", "meteo agricole", "meteo lyon",
                "meteo radar", "meteoblue"), Reply.rows(saved("duckduckgo")));
    }

    @Test
    public void braveSearch() throws IOException {
        assertEquals(Arrays.asList("meteo", "meteo roma", "meteo milano", "meteo torino", "meteo napoli", "meteo genova",
                "meteo bologna", "meteo aeronautica"), Reply.rows(saved("brave-search")));
    }

    @Test
    public void startpage() throws IOException {
        assertEquals(Arrays.asList("meteo", "meteora album", "meteorite", "meteora", "meteorology",
                "meteor garden 2018 tv series", "meteor garden 2001 tv series", "meteor crater", "meteor hammer", "meteoroid"),
                Reply.rows(saved("startpage")));
    }

    @Test
    public void kagi() throws IOException {
        assertEquals(Arrays.asList("meteor client", "meteo france", "meteoblue", "meteor", "meteologix", "meteoriet",
                "meteopool", "meteociel gfs", "meteociel", "meteor addons"), Reply.rows(saved("kagi")));
    }

    @Test
    public void ecosia() throws IOException {
        assertEquals(Arrays.asList("meteo", "meteo firenze", "meteo 3b", "meteolive", "meteo radar", "meteo roma",
                "meteo giornale", "meteo lazio"), Reply.rows(saved("ecosia")));
    }

    @Test
    public void qwant() throws IOException {
        assertEquals(Arrays.asList("meteo", "meteor client", "meteor shower", "meteorology", "meteorologist", "meteor",
                "meteoblue"), Reply.rows(saved("qwant")));
    }

    @Test
    public void bing() throws IOException {
        assertEquals(Arrays.asList("meteo", "meteo milano", "meteo 3b", "meteo e radar", "meteolive", "meteo roma",
                "meteo suisse", "meteo venezia", "meteo bari", "meteo aeronautica militare", "meteo verona", "meteo milano 3b"),
                Reply.rows(saved("bing")));
    }

    @Test
    public void googleGivesOnlyItsRows() throws IOException {
        assertEquals("the elements after the rows are not rows",
                Arrays.asList("meteo", "meteo vicino a me", "meteo firenze", "meteo roma", "meteo milano", "meteorologia",
                        "meteo napoli", "meteo torino", "meteo 3b", "meteo palermo"),
                Reply.rows(saved("google")));
    }

    @Test
    public void accentedLettersArriveWhole() throws IOException {
        assertEquals("DuckDuckGo's answer to «città», UTF-8", Arrays.asList("città", "città della pieve", "città di castello",
                "città del sole", "città alta bergamo", "città sant'angelo", "città di fiume", "città studi"),
                Reply.rows(saved("duckduckgo-accented")));
    }

    @Test
    public void duplicatesStay() {
        assertEquals("rows are not deduplicated (CONTRACT.md §2)", Arrays.asList("meteo roma", "meteo roma"),
                Reply.rows("[\"meteo\",[\"meteo roma\",\"meteo roma\"]]"));
    }

    @Test
    public void noRowsIsAnEmptyListNotNull() {
        assertEquals("the engine answered no rows: empty cursor, cacheable", Collections.emptyList(), Reply.rows("[\"q\",[]]"));
    }

    @Test
    public void brokenJsonIsNull() {
        assertNull("cut short", Reply.rows("[\"q\",[\"a\""));
        assertNull("an object instead of the array", Reply.rows("{\"q\":[\"a\"]}"));
        assertNull("an HTML page", Reply.rows("<html><body>Too many requests</body></html>"));
        assertNull("empty body", Reply.rows(""));
    }

    @Test
    public void onlyTextRowsAreRows() {
        assertNull("a number and an object", Reply.rows("[\"q\",[1,{\"a\":1}]]"));
        assertNull("one number among the texts spoils the answer", Reply.rows("[\"q\",[\"a\",1]]"));
        assertNull("JSON null is not the text null", Reply.rows("[\"q\",[null]]"));
        assertNull("an array is not a row", Reply.rows("[\"q\",[[\"a\"]]]"));
    }

    @Test
    public void deepNestingIsNullNotAnError() {
        // 64 KiB of '[': within the body limit, deep enough to overflow a recursive parser's stack
        assertNull("65536 '[' are not the expected JSON", Reply.rows("[".repeat(64 * 1024)));
    }
}
