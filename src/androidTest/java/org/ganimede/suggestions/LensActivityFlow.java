package org.ganimede.suggestions;

import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.webkit.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import org.hamcrest.Matcher;
import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LensActivityFlow {
    private static final String FIRST = "https://www.google.com/search?vsrid=fixture";
    private static final String SECOND = "https://www.google.com/search?vsrid=second";
    /** The pages' way back to the test, without a JS bridge: a request to this address carries {@code v}. */
    private static final String REPORT = "https://www.google.com/search?vsrid=report";
    private static final String FRAMES = "https://www.google.com/search?vsrid=frames";
    private static final String FRAME1 = "https://www.google.com/search?vsrid=frame1";
    private static final String FRAME2 = "https://www.google.com/search?vsrid=frame2";
    private static final String CDN_FRAMES = "https://www.google.com/search?vsrid=cdnframe";
    private static final String CDN_FRAME = "https://www.gstatic.com/lens-frame.html";
    private static final Map<String, String> PAGES = Map.of(
            FRAMES, "<iframe id='f' src='" + FRAME1 + "' style='border:0;width:100vw;height:100vh'></iframe>",
            FRAME1, "<a href='" + FRAME2 + "' style='display:block;width:100vw;height:100vh'>consent</a>"
                    + "<script>fetch('" + REPORT + "&v=frame1')</script>",
            FRAME2, "<script>fetch('" + REPORT + "&v=frame2')</script>",
            CDN_FRAMES, "<iframe src='" + CDN_FRAME + "'></iframe>");
    private ActivityScenario<LensHost> scenario;
    private final AtomicReference<EventIdlingResource> loaded = new AtomicReference<>(new EventIdlingResource("Lens document"));
    private final AtomicReference<String> initialCookies = new AtomicReference<>();
    private final AtomicInteger blocked = new AtomicInteger();
    private final EventIdlingResource rejected = new EventIdlingResource("real WebView blocked loopback");
    private final AtomicReference<WebViewClient> realClient = new AtomicReference<>();
    private final AtomicReference<EventIdlingResource> reported = new AtomicReference<>(new EventIdlingResource("page report"));
    private final AtomicReference<String> report = new AtomicReference<>();
    private final AtomicReference<String> cdnFrame = new AtomicReference<>();

    /** Lens opens only on a WebView that runs document-start scripts (CONTRACT.md); without them, the next test. */
    private static boolean documentStart() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
    }

    private static WebResourceResponse html(String body) {
        String html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head><body>" + body + "</body></html>";
        return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
    }

    /** Runs {@code script} in the Lens page and waits for its report (a request to REPORT). */
    private String reportOf(String script) {
        reported.set(new EventIdlingResource("page report"));
        scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web)).evaluateJavascript(
                "(function(){function r(v){fetch('" + REPORT + "&v='+encodeURIComponent(v))}" + script + "})()", null));
        reported.get().await();
        return report.get();
    }

    private void launch() { launch(FIRST); }

    private void launch(String page) {
        // API 33's WebView and later run them all: there a missing feature is a failure, never a skipped test
        if (Build.VERSION.SDK_INT >= 33) assertTrue("WebView on API " + Build.VERSION.SDK_INT + " without document-start scripts", documentStart());
        else assumeTrue("this WebView cannot run document-start scripts: Lens stays closed (oldWebViewKeepsLensClosed)", documentStart());
        LensHost.opened.clear();
        LensHost.decorate = real -> new WebViewClient() {
            { realClient.set(real); }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith(REPORT + "&")) {
                    report.set(request.getUrl().getQueryParameter("v"));
                    reported.get().signal();
                    return html("");
                }
                if (PAGES.containsKey(url)) return html(PAGES.get(url));
                if (url.equals(CDN_FRAME)) { // the real policy decides; never the network
                    WebResourceResponse response = real.shouldInterceptRequest(view, request);
                    cdnFrame.set(response == null ? "loaded" : String.valueOf(response.getStatusCode()));
                    return response != null ? response : html("CDN page");
                }
                // The fixture supplies only these Google documents; every other request uses the real policy.
                if (url.equals(FIRST) || url.equals(SECOND)) {
                    initialCookies.compareAndSet(null, CookieManager.getInstance().getCookie(FIRST));
                    String target = url.equals(FIRST) ? SECOND : "https://example.org/result";
                    String html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head>"
                            + "<body style='margin:0'><a style='display:flex;align-items:center;justify-content:center;"
                            + "height:100vh;width:100vw' href='" + target + "'>result</a></body></html>";
                    return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
                }
                WebResourceResponse response = real.shouldInterceptRequest(view, request);
                if (url.contains("127.0.0.1")) {
                    if (response != null && response.getStatusCode() == 403) blocked.incrementAndGet();
                    rejected.signal();
                }
                return response;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return real.shouldOverrideUrlLoading(view, request);
            }
            @Override public void onPageFinished(WebView view, String url) {
                EventIdlingResource visible = loaded.get();
                view.postVisualStateCallback(0, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long requestId) { visible.signal(); }
                });
            }
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                real.doUpdateVisitedHistory(view, url, reload);
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                return real.onRenderProcessGone(view, detail);
            }
        };
        scenario = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), LensHost.class)
                .setData(Uri.parse(page)).putStringArrayListExtra("cookies", new ArrayList<>(List.of(
                        "__Secure-ENID=fixture; Domain=.google.com; Path=/; Secure; HttpOnly",
                        "OTHER=second; Domain=.google.com; Path=/; Secure"))));
        loaded.get().await();
        onView(withId(R.id.lens_web)).check(matches(isDisplayed()));
    }

    @After public void close() {
        if (scenario != null) scenario.close();
        LensActivity.refusingProxy = "127.0.0.1:9";
        LensHost.decorate = null;
        LensHost.browserOpened = null;
        LensHost.failWebView = false;
        LensHost.unavailable = false;
        LensHost.opened.clear();
    }

    @Test public void cookiesPrecedeTheFirstDocumentAndSettingsAreRestricted() {
        launch();
        assertNotNull(initialCookies.get());
        assertTrue(initialCookies.get(), initialCookies.get().contains("__Secure-ENID=fixture"));
        assertTrue(initialCookies.get(), initialCookies.get().contains("OTHER=second"));
        onView(withId(R.id.lens_web)).check((v, e) -> {
            if (e != null) throw e;
            WebView web = (WebView) v;
            WebSettings settings = web.getSettings();
            assertTrue(settings.getJavaScriptEnabled());
            assertFalse(settings.getAllowFileAccess());
            assertFalse(settings.getAllowContentAccess());
            assertFalse(settings.getAllowFileAccessFromFileURLs());
            assertFalse(settings.getAllowUniversalAccessFromFileURLs());
            assertFalse(settings.supportMultipleWindows());
            assertFalse(settings.getJavaScriptCanOpenWindowsAutomatically());
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, settings.getMixedContentMode());
            assertFalse(CookieManager.getInstance().acceptThirdPartyCookies(web));
            assertFalse(settings.getUserAgentString(), settings.getUserAgentString().contains(Build.MODEL));
            assertFalse(settings.getUserAgentString(), settings.getUserAgentString().contains(Build.ID));
            // Chrome's reduced User-Agent: its major version only
            assertTrue(settings.getUserAgentString(), settings.getUserAgentString().matches(".* Chrome/\\d+\\.0\\.0\\.0 .*"));
        });
    }

    /** Nothing a search does not need: no Safe Browsing lookups, no attribution reports. */
    @Test public void webViewServicesThatTalkToGoogleAreOff() {
        launch();
        onView(withId(R.id.lens_web)).check((v, e) -> {
            if (e != null) throw e;
            WebSettings settings = ((WebView) v).getSettings();
            assertFalse("Safe Browsing sends Google the pages' addresses", settings.getSafeBrowsingEnabled());
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR))
                assertEquals(WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED, WebSettingsCompat.getAttributionRegistrationBehavior(settings));
        });
    }

    /** The model, Android version and Chrome's full version stay out of the client hints too, whatever Google asks for (Accept-CH). */
    @Test public void clientHintsCarryNeitherModelNorAndroidVersion() {
        launch();
        String hints = reportOf("navigator.userAgentData"
                + "?navigator.userAgentData.getHighEntropyValues(['model','platformVersion','uaFullVersion','fullVersionList'])"
                + ".then(function(v){r(v.model+'|'+v.platformVersion+'|'+v.uaFullVersion+'|'+JSON.stringify(v.fullVersionList))})"
                + ":r('||')");
        String[] values = hints.split("\\|", -1);
        assertEquals("model|platformVersion: " + hints, "|", values[0] + "|" + values[1]);
        String chrome = WebView.getCurrentWebViewPackage().versionName;
        assertFalse("uaFullVersion|fullVersionList carry Chrome " + chrome + ": " + hints, hints.contains(chrome));
    }

    @Test public void channelsThatBypassTheFilterAreAbsentFromThePage() {
        launch();
        EventIdlingResource evaluated = new EventIdlingResource("restricted browser capabilities evaluated");
        AtomicReference<String> result = new AtomicReference<>();
        scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web)).evaluateJavascript(
                "[typeof WebSocket,typeof WebSocketStream,typeof WebTransport,typeof RTCPeerConnection,typeof navigator.sendBeacon,"
                        + "typeof fetchLater,typeof Worker,typeof SharedWorker].join(',')",
                value -> { result.set(value); evaluated.signal(); }));
        evaluated.await();
        assertEquals("\"undefined,undefined,undefined,undefined,undefined,undefined,undefined,undefined\"", result.get());
    }

    /** A blank frame still has WebSocket (its document gets no document-start script): the network refuses every host but Lens's. */
    @Test public void aSocketFromABlankFrameNeverReachesAnotherHost() throws Exception {
        launch();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AtomicBoolean connected = new AtomicBoolean();
        EventIdlingResource ended = new EventIdlingResource("the socket reached the server, or failed");
        reported.set(ended);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Future<?> listening = worker.submit(() -> {
                try (Socket socket = server.accept()) { connected.set(true); ended.signal(); }
                catch (java.io.IOException closed) { /* Closing the listener ends the wait, without sleeps or polling. */ }
            });
            scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web)).evaluateJavascript(
                    "var f=document.createElement('iframe');document.body.appendChild(f);"
                    + "var s=new f.contentWindow.WebSocket('wss://127.0.0.1:" + server.getLocalPort() + "/');"
                    + "s.onerror=function(){fetch('" + REPORT + "&v=failed')};", null));
            ended.await();
            server.close();
            listening.get(5, TimeUnit.SECONDS);
            assertFalse("no TCP connection to a host outside Lens's list", connected.get());
        } finally { worker.shutdownNow(); }
    }

    /**
     * A blank frame's socket to one of Lens's hosts goes to the refusing proxy too (its path is outside the allow-list):
     * here the proxy is a local listener, which sees the tunnel asked for, so no handshake reached Google.
     */
    @Test public void aSocketFromABlankFrameToALensHostGoesToTheRefusingProxy() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AtomicReference<String> tunnel = new AtomicReference<>();
        EventIdlingResource ended = new EventIdlingResource("the socket reached the proxy, or failed");
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            LensActivity.refusingProxy = "127.0.0.1:" + proxy.getLocalPort();
            launch();
            reported.set(ended);
            Future<?> listening = worker.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    tunnel.set(new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
                            StandardCharsets.ISO_8859_1)).readLine());
                    ended.signal();
                } catch (java.io.IOException closed) { /* Closing the listener ends the wait, without sleeps or polling. */ }
            });
            scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web)).evaluateJavascript(
                    "var f=document.createElement('iframe');document.body.appendChild(f);"
                    + "var s=new f.contentWindow.WebSocket('wss://www.google.com/lens-socket-probe');"
                    + "s.onerror=function(){fetch('" + REPORT + "&v=failed')};", null));
            ended.await();
            proxy.close();
            listening.get(5, TimeUnit.SECONDS);
            assertEquals("the socket's request to the refusing proxy", "CONNECT www.google.com:443 HTTP/1.1", tunnel.get());
        } finally { worker.shutdownNow(); }
    }

    /** The page's own requests, through the real WebChromeClient: camera, microphone and location are refused. */
    @Test public void browserPermissionsAreDenied() {
        launch();
        assertEquals("getUserMedia, then getCurrentPosition", "NotAllowedError,1", reportOf(
                "navigator.mediaDevices.getUserMedia({video:true,audio:true}).then(function(){return 'granted'},function(e){return e.name})"
                + ".then(function(m){navigator.geolocation.getCurrentPosition(function(){r(m+',located')},function(e){r(m+','+e.code)})});"));
    }

    /** CDNs serve files to Lens's pages, never a page of their own, not even in a frame. */
    @Test public void aCdnPageNeverLoadsInAFrame() {
        launch(CDN_FRAMES);
        assertEquals("the frame's document on www.gstatic.com", "403", cdnFrame.get());
    }

    /** Android may kill the process with Lens open: its next start deletes WebView's cookies and storage before any WebView. */
    @Test public void processStartDeletesWhatAKilledLensLeft() throws Exception {
        android.content.Context plugin = InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File cookies = new java.io.File(plugin.getDir("webview", android.content.Context.MODE_PRIVATE), "Default/Cookies");
        assertTrue(cookies.getParentFile().mkdirs() || cookies.getParentFile().isDirectory());
        java.nio.file.Files.write(cookies.toPath(), new byte[] {1});
        new SuggestProvider().attachInfo(plugin, plugin.getPackageManager().resolveContentProvider("org.ganimede.suggestions", 0));
        assertFalse("app_webview left after the provider started", new java.io.File(plugin.getDataDir(), "app_webview").exists());
    }

    private void next() {
        loaded.set(new EventIdlingResource("next Lens document"));
        onView(withId(R.id.lens_web)).perform(click());
        loaded.get().await();
    }

    /** A tap in a frame (consent, captcha) is web history too: back steps the frame back and Lens stays open. */
    @Test public void predictiveBackInterceptsAFramesHistory() {
        assumeTrue(Build.VERSION.SDK_INT >= 33);
        launch(FRAMES);
        scenario.onActivity(a -> assertFalse(a.interceptsBack()));
        reported.set(new EventIdlingResource("the frame's second page"));
        onView(withId(R.id.lens_web)).perform(click()); // a user's tap: WebView skips history added without one
        reported.get().await();
        assertEquals("frame2", report.get());
        AtomicReference<LensHost> lens = new AtomicReference<>();
        scenario.onActivity(lens::set);
        ViewConditionIdlingResource.await("back intercepted for the frame's history", lens.get().findViewById(R.id.lens_web),
                v -> lens.get().interceptsBack());
        reported.set(new EventIdlingResource("the frame back on its first page"));
        pressBack();
        reported.get().await();
        assertEquals("frame1", report.get());
        assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, scenario.getState());
    }

    @Test public void predictiveBackOnlyInterceptsWebHistory() {
        assumeTrue(Build.VERSION.SDK_INT >= 33);
        launch();
        scenario.onActivity(a -> assertFalse(a.interceptsBack()));
        next();
        scenario.onActivity(a -> assertTrue(a.interceptsBack()));
        loaded.set(new EventIdlingResource("back to first Lens document"));
        pressBack();
        loaded.get().await();
        scenario.onActivity(a -> assertFalse(a.interceptsBack()));
    }

    @Test public void rotationKeepsTheSameLensSession() {
        launch();
        next();
        AtomicReference<LensHost> instance = new AtomicReference<>();
        scenario.onActivity(instance::set);
        onView(withId(R.id.lens_web)).perform(new ViewAction() {
            @Override public Matcher<View> getConstraints() { return isDisplayed(); }
            @Override public String getDescription() { return "rotate Lens to landscape"; }
            @Override public void perform(UiController ui, View view) {
                instance.get().setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                // the activity's own configuration (the WebView's context is PhotoStyle's fixed one); a recreated activity
                // detaches this WebView: then the next assertion names the new instance
                ViewConditionIdlingResource.await(ui, "Lens landscape configuration", view, v -> !v.isAttachedToWindow()
                        || instance.get().getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
            }
        });
        scenario.onActivity(a -> {
            assertSame(instance.get(), a);
            assertEquals(SECOND, ((WebView) a.findViewById(R.id.lens_web)).getUrl());
        });
    }

    @Test public void rendererCrashClosesTheSessionAndDeletesCookies() {
        launch();
        AtomicBoolean handled = new AtomicBoolean();
        EventIdlingResource destroyed = new EventIdlingResource("Lens destroyed after its renderer died");
        ActivityLifecycleCallback onDestroy = (activity, stage) -> { if (stage == Stage.DESTROYED) destroyed.signal(); };
        ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(onDestroy);
        try {
            scenario.onActivity(a -> handled.set(realClient.get().onRenderProcessGone(a.findViewById(R.id.lens_web), null)));
            assertTrue("the dead renderer is handled", handled.get());
            destroyed.await();
        } finally {
            ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(onDestroy);
        }
        EventIdlingResource cookiesGone = new EventIdlingResource("renderer cookie queue drained");
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> CookieManager.getInstance()
                .setCookie(FIRST, "probe=deleted; Max-Age=0; Path=/", value -> cookiesGone.signal()));
        cookiesGone.await();
        assertNull(CookieManager.getInstance().getCookie(FIRST));
    }

    @Test public void oldWebViewKeepsLensClosed() {
        assumeFalse("this WebView runs document-start scripts: the other tests open Lens", documentStart());
        scenario = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), LensHost.class)
                .setData(Uri.parse(FIRST)));
        assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.getState());
        assertTrue("the user-visible unavailable state", LensHost.unavailable);
    }

    @Test public void missingWebViewFinishesWithTheUnavailableState() {
        LensHost.failWebView = true;
        LensHost.unavailable = false;
        try {
            scenario = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), LensHost.class)
                    .setData(Uri.parse(FIRST)));
        } catch (RuntimeException crash) {
            fail("missing WebView crashed LensActivity: " + crash);
        }
        assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.getState());
        assertTrue("the user-visible unavailable state", LensHost.unavailable);
    }

    @Test public void backUsesWebHistoryAndAnExternalResultUsesTheBrowser() {
        launch();
        next();
        onView(withId(R.id.lens_web)).check((v, e) -> assertEquals(SECOND, ((WebView) v).getUrl()));
        loaded.set(new EventIdlingResource("back to Lens results"));
        pressBack();
        loaded.get().await();
        onView(withId(R.id.lens_web)).check((v, e) -> assertEquals(FIRST, ((WebView) v).getUrl()));
        next();
        EventIdlingResource browser = new EventIdlingResource("external result opened in browser");
        LensHost.browserOpened = browser::signal;
        onView(withId(R.id.lens_web)).perform(click());
        browser.await();
        assertEquals(1, LensHost.opened.size());
        assertEquals(Intent.ACTION_VIEW, LensHost.opened.get(0).getAction());
        assertEquals("https://example.org/result", LensHost.opened.get(0).getDataString());
    }

    @Test public void forbiddenRequestIsEmptyAndNeverReachesTheLocalServer() throws Exception {
        launch();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AtomicBoolean connected = new AtomicBoolean();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Future<?> listening = worker.submit(() -> {
                try (Socket socket = server.accept()) { connected.set(true); }
                catch (java.io.IOException closed) { /* Closing the listener ends the wait, without sleeps or polling. */ }
            });
            scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web))
                    .loadUrl("http://127.0.0.1:" + server.getLocalPort() + "/forbidden"));
            rejected.await();
            assertEquals("the production filter returned an empty 403", 1, blocked.get());
            server.close();
            listening.get(5, TimeUnit.SECONDS);
            assertFalse("no TCP connection to the forbidden host", connected.get());
        } finally { worker.shutdownNow(); }
    }

    @Test public void aNewSearchClosesThePreviousSessionWithoutDeletingTheNewCookies() {
        launch();
        try (ActivityScenario<LensHost> previous = scenario) {
            initialCookies.set(null);
            loaded.set(new EventIdlingResource("replacement Lens session"));
            launch();
            assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, previous.getState());
            assertNotNull(initialCookies.get());
            assertTrue(initialCookies.get().contains("__Secure-ENID=fixture"));
        }
        assertTrue(CookieManager.getInstance().getCookie(FIRST).contains("__Secure-ENID=fixture"));
        onView(withId(R.id.lens_web)).check(matches(isDisplayed()));
    }

    @Test public void closingDeletesCookiesAndStorage() {
        launch();
        EventIdlingResource stored = new EventIdlingResource("DOM storage written");
        AtomicReference<String> seeded = new AtomicReference<>();
        scenario.onActivity(a -> ((WebView) a.findViewById(R.id.lens_web)).evaluateJavascript(
                "localStorage.setItem('lens-test','private'); localStorage.getItem('lens-test')", value -> {
                    seeded.set(value); stored.signal();
                }));
        stored.await();
        assertEquals("\"private\"", seeded.get());
        scenario.close();
        scenario = null;
        EventIdlingResource cookiesGone = new EventIdlingResource("cookie queue drained");
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> CookieManager.getInstance()
                .setCookie(FIRST, "probe=deleted; Max-Age=0; Path=/", value -> cookiesGone.signal()));
        cookiesGone.await();
        assertNull(CookieManager.getInstance().getCookie(FIRST));
        // getOrigins only reports WebSQL, not localStorage: read the real origin with an unattached system WebView.
        // This is a storage probe, never a fake view added to the application's UI.
        EventIdlingResource storageRead = new EventIdlingResource("localStorage after session close");
        AtomicReference<String> remaining = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            WebView probe = new WebView(InstrumentationRegistry.getInstrumentation().getTargetContext());
            probe.getSettings().setJavaScriptEnabled(true);
            probe.getSettings().setDomStorageEnabled(true);
            probe.getSettings().setBlockNetworkLoads(true);
            probe.getSettings().setAllowFileAccess(false);
            probe.getSettings().setAllowContentAccess(false);
            probe.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    view.evaluateJavascript("localStorage.getItem('lens-test')", value -> {
                        remaining.set(value);
                        view.destroy();
                        storageRead.signal();
                    });
                }
            });
            probe.loadDataWithBaseURL("https://www.google.com/", "<html></html>", "text/html", "UTF-8", null);
        });
        storageRead.await();
        assertEquals("the previous origin's localStorage is deleted", "null", remaining.get());
    }
}
