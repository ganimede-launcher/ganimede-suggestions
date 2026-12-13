package org.ganimede.suggestions;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.util.AndroidRuntimeException;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ServiceWorkerController;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.ganimede.suggestions.core.LensPolicy;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.lang.ref.WeakReference;

/** The upload's cookies live only in this private, short-lived results screen. */
public class LensActivity extends Activity {
    /**
     * Before any page script: no channel that bypasses shouldInterceptRequest (WebSocket, WebRTC, WebTransport, workers)
     * nor beacons. A blank frame's document gets no script: the proxy below keeps its sockets to Lens's hosts.
     */
    private static final String STRIP = "for(const n of ['WebSocket','WebSocketStream','WebTransport','RTCPeerConnection',"
            + "'webkitRTCPeerConnection','RTCDataChannel','RTCSessionDescription','RTCIceCandidate','Worker','SharedWorker',"
            + "'fetchLater'])delete self[n];delete Navigator.prototype.sendBeacon;";
    /** Makes Lens's WebView, here and in PhotoActivity's check; the debug LensHost can make it fail as without WebView. */
    static Function<Context, WebView> webViews = WebView::new;
    /** Where every request outside Lens's hosts goes: a closed port, which refuses; LensActivityFlow listens there instead. */
    static String refusingProxy = "127.0.0.1:9";
    private static WeakReference<LensActivity> current = new WeakReference<>(null);
    private WebView web;
    private LensClient requests;
    private OnBackInvokedCallback back;
    private boolean closed;

    boolean interceptsBack() { return back != null; }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String page = getIntent().getDataString();
        if (LensPolicy.navigation(page, true) != LensPolicy.Navigation.WEBVIEW) { finish(); return; }
        // CookieManager/WebStorage are per app: keep a single Lens session, including calls from different tasks.
        LensActivity previousSession = current.get();
        if (previousSession != null) { previousSession.closeSession(); previousSession.finish(); }
        current = new WeakReference<>(this);
        PhotoStyle.window(this);
        PhotoStyle style = new PhotoStyle(this, getIntent().getBundleExtra("style"));
        web = webView(style.context); // PhotoActivity checked it before the upload; this is the second defence
        if (web == null) {
            unavailable();
            finish();
            return;
        }
        LinearLayout root = new LinearLayout(style.context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(style.sheet);
        LinearLayout top = new LinearLayout(style.context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(style.dp(8), style.dp(8), style.dp(16), style.dp(8));
        TextView previous = style.text("←", 24, style.text, false);
        previous.setId(R.id.lens_back);
        previous.setGravity(Gravity.CENTER);
        previous.setContentDescription(style.context.getString(android.R.string.cancel));
        previous.setBackground(style.button(0, 24));
        previous.setOnClickListener(v -> onBackPressed());
        top.addView(previous, new LinearLayout.LayoutParams(style.dp(48), style.dp(48)));
        TextView title = style.text("Google Lens", 28, style.text, true);
        title.setPadding(style.dp(8), 0, 0, 0);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));
        web.setId(R.id.lens_web);
        web.setBackgroundColor(style.sheet);
        web.clearCache(true);
        WebStorage.getInstance().deleteAllData();
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setGeolocationEnabled(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setUserAgentString(LensPolicy.userAgent(WebSettings.getDefaultUserAgent(this)));
        settings.setSafeBrowsingEnabled(false); // it would send Google the addresses of the pages; the manifest turns it off too
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR))
            WebSettingsCompat.setAttributionRegistrationBehavior(settings, WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED);
        WebViewCompat.addDocumentStartJavaScript(web, STRIP, Set.of("*"));
        // Workers do not pass through WebViewClient and could outlive this activity.
        ServiceWorkerController.getInstance().getServiceWorkerWebSettings().setBlockNetworkLoads(true);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, false, false);
            }
            @Override public void onPermissionRequest(PermissionRequest request) { request.deny(); }
        });
        web.setWebViewClient(client());
        // A tap in a frame (consent, captcha) adds history with no WebViewClient call; every page change redraws the WebView.
        web.getViewTreeObserver().addOnPreDrawListener(() -> { history(); return true; });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        style.insets(this, root);
        setContentView(root);
        root.requestApplyInsets();
        List<String> supplied = getIntent().getStringArrayListExtra("cookies");
        List<String> session = supplied == null ? List.of() : List.copyOf(supplied);
        // The network itself reaches only Lens's hosts: every other one goes to a proxy that refuses (also loopback).
        ProxyConfig.Builder proxy = new ProxyConfig.Builder().addProxyRule(refusingProxy).removeImplicitRules();
        // Only https on 443 passes: ws/wss to the same hosts would skip shouldInterceptRequest and its path allow-list.
        for (String host : LensPolicy.hosts()) proxy.addBypassRule("https://" + host + ":443");
        ProxyController.getInstance().setProxyOverride(proxy.build(), new Handler(Looper.getMainLooper())::post,
                () -> cookies.removeAllCookies(removed -> { if (!closed) install(session, 0, page); }));
    }

    /**
     * Lens's WebView, or null where Lens cannot keep its promises (CONTRACT.md): no WebView, or one without
     * document-start scripts or proxy override.
     */
    static WebView webView(Context context) {
        WebView web;
        try { web = webViews.apply(context); }
        catch (AndroidRuntimeException noWebView) { return null; } // MissingWebViewPackageException: a phone without WebView
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return web;
        web.destroy();
        return null;
    }

    /** Whether Lens can show results here: PhotoActivity asks before the photo goes to Google. */
    static boolean available(Context context) {
        WebView web = webView(context);
        if (web == null) return false;
        web.destroy();
        return true;
    }

    static void sayUnavailable(Context context) { Toast.makeText(context, R.string.lens_unavailable, Toast.LENGTH_LONG).show(); }

    private void install(List<String> cookies, int index, String page) {
        if (closed) return;
        if (index == cookies.size()) { web.loadUrl(page); return; }
        // Host-only cookies belong to the upload host, never to the Location host.
        CookieManager.getInstance().setCookie("https://lens.google.com/v3/upload", cookies.get(index),
                accepted -> install(cookies, index + 1, page));
    }

    protected WebViewClient client() {
        requests = new LensClient(uri -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (ActivityNotFoundException unavailable) { /* Keep the results visible. */ }
        }, this::finish);
        return requests;
    }

    /** Predictive back shows only when back closes Lens: the callback is registered while the WebView has a history. */
    private void history() {
        if (Build.VERSION.SDK_INT < 33 || closed || web.canGoBack() == (back != null)) return;
        if (back == null) {
            back = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        } else {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            back = null;
        }
    }

    protected void unavailable() { sayUnavailable(this); }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else finish();
    }

    @Override protected void onDestroy() {
        closeSession();
        if (current.get() == this) current.clear();
        super.onDestroy();
    }

    private void closeSession() {
        if (closed) return;
        closed = true;
        if (Build.VERSION.SDK_INT >= 33 && back != null) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        if (requests != null) requests.close();
        if (web != null) {
            web.stopLoading();
            web.clearCache(true);
            web.clearHistory();
            ((ViewGroup) web.getParent()).removeView(web);
            web.removeAllViews();
            web.destroy();
            ProxyController.getInstance().clearProxyOverride(Runnable::run, () -> {});
            WebStorage.getInstance().deleteAllData();
            CookieManager.getInstance().removeAllCookies(removed -> CookieManager.getInstance().flush());
        }
    }
}
