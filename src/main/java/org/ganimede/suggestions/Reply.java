package org.ganimede.suggestions;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;

/** The rows of an engine's JSON answer (org.json, so tested on the device). */
public final class Reply {
    private Reply() {}

    /** The suggestion rows of {@code body}, in order; {@code null} if it is not the expected JSON of texts. */
    public static List<String> rows(String body) {
        try { // all eight answer OpenSearch's ["text", ["row", ...], ...]
            JSONArray rows = new JSONArray(body).getJSONArray(1);
            List<String> out = new ArrayList<>(rows.length());
            for (int i = 0; i < rows.length(); i++) {
                if (!(rows.get(i) instanceof String row)) return null;
                out.add(row);
            }
            return out;
        } catch (JSONException | StackOverflowError e) { // org.json recurses once per '[': 64 KiB of them overflow
            return null;
        }
    }
}
