package org.ganimede.suggestions.caller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.ContentProviderClient;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.CancellationSignal;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The real plugin, called as Ganimede calls it (CONTRACT.md §1-2) by this app, installed before the plugin. Each test puts the
 * plugin it needs: the debug APK (same key as this app) or the same APK re-signed with another key (tools/resign.sh), both
 * left in /data/local/tmp by tools/instrument.sh. Only requests the plugin answers without the network.
 */
@RunWith(AndroidJUnit4.class)
public class CallerProviderTest {
    private static final String PLUGIN = "org.ganimede.suggestions";
    private static final String SAME_KEY_APK = "/data/local/tmp/ganimede-suggestions.apk";
    private static final String OTHER_KEY_APK = "/data/local/tmp/ganimede-suggestions-foreign.apk";

    private static Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    /** Removes any plugin, then installs {@code apk}: this app was there first. */
    private static void plugin(String apk) {
        Shell.run("pm uninstall " + PLUGIN);
        String out = Shell.run("pm install -r " + apk);
        assertTrue("pm install " + apk + " (tools/instrument.sh puts it there): " + out, out.contains("Success"));
    }

    private static Cursor query(String uri) throws Exception {
        try (ContentProviderClient client = context().getContentResolver().acquireUnstableContentProviderClient(PLUGIN)) {
            assertNotNull("the plugin publishes the provider " + PLUGIN, client);
            return client.query(Uri.parse(uri), null, null, null, null, new CancellationSignal());
        }
    }

    @Test
    public void sameSignatureAnswers() throws Exception {
        plugin(SAME_KEY_APK);
        try (Cursor rows = query("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a")) {
            assertNotNull("1 character: an empty cursor, not null", rows);
            assertArrayEquals("one column, suggest_text_1", new String[] {"suggest_text_1"}, rows.getColumnNames());
            assertEquals("1 character: no rows", 0, rows.getCount());
        }
    }

    @Test
    public void sameSignatureWithoutTextGetsNull() throws Exception {
        plugin(SAME_KEY_APK);
        assertNull("no q: null", query("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo"));
    }

    @Test
    public void foreignSignatureIsRefused() {
        plugin(OTHER_KEY_APK);
        assertThrows("Android refuses a caller without the signature permission", SecurityException.class,
                () -> query("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a"));
    }

    @Test
    public void iconsLoad() throws Exception {
        plugin(SAME_KEY_APK);
        PackageManager pm = context().getPackageManager();
        ProviderInfo provider = pm.resolveContentProvider(PLUGIN, PackageManager.GET_META_DATA);
        assertNotNull("the provider is visible to this app (<queries>)", provider);
        assertNotNull("the provider has meta-data", provider.metaData);
        int light = provider.metaData.getInt("org.ganimede.suggestions.icon.light");
        int dark = provider.metaData.getInt("org.ganimede.suggestions.icon.dark");
        assertNotEquals("icon.light names a drawable", 0, light);
        assertNotEquals("icon.dark names a drawable", 0, dark);
        assertNotEquals("light and dark are two drawables", light, dark);
        for (int id : new int[] {light, dark}) {
            Drawable icon = pm.getDrawable(PLUGIN, id, provider.applicationInfo);
            assertNotNull("drawable 0x" + Integer.toHexString(id) + " survives R8 and resource shrinking", icon);
            assertTrue("drawable 0x" + Integer.toHexString(id) + " has a size",
                    icon.getIntrinsicWidth() > 0 && icon.getIntrinsicHeight() > 0);
        }
    }
}
