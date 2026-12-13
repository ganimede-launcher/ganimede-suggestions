package org.ganimede.suggestions;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.Messenger;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.ganimede.suggestions.core.Crop;
import org.ganimede.suggestions.core.PhotoEngines.Result;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Real Binder/descriptor failures from a debug provider in its own process, never a network request. */
@RunWith(AndroidJUnit4.class)
public class ProviderPhotoTest {
    private final ContentResolver resolver = InstrumentationRegistry.getInstrumentation().getTargetContext().getContentResolver();

    private static Uri photo(String path) {
        return Uri.parse("content://" + PhotoFaultProvider.AUTHORITY + "/" + path);
    }

    private void control(String method, Bundle extras) throws Exception {
        // A stable control client would itself kill the test when the fixture dies.
        try (ContentProviderClient client = resolver.acquireUnstableContentProviderClient(PhotoFaultProvider.AUTHORITY)) {
            assertNotNull("remote debug photo provider", client);
            client.call(method, null, extras);
        }
    }

    @Test
    public void providerDeathIsAnUnreadablePhotoAndThePluginSurvives() throws Exception {
        EventIdlingResource reading = new EventIdlingResource("provider reached the descriptor read before dying");
        Bundle extras = new Bundle();
        extras.putParcelable("events", new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.what == PhotoFaultProvider.READING) reading.signal();
            return true;
        })));
        control("arm", extras);
        ExecutorService work = Executors.newSingleThreadExecutor();
        EventIdlingResource finished = new EventIdlingResource("photo read returned after provider death");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            work.execute(() -> {
                try { CleanPhoto.jpeg(resolver, photo("dying"), Crop.whole(800, 600)); }
                catch (Throwable e) { failure.set(e); }
                finally { finished.signal(); }
            });
            finished.await();
            reading.await();
            assertTrue("provider death must become IOException, got " + failure.get(), failure.get() instanceof IOException);
        } finally {
            work.shutdownNow();
        }
    }

    @Test
    public void cancelledPhotoReadLetsTheNextSendStart() throws Exception {
        EventIdlingResource blocked = new EventIdlingResource("provider is blocked opening the first photo");
        EventIdlingResource cancelled = new EventIdlingResource("provider received the photo cancellation");
        EventIdlingResource next = new EventIdlingResource("second send reached the provider on the same executor");
        Bundle extras = new Bundle();
        extras.putParcelable("events", new Messenger(new Handler(Looper.getMainLooper(), message -> {
            switch (message.what) {
                case PhotoFaultProvider.BLOCKED: blocked.signal(); break;
                case PhotoFaultProvider.CANCELLED: cancelled.signal(); break;
                case PhotoFaultProvider.NEXT: next.signal(); break;
            }
            return true;
        })));
        control("arm", extras);
        ExecutorService work = Executors.newSingleThreadExecutor();
        Sender sender = new Sender(resolver, "Bing", work);
        CancellationSignal stop = new CancellationSignal();
        AtomicBoolean staleReply = new AtomicBoolean();
        AtomicReference<Result> secondReply = new AtomicReference<>();
        EventIdlingResource finished = new EventIdlingResource("second send completed after cancelling the blocked photo");
        try {
            sender.send(photo("blocked"), Crop.whole(800, 600), stop, page -> staleReply.set(true));
            blocked.await();
            stop.cancel();
            sender.send(photo("next"), Crop.whole(800, 600), new CancellationSignal(), page -> {
                secondReply.set(page);
                finished.signal();
            });
            next.await();
            cancelled.await();
            finished.await();
            assertNull("unreadable second photo returns failure without uploading", secondReply.get());
            assertFalse("cancelled send never delivers a late reply", staleReply.get());
        } finally {
            stop.cancel();
            control("release", null);
            EventIdlingResource drained = new EventIdlingResource("sender executor drained after fixture release");
            work.execute(drained::signal);
            try { drained.await(); }
            finally { work.shutdownNow(); }
        }
    }
}
