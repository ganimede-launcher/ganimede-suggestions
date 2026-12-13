package org.ganimede.suggestions;

import android.content.ContentProviderClient;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLException;

import org.ganimede.suggestions.core.Engines;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Before a release, by hand: each of the eight engines still answers through the real provider (network). */
@Live
@RunWith(AndroidJUnit4.class)
public class LiveEnginesCheck {
    @Test
    public void everyEngineAnswersTest() throws Exception {
        List<String> silent = new ArrayList<>();
        try (ContentProviderClient client = InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getContentResolver().acquireUnstableContentProviderClient("org.ganimede.suggestions")) {
            Assert.assertNotNull("the plugin publishes its provider", client);
            for (String engine : new String[] {"DuckDuckGo", "Brave Search", "Startpage", "Kagi", "Ecosia", "Qwant", "Bing", "Google"}) {
                Uri uri = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=" + URLEncoder.encode(engine, "UTF-8")
                        + "&q=" + URLEncoder.encode("test", "UTF-8"));
                try (Cursor rows = client.query(uri, null, null, null, null, new CancellationSignal())) {
                    if (rows == null || rows.getCount() == 0) silent.add(engine + (rows == null ? " (null)" : " (no rows)"));
                }
            }
        }
        Assert.assertTrue("engines without rows for \"test\": " + silent, silent.isEmpty());
    }

    /** The retry for a refused request (TLS, hostname, the answer's length, chunks and gzip) against each real engine. */
    @Test
    public void everyEngineAnswersOverIpv4Test() throws Exception {
        List<String> silent = new ArrayList<>();
        for (String engine : new String[] {"DuckDuckGo", "Brave Search", "Startpage", "Kagi", "Ecosia", "Qwant", "Bing", "Google"}) {
            URL url = new URL(Engines.url(engine, "test"));
            try {
                if (SuggestProvider.fetch(ipv4(url.getHost()), url, null).isEmpty())
                    silent.add(engine + " (no rows)");
            } catch (IOException e) {
                silent.add(engine + " (" + e + ")");
            }
        }
        Assert.assertTrue("engines without rows for \"test\" over IPv4: " + silent, silent.isEmpty());
    }

    /** The hand-made TLS of the retry checks the certificate's host: another engine's server is refused. */
    @Test
    public void theRetryRefusesAnotherHostsCertificateTest() throws Exception {
        URL brave = new URL(Engines.url("Brave Search", "test"));
        URL duckDuckGo = new URL(Engines.url("DuckDuckGo", "test"));
        Assert.assertThrows(SSLException.class, () -> SuggestProvider.fetch(ipv4(duckDuckGo.getHost()), brave, null));
    }

    /** {@code host}'s first IPv4 address, whatever the network's other addresses (Ipv4Get.address asks for dual stack). */
    private static Inet4Address ipv4(String host) throws IOException {
        for (InetAddress a : InetAddress.getAllByName(host)) if (a instanceof Inet4Address ipv4) return ipv4;
        throw new IOException(host + " has no IPv4 address");
    }
}
