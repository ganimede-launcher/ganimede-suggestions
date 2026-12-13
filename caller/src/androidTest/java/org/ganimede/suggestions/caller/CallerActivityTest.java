package org.ganimede.suggestions.caller;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The permission on PhotoActivity (CONTRACT.md §1, §3), from this app, installed before the plugin as Ganimede may be. The
 * screen belongs to another app here, so it is seen from outside with UiAutomator (rule 23): its only use in the plugin's tests.
 */
@RunWith(AndroidJUnit4.class)
public class CallerActivityTest {
    private static final String PLUGIN = "org.ganimede.suggestions";
    private static final String SAME_KEY_APK = "/data/local/tmp/ganimede-suggestions.apk";
    private static final String OTHER_KEY_APK = "/data/local/tmp/ganimede-suggestions-foreign.apk";
    private static final long SHOWN_MS = 10_000; // UiAutomator's ceiling for another app's window, not a pause

    private static Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    /** Removes any plugin, then installs {@code apk}: this app was there first. */
    private static void plugin(String apk) {
        Shell.run("pm uninstall " + PLUGIN);
        String out = Shell.run("pm install -r " + apk);
        assertTrue("pm install " + apk + " (tools/instrument.sh puts it there): " + out, out.contains("Success"));
    }

    /** CONTRACT.md §3's explicit Intent. NEW_TASK only because this app has no activity to start it from. */
    private static Intent photo(String engine) {
        return new Intent().setClassName(PLUGIN, PLUGIN + ".PhotoActivity").putExtra("engine", engine)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @After
    public void home() {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressHome();
    }

    @Test
    public void foreignSignatureIsRefused() {
        plugin(OTHER_KEY_APK);
        assertThrows("Android refuses a caller without the signature permission", SecurityException.class,
                () -> context().startActivity(photo("Bing")));
    }

    @Test
    public void sameSignatureOpensTheScreen() {
        plugin(SAME_KEY_APK);
        context().startActivity(photo("Bing"));
        UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        assertNotNull("the plugin's photo_gallery shows",
                device.wait(Until.findObject(By.res(PLUGIN, "photo_gallery")), SHOWN_MS));
    }
}
