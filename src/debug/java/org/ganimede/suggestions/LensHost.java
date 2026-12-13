package org.ganimede.suggestions;

import android.content.Intent;
import android.util.AndroidRuntimeException;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Offline documents around the real Lens client; debug only, like PhotoHost. */
public final class LensHost extends LensActivity {
    public static Function<WebViewClient, WebViewClient> decorate;
    public static Runnable browserOpened;
    public static boolean failWebView, unavailable;
    public static final List<Intent> opened = new ArrayList<>();
    static { // Lens's WebView and PhotoActivity's check of it; a test setting failWebView loads this class first
        webViews = context -> {
            if (failWebView) throw new AndroidRuntimeException("No WebView installed");
            return new WebView(context);
        };
    }
    @Override protected WebViewClient client() { return decorate.apply(super.client()); }
    @Override protected void unavailable() { unavailable = true; super.unavailable(); }
    @Override public void startActivity(Intent intent) {
        opened.add(intent);
        if (browserOpened != null) browserOpened.run();
    }
}
