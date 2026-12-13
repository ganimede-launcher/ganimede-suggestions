package org.ganimede.suggestions;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.action.CoordinatesProvider;
import androidx.test.espresso.action.GeneralLocation;
import androidx.test.espresso.action.GeneralSwipeAction;
import androidx.test.espresso.action.Press;
import androidx.test.espresso.action.Swipe;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.services.storage.TestStorage;
import androidx.webkit.WebViewFeature;

import org.ganimede.suggestions.core.Crop;
import org.ganimede.suggestions.core.PhotoEngines.Result;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * PhotoScreen (issue 273, P2; mock page «4 Plugin foto») in PhotoHost: PhotoActivity with the test's Starter (records the
 * Intents, may have no picker or no browser) and Sender (holds, fails or answers a page): no network, no other app.
 * Waits: Espresso's main-thread sync; the photo, read off the main thread, with ViewConditionIdlingResource. Screenshots of
 * choice, crop, sending and error, dark and light, go to TestStorage (the CI keeps them beside the mock).
 */
@RunWith(AndroidJUnit4.class)
public class PhotoScreenFlow {
    private static final String PICK_IMAGES = "android.provider.action.PICK_IMAGES"; // MediaStore.ACTION_PICK_IMAGES, API 33's constant
    private static final String BING_PAGE = "https://www.bing.com/images/search?view=detailV2&insightsToken=bcid_TmV3";
    private static final int PHOTO_W = 600, PHOTO_H = 800; // the test photo, 3:4 like the mock's

    /** Ganimede's UiPalette NIGHT and DAY with its accent «Foglia» (mock: design/genera-suggestions-ui.py, theme()). */
    private static Bundle style(boolean dark) {
        Bundle s = new Bundle();
        s.putInt("scrim", dark ? 0x99000000 : 0x99FFFFFF);
        s.putInt("sheet", dark ? 0xF5161322 : 0xF5F6F2FB);
        s.putInt("card", dark ? 0xCC1E1A2E : 0xCCFFFFFF);
        s.putInt("text", dark ? 0xFFFFFFFF : 0xFF1B1820);
        s.putInt("ripple", dark ? 0x33FFFFFF : 0x33000000);
        s.putInt("accent", 0xFFA8D672);
        s.putInt("accentText", dark ? 0xFFA8D672 : 0xFF465A2F);
        s.putInt("onAccent", 0xFF1B1820);
        s.putString("lang", "it");
        s.putString("fontFamily", "sans-serif");
        s.putString("fontAxes", "");
        s.putInt("fontWeight", 400);
        return s;
    }

    /** Records what the screen starts; {@code noPicker} and {@code noBrowser} make those starts fail as on a phone without them. */
    private static final class TestStarter implements PhotoScreen.Starter {
        final List<Intent> started = new ArrayList<>();
        final List<Intent> forResult = new ArrayList<>();
        final List<Integer> requests = new ArrayList<>();
        boolean noPicker, noBrowser;

        @Override
        public void start(Intent intent) {
            started.add(intent);
            if (noBrowser) throw new ActivityNotFoundException("no browser (test)");
        }

        @Override
        public void startForResult(Intent intent, int request) {
            forResult.add(intent);
            requests.add(request);
            if (noPicker && PICK_IMAGES.equals(intent.getAction())) throw new ActivityNotFoundException("no photo picker (test)");
        }
    }

    /** A send that never ends ({@code holds}), or answers {@code page} ({@code null}: failed) on the main thread, as the real one. */
    private static final class TestSender implements PhotoScreen.Sender {
        final boolean holds;
        final String page;
        int calls;
        Uri photo;
        Crop crop;
        CancellationSignal stop;
        Consumer<Result> reply;

        TestSender(boolean holds, String page) {
            this.holds = holds;
            this.page = page;
        }

        @Override
        public void send(Uri photo, Crop crop, CancellationSignal stop, Consumer<Result> done) {
            calls++;
            this.photo = photo;
            this.crop = crop;
            this.stop = stop;
            this.reply = done;
            if (!holds) new Handler(Looper.getMainLooper()).post(() -> done.accept(page == null ? null : new Result(page,
                    java.util.List.of("__Secure-ENID=session; Domain=.google.com; Path=/; Secure; HttpOnly"))));
        }
    }

    private TestStarter starter;
    private ActivityScenario<PhotoHost> scenario;
    private Uri photo;

    @Before
    public void photo() throws IOException {
        photo = Photos.jpeg("photo.jpg", PHOTO_W, PHOTO_H);
    }

    @After
    public void close() {
        if (scenario != null) scenario.close();
        PhotoHost.testStarter = null;
        PhotoHost.testSender = null;
        LensHost.failWebView = false;
    }

    /** PhotoHost for Bing with {@code style} and, if not null, {@code photo} given at the start, as Ganimede gives a pasted one. */
    private void launch(Bundle style, Uri given, TestSender sender) {
        launch("Bing", style, given, sender);
    }

    private void launch(String engine, Bundle style, Uri given, TestSender sender) {
        if (scenario != null) scenario.close();
        starter = new TestStarter();
        PhotoHost.testStarter = starter;
        PhotoHost.testSender = sender;
        Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), PhotoHost.class)
                .putExtra("engine", engine).putExtra("style", style);
        if (given != null) intent.setData(given); // same process: no grant needed
        scenario = ActivityScenario.launch(intent);
    }

    private void launchAtTheCrop(boolean dark, TestSender sender) {
        launch(style(dark), photo, sender);
        awaitCrop();
    }

    private PhotoHost host() {
        PhotoHost[] host = new PhotoHost[1];
        scenario.onActivity(a -> host[0] = a);
        return host[0];
    }

    /** Until photo_crop shows the photo, read off the main thread. */
    private void awaitCrop() {
        View root = host().getWindow().getDecorView();
        ViewConditionIdlingResource.await("the photo in photo_crop", root, v -> {
            View crop = v.findViewById(R.id.photo_crop);
            return crop != null && crop.isShown();
        });
    }

    private CropView cropView() {
        CropView[] view = new CropView[1];
        onView(withId(R.id.photo_crop)).check((v, e) -> {
            if (e != null) throw e;
            view[0] = (CropView) v;
        });
        return view[0];
    }

    private static int[] of(Crop c) {
        return new int[] {c.width, c.height, c.left, c.top, c.right, c.bottom};
    }

    /** A gesture measured from the fitted photo's bounds, inside the corner's reachable touch target. */
    private static void dragCorner(int corner, float insetDp) {
        CoordinatesProvider start = v -> {
            Crop c = ((CropView) v).crop();
            float scale = Math.min(v.getWidth() / (float) c.width, v.getHeight() / (float) c.height);
            float left = (v.getWidth() - c.width * scale) / 2;
            float top = (v.getHeight() - c.height * scale) / 2;
            float inset = insetDp * v.getResources().getDisplayMetrics().density;
            int[] xy = new int[2];
            v.getLocationOnScreen(xy);
            return new float[] {
                    xy[0] + left + (corner % 2 == 0 ? inset : c.width * scale - inset),
                    xy[1] + top + (corner < 2 ? inset : c.height * scale - inset)};
        };
        onView(withId(R.id.photo_crop)).perform(new GeneralSwipeAction(Swipe.SLOW, start, GeneralLocation.CENTER, Press.FINGER));
    }

    private void assertInitialCornerHas48dpTarget(int corner) {
        launchAtTheCrop(true, new TestSender(true, null));
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
        dragCorner(corner, 47); // Inside 48dp, outside the current 24dp hit area, on both axes.
        Crop after = cropView().crop();
        assertTrue("corner " + corner + " responds inside its 48dp target",
                (corner % 2 == 0 ? after.left > 0 : after.right < PHOTO_W)
                        && (corner < 2 ? after.top > 0 : after.bottom < PHOTO_H));
        assertEquals("opposite horizontal edge stays put", corner % 2 == 0 ? PHOTO_W : 0,
                corner % 2 == 0 ? after.right : after.left);
        assertEquals("opposite vertical edge stays put", corner < 2 ? PHOTO_H : 0,
                corner < 2 ? after.bottom : after.top);
    }

    /** The screen as it is now, for the CI's artifacts (TestStorage survives clearPackageData). */
    private static void shot(String name) throws IOException {
        Bitmap screen = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull("screenshot " + name, screen);
        TestStorage storage = new TestStorage(InstrumentationRegistry.getInstrumentation().getTargetContext().getContentResolver());
        try (OutputStream out = storage.openOutputFile("PhotoScreenFlow-" + name + ".png")) {
            assertTrue("screenshot " + name + " saved", screen.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    // choice

    @Test
    public void choiceShowsGalleryAndFile() throws IOException {
        for (boolean dark : new boolean[] {true, false}) {
            launch(style(dark), null, new TestSender(true, null));
            onView(withId(R.id.photo_gallery)).check(matches(isDisplayed()));
            onView(withId(R.id.photo_file)).check(matches(isDisplayed()));
            shot("choice-" + (dark ? "dark" : "light"));
        }
    }

    @Test
    public void galleryStartsThePhotoPicker() {
        launch(style(true), null, new TestSender(true, null));
        onView(withId(R.id.photo_gallery)).perform(click());
        assertEquals(1, starter.forResult.size());
        Intent pick = starter.forResult.get(0);
        assertEquals(PICK_IMAGES, pick.getAction());
        assertEquals("only photos, never videos", "image/*", pick.getType());
        assertTrue("nothing started without a result", starter.started.isEmpty());
    }

    @Test
    public void fileStartsTheDocumentPicker() {
        launch(style(true), null, new TestSender(true, null));
        onView(withId(R.id.photo_file)).perform(click());
        assertEquals(1, starter.forResult.size());
        Intent open = starter.forResult.get(0);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, open.getAction());
        assertEquals("image/*", open.getType());
        assertTrue("openable documents only", open.hasCategory(Intent.CATEGORY_OPENABLE));
    }

    @Test
    public void galleryFallsBackWithoutAPicker() {
        launch(style(true), null, new TestSender(true, null));
        starter.noPicker = true;
        onView(withId(R.id.photo_gallery)).perform(click());
        assertEquals("the picker, then the fallback", 2, starter.forResult.size());
        assertEquals(PICK_IMAGES, starter.forResult.get(0).getAction());
        Intent get = starter.forResult.get(1);
        assertEquals(Intent.ACTION_GET_CONTENT, get.getAction());
        assertEquals("image/*", get.getType());
        assertTrue("openable content only", get.hasCategory(Intent.CATEGORY_OPENABLE));
    }

    // crop

    @Test
    public void initialTopLeftCornerHas48dpTarget() { assertInitialCornerHas48dpTarget(0); }

    @Test
    public void initialTopRightCornerHas48dpTarget() { assertInitialCornerHas48dpTarget(1); }

    @Test
    public void initialBottomLeftCornerHas48dpTarget() { assertInitialCornerHas48dpTarget(2); }

    @Test
    public void initialBottomRightCornerHas48dpTarget() { assertInitialCornerHas48dpTarget(3); }

    @Test
    public void pickedPhotoOpensTheCrop() throws IOException {
        for (boolean dark : new boolean[] {true, false}) {
            launch(style(dark), null, new TestSender(true, null));
            onView(withId(R.id.photo_gallery)).perform(click());
            int request = starter.requests.get(0);
            scenario.onActivity(host -> host.deliver(request, Activity.RESULT_OK, new Intent().setData(photo)));
            awaitCrop();
            onView(withId(R.id.photo_search)).check(matches(isEnabled())).check(matches(withText("Cerca con Bing")));
            shot("crop-" + (dark ? "dark" : "light"));
        }
    }

    @Test
    public void givenPhotoGoesStraightToTheCrop() {
        launchAtTheCrop(true, new TestSender(true, null));
        onView(withId(R.id.photo_search)).check(matches(isDisplayed()));
        assertTrue("no picker started", starter.forResult.isEmpty());
    }

    @Test
    public void colorsComeFromStyle() {
        for (boolean dark : new boolean[] {true, false}) {
            Bundle style = style(dark);
            launchAtTheCrop(dark, new TestSender(true, null));
            onView(withId(R.id.photo_title)).check((v, e) ->
                    assertEquals("title in text", style.getInt("text"), ((TextView) v).getCurrentTextColor()));
            onView(withId(R.id.photo_search)).check((v, e) -> {
                assertEquals("button label in onAccent", style.getInt("onAccent"), ((TextView) v).getCurrentTextColor());
                // the mock's bottom bar (SettingsActivity.wizBar): the button's parent on the sheet
                assertEquals("bottom bar in sheet", style.getInt("sheet"), ((ColorDrawable) ((View) v.getParent()).getBackground()).getColor());
            });
        }
    }

    @Test
    public void italianTitleWithLangIt() {
        launch(style(true), null, new TestSender(true, null));
        onView(withId(R.id.photo_title)).check(matches(withText("Ricerca da foto")));
    }

    @Test
    public void emptyStyleStillDraws() {
        launch(new Bundle(), null, new TestSender(true, null));
        onView(withId(R.id.photo_gallery)).check(matches(isDisplayed()));
    }

    // send

    @Test
    public void untouchedCropSendsTheWholePhoto() {
        TestSender sender = new TestSender(true, null);
        launchAtTheCrop(true, sender);
        onView(withId(R.id.photo_search)).perform(click());
        assertEquals(1, sender.calls);
        assertEquals(photo, sender.photo);
        assertArrayEquals(new int[] {PHOTO_W, PHOTO_H, 0, 0, PHOTO_W, PHOTO_H}, of(sender.crop));
    }

    @Test
    public void sendingDisablesTheButton() throws IOException {
        for (boolean dark : new boolean[] {true, false}) {
            TestSender sender = new TestSender(true, null);
            launchAtTheCrop(dark, sender);
            onView(withId(R.id.photo_search)).perform(click());
            onView(withId(R.id.photo_search)).check(matches(not(isEnabled())))
                    .check((v, e) -> assertEquals("dimmed like SettingsKit.usable", 0.35f, v.getAlpha(), 0.001f));
            onView(withId(R.id.photo_progress)).check(matches(isDisplayed()));
            shot("sending-" + (dark ? "dark" : "light"));
            onView(withId(R.id.photo_search)).perform(click());
            assertEquals("a second tap sends nothing", 1, sender.calls);
        }
    }

    @Test
    public void backCancelsTheSend() {
        TestSender sender = new TestSender(true, null);
        launchAtTheCrop(true, sender);
        onView(withId(R.id.photo_search)).perform(click());
        pressBack();
        assertTrue("the send sees the cancel", sender.stop.isCanceled());
        onView(withId(R.id.photo_progress)).check(matches(not(isDisplayed())));
        onView(withId(R.id.photo_search)).check(matches(isEnabled()));
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
        assertFalse("back during a send stays on the screen", host().isFinishing());
    }

    @Test
    public void failedSendReturnsToTheCrop() throws IOException {
        for (boolean dark : new boolean[] {true, false}) {
            launchAtTheCrop(dark, new TestSender(false, null));
            onView(withId(R.id.photo_search)).perform(click());
            shot("error-" + (dark ? "dark" : "light")); // the toast is the system's: only the screenshot sees it (rule 23)
            onView(withId(R.id.photo_search)).check(matches(isEnabled()));
            onView(withId(R.id.photo_progress)).check(matches(not(isDisplayed())));
            onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
            assertFalse(host().isFinishing());
        }
    }

    @Test
    public void resultOpensTheBrowserInItsOwnTask() {
        launchAtTheCrop(true, new TestSender(false, BING_PAGE));
        PhotoHost host = host();
        onView(withId(R.id.photo_search)).perform(click());
        assertEquals(1, starter.started.size());
        Intent view = starter.started.get(0);
        assertEquals(Intent.ACTION_VIEW, view.getAction());
        assertEquals(Uri.parse(BING_PAGE), view.getData());
        assertTrue("a task of its own, not the Home's", (view.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue("the screen closes", host.isFinishing());
    }

    @Test
    public void withoutABrowserTheScreenStaysAtTheCrop() {
        launchAtTheCrop(true, new TestSender(false, BING_PAGE));
        starter.noBrowser = true;
        onView(withId(R.id.photo_search)).perform(click());
        assertEquals("the browser was asked for", 1, starter.started.size());
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
        onView(withId(R.id.photo_search)).check(matches(isEnabled()));
        assertFalse(host().isFinishing());
    }

    @Test
    public void lensCarriesItsSessionToThePrivateActivity() {
        // Lens opens only where LensActivity.available() (CONTRACT.md); API 33's WebView and later always have both features
        boolean lens = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
        if (Build.VERSION.SDK_INT >= 33) assertTrue("WebView on API " + Build.VERSION.SDK_INT + " without Lens's features", lens);
        else assumeTrue("this WebView cannot open Lens: withoutAWebViewLensSendsNothing covers the refusal", lens);
        String page = "https://www.google.com/search?vsrid=session";
        launch("Google Lens", style(true), photo, new TestSender(false, page));
        awaitCrop();
        PhotoHost host = host();
        onView(withId(R.id.photo_search)).perform(click());
        assertEquals(1, starter.started.size());
        Intent opened = starter.started.get(0);
        assertNotNull(opened.getComponent());
        assertEquals("org.ganimede.suggestions.LensActivity", opened.getComponent().getClassName());
        assertEquals(page, opened.getDataString());
        assertEquals("__Secure-ENID=session; Domain=.google.com; Path=/; Secure; HttpOnly",
                opened.getStringArrayListExtra("cookies").get(0));
        assertEquals(style(true).getInt("text"), opened.getBundleExtra("style").getInt("text"));
        assertEquals(0, opened.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
        assertTrue(host.isFinishing());
    }

    /** A phone without WebView: Lens could not show the results, so the photo never goes to Google. */
    @Test
    public void withoutAWebViewLensSendsNothing() {
        LensHost.failWebView = true;
        TestSender sender = new TestSender(false, "https://www.google.com/search?vsrid=session");
        launch("Google Lens", style(true), photo, sender);
        awaitCrop();
        onView(withId(R.id.photo_search)).perform(click());
        assertEquals("the photo never leaves", 0, sender.calls);
        assertEquals("Lens is not opened", 0, starter.started.size());
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
        onView(withId(R.id.photo_search)).check(matches(isEnabled()));
        assertFalse(host().isFinishing());
    }

    // recreation, edges

    @Test
    public void recreationDuringSendCancelsAndKeepsCropAndIgnoresLateReply() {
        TestSender sender = new TestSender(true, null);
        launchAtTheCrop(true, sender);
        dragCorner(0, 1);
        Crop before = cropView().crop();
        assertTrue("a nontrivial crop before sending", before.left > 0 && before.top > 0);
        onView(withId(R.id.photo_search)).perform(click());
        onView(withId(R.id.photo_search)).check(matches(not(isEnabled())));
        onView(withId(R.id.photo_progress)).check(matches(isDisplayed()));
        CancellationSignal pending = sender.stop;
        Consumer<Result> lateReply = sender.reply;

        scenario.recreate();
        awaitCrop();
        assertTrue("recreation cancels the pending send", pending.isCanceled());
        assertArrayEquals("the selected rectangle survives a pending send", of(before), of(cropView().crop()));
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed())).check(matches(isEnabled()));
        onView(withId(R.id.photo_search)).check(matches(isDisplayed())).check(matches(isEnabled()));
        onView(withId(R.id.photo_progress)).check(matches(not(isDisplayed())));

        onView(withId(R.id.photo_search)).perform(click());
        assertEquals("another send can start", 2, sender.calls);
        assertFalse("the new send has its own live signal", sender.stop.isCanceled());
        assertArrayEquals("the new send uses the restored rectangle", of(before), of(sender.crop));
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> lateReply.accept(new Result(BING_PAGE, java.util.List.of())));
        onView(withId(R.id.photo_crop)).check(matches(isDisplayed()));
        onView(withId(R.id.photo_search)).check(matches(not(isEnabled())));
        onView(withId(R.id.photo_progress)).check(matches(isDisplayed()));
        assertTrue("the old reply never opens a browser", starter.started.isEmpty());
        assertFalse("the recreated activity stays open", host().isFinishing());
    }

    @Test
    public void stateSurvivesRecreation() {
        launch(style(true), null, new TestSender(true, null));
        onView(withId(R.id.photo_gallery)).perform(click());
        int request = starter.requests.get(0);
        scenario.onActivity(host -> host.deliver(request, Activity.RESULT_OK, new Intent().setData(photo)));
        awaitCrop();
        // the photo's top left corner: photo_crop shows the whole photo centred (fit), so it is where the scale puts it
        CoordinatesProvider photoTopLeft = v -> {
            int[] xy = new int[2];
            v.getLocationOnScreen(xy);
            float scale = Math.min(v.getWidth() / (float) PHOTO_W, v.getHeight() / (float) PHOTO_H);
            return new float[] {xy[0] + (v.getWidth() - PHOTO_W * scale) / 2 + 1, xy[1] + (v.getHeight() - PHOTO_H * scale) / 2 + 1};
        };
        onView(withId(R.id.photo_crop)).perform(new GeneralSwipeAction(Swipe.SLOW, photoTopLeft, GeneralLocation.CENTER, Press.FINGER));
        Crop before = cropView().crop();
        assertTrue("the drag moved the top left corner: " + before.left + "," + before.top, before.left > 0 && before.top > 0);
        scenario.recreate();
        awaitCrop();
        assertArrayEquals("the same rectangle after recreation", of(before), of(cropView().crop()));
    }

    @Test
    public void bottomButtonClearsTheGestureArea() {
        launchAtTheCrop(true, new TestSender(true, null));
        onView(withId(R.id.photo_search)).check((v, e) -> {
            WindowInsets in = v.getRootWindowInsets();
            @SuppressWarnings("deprecation") // the API 26-29 reading of the navigation bar
            int bottom = Build.VERSION.SDK_INT >= 30
                    ? in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.mandatorySystemGestures()).bottom
                    : in.getSystemWindowInsetBottom();
            int[] xy = new int[2];
            v.getLocationInWindow(xy);
            int window = v.getRootView().getHeight();
            assertTrue("button bottom " + (xy[1] + v.getHeight()) + " above the inset from " + (window - bottom),
                    xy[1] + v.getHeight() <= window - bottom);
        });
    }
}
