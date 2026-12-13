package org.ganimede.suggestions;

import android.net.Uri;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.ganimede.suggestions.core.LensPolicy;
import org.ganimede.suggestions.core.LensPolicy.Navigation;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.function.Consumer;

/** Only Lens's Google pages load; a result on another site opens in the user's browser. */
final class LensClient extends WebViewClient implements AutoCloseable {
    private final Consumer<Uri> browser;
    private final Runnable gone;
    private volatile boolean closed;

    /** {@code gone} when the renderer died: the activity closes and deletes. */
    LensClient(Consumer<Uri> browser, Runnable gone) {
        this.browser = browser;
        this.gone = gone;
    }

    @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return switch (LensPolicy.navigation(request.getUrl().toString(), request.isForMainFrame(), true)) {
            case WEBVIEW -> false;
            case BROWSER -> { browser.accept(request.getUrl()); yield true; }
            case BLOCK -> true;
        };
    }

    static WebResourceResponse blocked() {
        return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", Map.of(), new ByteArrayInputStream(new byte[0]));
    }

    /** Every other host and path (trackers, ads, telemetry) and a CDN frame get an empty answer; the rest loads normally. */
    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        boolean document = request.isForMainFrame() || LensPolicy.document(request.getRequestHeaders().get("Accept"));
        return closed || LensPolicy.navigation(request.getUrl().toString(), request.isForMainFrame(), document) != Navigation.WEBVIEW
                ? blocked() : null;
    }

    /** Handled, so the process lives on and onDestroy deletes the session's cookies and storage. */
    @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        gone.run();
        return true;
    }

    @Override public void close() { closed = true; }
}
