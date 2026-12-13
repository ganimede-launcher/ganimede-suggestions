package org.ganimede.suggestions;

import android.content.ContentProviderClient;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Before a release, by hand (network): testers' report 12/12. Brave answers the plugin's first connection, then refuses
 * with 429 every new connection that resumes the TLS session, after the server closed the idle one. The pause is the
 * user's, not a wait for the app: the server must drop the kept-alive connection.
 */
@Live
@RunWith(AndroidJUnit4.class)
public class LiveBraveAfterPauseCheck {
    @Test
    public void braveAnswersAfterAPauseTest() throws Exception {
        List<String> silent = new ArrayList<>();
        try (ContentProviderClient client = InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getContentResolver().acquireUnstableContentProviderClient("org.ganimede.suggestions")) {
            Assert.assertNotNull("the plugin publishes its provider", client);
            for (String q : new String[] {"prova", "prego", "sassari"}) {
                Uri uri = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=Brave%20Search&q=" + q);
                try (Cursor rows = client.query(uri, null, null, null, null, new CancellationSignal())) {
                    if (rows == null || rows.getCount() == 0) silent.add(q);
                }
                SystemClock.sleep(40_000);
            }
        }
        Assert.assertTrue("Brave without rows after a pause: " + silent, silent.isEmpty());
    }
}
