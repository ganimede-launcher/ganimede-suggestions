package org.ganimede.suggestions.core;

import static org.junit.Assert.*;
import static org.ganimede.suggestions.core.LensPolicy.Navigation.*;
import java.util.*;
import org.junit.Test;

public class LensPolicyTest {
    @Test public void onlyTheLensHostsOverHttps() {
        for (String host : List.of("google.com", "www.google.com", "lens.google.com", "consent.google.com",
                "www.gstatic.com", "fonts.gstatic.com")) {
            assertTrue(host, LensPolicy.allowed("https://" + host + "/path?q=a"));
        }
        // CDNs only as recorded in three real searches (12/12/2026, CONTRACT.md): thumbnails come inline, no other CDN host
        for (String host : List.of("lh3.googleusercontent.com", "a.b.googleusercontent.com", "storage.googleusercontent.com",
                "encrypted-tbn0.gstatic.com", "ssl.gstatic.com"))
            assertFalse(host, LensPolicy.allowed("https://" + host + "/path?q=a"));
        assertTrue(LensPolicy.allowed("HTTPS://WWW.GOOGLE.COM:443/search"));
    }
    @Test public void onlyLensPagesCanBeMainDocuments() {
        for (String host : List.of("google.com", "www.google.com", "lens.google.com", "consent.google.com"))
            assertEquals(host, WEBVIEW, LensPolicy.navigation("https://" + host + "/search", true));
        for (String url : List.of("https://fonts.gstatic.com/x.html", "https://www.gstatic.com/x.html")) {
            assertTrue(url, LensPolicy.allowed(url));
            assertEquals(url, BLOCK, LensPolicy.navigation(url, true));
            assertEquals(url, WEBVIEW, LensPolicy.navigation(url, false));
        }
    }
    /** Recorded real searches (CONTRACT.md): each path a search needs loads, each family seen or expected is blocked. */
    @Test public void onlyThePathsASearchNeedsLoad() {
        for (String url : List.of(
                "https://www.google.com/search?vsrid=test&udm=26",       // the results
                "https://www.google.com/goto?url=CAES&gsessionid=x",      // a result's link, an opaque redirect to its site
                "https://www.google.com/sorry/index?continue=x",          // Google's captcha
                "https://www.google.com/recaptcha/api.js",
                "https://consent.google.com/save",                        // "Reject all"
                "https://fonts.gstatic.com/s/i/productlogos/googleg/v6/24px.svg", // cookieless static files
                "https://www.gstatic.com/og/_/js/k=og.asy.en_US/m=x"))
            assertEquals(url, WEBVIEW, LensPolicy.navigation(url, false));
        assertEquals(WEBVIEW, LensPolicy.navigation("https://www.google.com/goto?url=CAES", true));
        for (String url : List.of(
                "https://www.google.com/gen_204?atyp=i",                  // telemetry
                "https://www.google.com/client_204",
                "https://www.google.com/log",
                "https://www.google.com/csi",
                "https://www.google.com/httpservice/retry/jserror",       // error reports
                "https://www.google.com/url?sa=t",                        // the click ping of a result
                "https://www.google.com/async/folsrch",                   // the AI overview
                "https://www.google.com/xjs/_/js/k=xjs.qs.it/m=x",        // lazy scripts and styles
                "https://www.google.com/xjs/_/ss/k=xjs.qs/m=x",
                "https://www.google.com/images/branding/product/1x/gsa_android_144dp.png",
                "https://www.google.com/searchx",                         // a path is exact unless it ends with '/'
                "https://www.google.com/sorry/../gen_204",
                "https://play.google.com/log?format=json",
                "https://ogads-pa.clients6.google.com/$rpc/google.internal.onegoogle.asyncdata.v1.AsyncDataService/GetAsyncData",
                "https://lens.google.com/qfmetadata?vsrid=x",
                "https://lens.usercontent.google.com/image?vsrid=x",      // Lens's copy of the photo the user has
                "https://encrypted-tbn0.gstatic.com/images?q=tbn:x",      // CDN hosts no recorded search used
                "https://lh3.googleusercontent.com/x"))
            assertEquals(url, BLOCK, LensPolicy.navigation(url, false));
        assertEquals(BLOCK, LensPolicy.navigation("https://www.google.com/maps", true));
    }
    /** Chrome's reduced User-Agent: no model, no build, no Android version, only Chrome's major version. */
    @Test public void userAgentIsChromesReducedOne() {
        String actual = "Mozilla/5.0 (Linux; Android 15; Acme One Build/AP3A.241005.015; wv) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.81 Mobile Safari/537.36";
        assertEquals("Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 "
                + "Chrome/131.0.0.0 Mobile Safari/537.36", LensPolicy.userAgent(actual));
        assertEquals("WebView without a parenthesized platform", LensPolicy.userAgent("WebView without a parenthesized platform"));
    }
    @Test public void aModelWithItsOwnParenthesesLeavesNoPieceBehind() {
        String reduced = LensPolicy.userAgent("Mozilla/5.0 (Linux; Android 10; moto g(7) power Build/QPOS30.52-29-2; wv) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/124.0.6367.219 Mobile Safari/537.36");
        assertTrue(reduced, reduced.startsWith("Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) "));
        assertFalse(reduced, reduced.contains("power") || reduced.contains("QPOS"));
    }
    @Test public void lookalikesAndUnneededGoogleHostsAreBlocked() {
        for (String host : List.of("google.com.evil.it", "evilgoogle.com", "gstatic.com.evil.it", "evilgstatic.com",
                "googleusercontent.com.evil.it", "evilgoogleusercontent.com", "accounts.google.com", "google.it",
                "gstatic.com", "googleusercontent.com")) assertFalse(host, LensPolicy.allowed("https://" + host));
        assertEquals(BLOCK, LensPolicy.navigation("https://accounts.google.com", true));
    }
    @Test public void malformedAndUnsafeAddressesNeverReachEitherDestination() {
        for (String url : Arrays.asList(null, "", "/search", "//www.google.com", "http://www.google.com",
                "https://www.google.com:444/", "https://www.google.com:0/", "https://www.google.com:/",
                "https://user@www.google.com", "https://www.google.com@evil.it", "https://evil.it@www.google.com",
                "https://www.google.com./", "https://www.google.com\\@evil.it", "https://%77ww.google.com/",
                "file:///etc/hosts", "content://photo/1", "javascript:alert(1)", "data:text/html,test", "intent://evil")) {
            assertFalse(String.valueOf(url), LensPolicy.allowed(url));
            assertEquals(String.valueOf(url), BLOCK, LensPolicy.navigation(url, true));
        }
    }
    @Test public void onlyExternalMainFrameWebLinksGoToTheBrowser() {
        for (String url : List.of("https://example.org/result", "http://example.org/result", "https://google.com.evil.it/", "https://evilgoogle.com/")) {
            assertEquals(url, BROWSER, LensPolicy.navigation(url, true));
            assertEquals(url, BLOCK, LensPolicy.navigation(url, false));
        }
        assertEquals(BLOCK, LensPolicy.navigation("https://example.org:8443", true));
    }
    @Test public void readsEveryCookieCaseInsensitivelyWithoutSplittingExpiresOrValues() {
        String enid = "__Secure-ENID=a=b; Domain=.google.com; Path=/; Secure; HttpOnly; SameSite=Lax";
        String other = "NID=two; Expires=Wed, 09 Jun 2027 10:18:14 GMT; Path=/; Secure";
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put(null, List.of("HTTP/1.1 303 See Other"));
        headers.put("sEt-CoOkIe", Arrays.asList(enid, null, "", other));
        headers.put("Set-Cookie", List.of("A=3; Path=/"));
        headers.put("Set-Cookie2", List.of("ignored=1"));
        headers.put("Location", List.of("https://www.google.com/search?vsrid=test"));
        assertEquals(List.of(enid, other, "A=3; Path=/"), LensPolicy.cookies(headers));
    }
    @Test public void absentCookiesAreEmptyAndHeaderInjectionIsDiscarded() {
        assertEquals(List.of(), LensPolicy.cookies(null));
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("set-cookie", null);
        assertEquals(List.of(), LensPolicy.cookies(headers));
        headers.put("set-cookie", List.of("A=1\r\nInjected: yes", "B=2\nInjected: yes", "C=3"));
        assertEquals(List.of("C=3"), LensPolicy.cookies(headers));
    }
}
