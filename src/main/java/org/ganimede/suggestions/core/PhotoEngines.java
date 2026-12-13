package org.ganimede.suggestions.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Base64;
import org.json.JSONException;
import org.json.JSONObject;

/** The three photo engines of CONTRACT.md §3: where the photo goes and which answer is a results page. */
public final class PhotoEngines {
    private PhotoEngines() {}

    /** The POST of a photo: the engine's https address and the multipart/form-data body ({@link Multipart#type}). */
    public record Upload(String url, byte[] body) {}

    /** A validated results address and the upload response cookies (Lens only). */
    public record Result(String url, java.util.List<String> cookies) {}

    /** Whether {@code engine} is one of {@code Google Lens}, {@code Bing}, {@code TinEye}. */
    public static boolean known(String engine) {
        return "Google Lens".equals(engine) || "Bing".equals(engine) || "TinEye".equals(engine);
    }

    /** The upload of {@code jpeg} to {@code engine}, the body's parts separated by {@code boundary}; {@code null} for any other name. */
    public static Upload upload(String engine, String boundary, byte[] jpeg) {
        if (!known(engine)) return null;
        return switch (engine) {
            case "Google Lens" -> new Upload("https://lens.google.com/v3/upload", Multipart.file(boundary, "encoded_image", jpeg));
            case "Bing" -> new Upload("https://www.bing.com/images/search?view=detailv2&iss=sbiupload&FORM=SBIHMP&sbisrc=ImgDropper&idpbck=1",
                    Multipart.text(boundary, "imageBin", Base64.getEncoder().encodeToString(jpeg)));
            default -> new Upload("https://tineye.com/api/v1/result_json/", Multipart.file(boundary, "image", jpeg));
        };
    }

    /**
     * The results page in the engine's answer ({@code status}, its {@code Location} header or {@code null}, its body or
     * {@code null}): only https, on the engine's own host, in the expected form; {@code null} for anything else.
     */
    public static String result(String engine, int status, String location, String body) {
        if (!known(engine)) return null;
        try {
            if ("TinEye".equals(engine)) {
                if (status != 200 || body == null) return null;
                Object hash = new JSONObject(body).opt("query_hash");
                return hash instanceof String && ((String) hash).matches("[0-9a-fA-F]{40}")
                        ? "https://tineye.com/search/" + hash : null;
            }
            boolean google = "Google Lens".equals(engine);
            if (status != (google ? 303 : 302) || location == null) return null;
            URI page = new URI(location);
            if (!google) page = new URI("https://www.bing.com").resolve(page);
            if (!"https".equals(page.getScheme()) || !(google ? "www.google.com" : "www.bing.com").equals(page.getHost())
                    || page.getRawUserInfo() != null || (page.getPort() != -1 && page.getPort() != 443)
                    || page.getRawFragment() != null || !(google ? "/search" : "/images/search").equals(page.getRawPath())) return null;
            String query = page.getRawQuery();
            if (query == null || !query.matches(google ? ".*(?:^|&)vsrid=[^&]+(?:&.*)?"
                    : ".*(?:^|&)insightsToken=[^&]+(?:&.*)?")) return null;
            if (!google && !query.matches(".*(?:^|&)view=detailV2(?:&.*)?")) return null;
            return page.toASCIIString();
        } catch (URISyntaxException | JSONException | RuntimeException | StackOverflowError e) {
            return null;
        }
    }
}
