package org.ganimede.suggestions;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static org.junit.Assert.*;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import androidx.test.services.storage.TestStorage;
import androidx.test.espresso.IdlingPolicies;
import java.util.concurrent.TimeUnit;
import org.ganimede.suggestions.core.Body;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import android.net.Uri;
import android.view.View;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Manual @Live: real public landscape, downloaded into the plugin cache (no URI grant survives clearPackageData).
 * Fronalpstock by Hannes Röst, CC BY-SA 3.0: https://commons.wikimedia.org/wiki/File:Fronalpstock_big.jpg
 * https://creativecommons.org/licenses/by-sa/3.0/ — CleanPhoto resizes and strips metadata before upload.
 * Optional -e lensPhoto URI, already readable by the plugin. Runs with the whole Lens block on (LensPolicy, LensActivity):
 * Google's consent is refused as a user would, then the results must show, and a tapped result must open in the browser.
 * A captcha requires manual inspection. */
@Live
@RunWith(AndroidJUnit4.class)
public class LiveLensCheck {
    @Test public void uploadedPhotographAppearsInLensResults() throws Exception {
        IdlingPolicies.setIdlingResourceTimeout(90, TimeUnit.SECONDS);
        IdlingPolicies.setMasterPolicyTimeout(120, TimeUnit.SECONDS);
        String photo = InstrumentationRegistry.getArguments().getString("lensPhoto");
        File downloaded = null;
        if (photo == null) {
            downloaded = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), "live-lens.jpg");
            // Wikimedia answers scripts 429 for the original; its standard 1280 px thumbnail is served
            HttpURLConnection connection = (HttpURLConnection) new URL(
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/3/3f/Fronalpstock_big.jpg/1280px-Fronalpstock_big.jpg").openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", "GanimedeSuggestions-manual-test/0.0.1");
            try (InputStream input = connection.getInputStream()) {
                Files.write(downloaded.toPath(), Body.bytes(input, 32 * 1024 * 1024));
            } finally { connection.disconnect(); }
            photo = Photos.uri(downloaded.getName()).toString();
        }
        try (ActivityScenario<PhotoActivity> scenario = ActivityScenario.launch(new Intent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), PhotoActivity.class)
                .putExtra("engine", "Google Lens").setData(Uri.parse(photo)))) {
            AtomicReference<View> root = new AtomicReference<>();
            scenario.onActivity(a -> root.set(a.getWindow().getDecorView()));
            ViewConditionIdlingResource.await("photograph loaded", root.get(), v -> v.findViewById(R.id.photo_crop) != null);
            onView(withId(R.id.photo_search)).perform(click());
            EventIdlingResource results = new EventIdlingResource("Lens results shown, consent refused");
            AtomicReference<WebView> web = new AtomicReference<>();
            AtomicReference<Activity> lens = new AtomicReference<>();
            // Lifecycle callback observes the real activity, including a fast upload which already completed.
            androidx.test.runner.lifecycle.ActivityLifecycleCallback callback = (activity, stage) -> {
                if (stage == Stage.RESUMED && activity instanceof LensActivity) inspect(activity, web, lens, results);
            };
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(callback);
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
                    if (a instanceof LensActivity) inspect(a, web, lens, results);
            });
            try {
                results.await();
                onView(withId(R.id.lens_web)).check(matches(isDisplayed()));
                Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                assertNotNull(screenshot);
                try (OutputStream output = new TestStorage().openOutputFile("live-lens-results.png")) {
                    assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
                } finally { screenshot.recycle(); }
                // A result opens its site in the browser: Google's link (/goto) loads, its redirect leaves for the browser,
                // whose start the monitor stops here.
                EventIdlingResource browser = new EventIdlingResource("a tapped result opened in the browser");
                AtomicReference<Intent> opened = new AtomicReference<>();
                Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
                    @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                        if (!Intent.ACTION_VIEW.equals(intent.getAction())) return null;
                        opened.set(intent);
                        browser.signal();
                        return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
                    }
                };
                InstrumentationRegistry.getInstrumentation().addMonitor(monitor);
                try {
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> web.get().evaluateJavascript(
                            "[].filter.call(document.querySelectorAll('a[href]'),function(a){var r=a.getBoundingClientRect();"
                            + "return /^\\/goto\\?/.test(a.getAttribute('href'))&&r.width>=80&&r.height>=80})[0].click()", null));
                    browser.await();
                } finally { InstrumentationRegistry.getInstrumentation().removeMonitor(monitor); }
                Uri site = opened.get().getData();
                assertEquals("https", site.getScheme());
                assertFalse(site.getHost(), site.getHost().endsWith("google.com"));
                assertTrue("in its own task", (opened.get().getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
            } finally {
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                    ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(callback);
                    if (lens.get() != null) lens.get().finish();
                });
            }
        } finally {
            if (downloaded != null) Files.deleteIfExists(downloaded.toPath());
        }
    }

    private static void inspect(Activity activity, AtomicReference<WebView> found, AtomicReference<Activity> lens, EventIdlingResource ready) {
        WebView web = activity.findViewById(R.id.lens_web);
        found.set(web);
        lens.set(activity);
        // Observe the DOM without a JS bridge. Consent is asked every time (no cookie is kept): "Reject all", if Google shows it,
        // must close. Results: the matching images, at least two loaded thumbnails on the results page (Lens's own query
        // image stays blank: lens.usercontent.google.com is not loaded, CONTRACT.md).
        String script = "(function(){function check(){"
                + "var reject=[].filter.call(document.querySelectorAll('button,[role=button]'),function(b){"
                + "return /Reject all|Rifiuta tutto/.test(b.innerText)&&b.getBoundingClientRect().width>0})[0];"
                + "if(reject){reject.click();return false;}"
                + "var shown=[].filter.call(document.images,function(i){var r=i.getBoundingClientRect();"
                + "return i.complete&&i.naturalWidth>0&&r.width>=80&&r.height>=80});"
                + "if(location.pathname==='/search' && location.search.includes('vsrid=') && shown.length>=2)"
                + "{if(document.title!=='LENS_PHOTO_READY')document.title='LENS_PHOTO_READY';return true;}return false;}"
                + "if(!check())new MutationObserver(check).observe(document,{subtree:true,childList:true,attributes:true});"
                + "document.addEventListener('load',check,true);})()";
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onReceivedTitle(WebView view, String title) {
                if ("LENS_PHOTO_READY".equals(title)) ready.signal();
            }
            @Override public void onProgressChanged(WebView view, int progress) {
                if (progress == 100) web.evaluateJavascript(script, null);
            }
        });
        web.evaluateJavascript(script, null);
    }
}
