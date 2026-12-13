package org.ganimede.suggestions;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.ProxyFileDescriptorCallback;
import android.os.RemoteException;
import android.os.storage.StorageManager;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/** Debug-only, remote photo source: dies during read, or holds openFile until cancellation/release. */
public final class PhotoFaultProvider extends ContentProvider {
    public static final String AUTHORITY = "org.ganimede.suggestions.photo-faults";
    public static final int READING = 1, BLOCKED = 2, CANCELLED = 3, NEXT = 4;
    private volatile Messenger events;
    private volatile CountDownLatch release = new CountDownLatch(1);

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if ("arm".equals(method)) {
            events = extras.getParcelable("events");
            release = new CountDownLatch(1);
        } else if ("release".equals(method)) {
            release.countDown();
        }
        return Bundle.EMPTY;
    }

    private void event(int what) {
        try { events.send(Message.obtain(null, what)); }
        catch (RemoteException e) { throw new IllegalStateException("test event recipient died", e); }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return openFile(uri, mode, null);
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
        if (uri.getPathSegments().size() == 2 && "file".equals(uri.getPathSegments().get(0)) && "r".equals(mode)) {
            return ParcelFileDescriptor.open(new File(getContext().getCacheDir(), uri.getPathSegments().get(1)),
                    ParcelFileDescriptor.MODE_READ_ONLY);
        }
        switch (uri.getLastPathSegment()) {
            case "dying":
                HandlerThread reader = new HandlerThread("dying-photo");
                reader.start();
                try {
                    // onRead runs only after openFile has returned its descriptor to the client.
                    return getContext().getSystemService(StorageManager.class).openProxyFileDescriptor(
                            ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                                @Override public long onGetSize() { return 1; }
                                @Override public int onRead(long offset, int size, byte[] data) {
                                    event(READING);
                                    Process.killProcess(Process.myPid());
                                    return 0;
                                }
                                @Override public void onRelease() { reader.quitSafely(); }
                            }, new Handler(reader.getLooper()));
                } catch (IOException e) {
                    reader.quitSafely();
                    throw new FileNotFoundException(e.toString());
                }
            case "blocked":
                CountDownLatch gate = release;
                if (signal != null) signal.setOnCancelListener(() -> {
                    event(CANCELLED);
                    gate.countDown();
                });
                event(BLOCKED);
                try { gate.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                if (signal != null) signal.throwIfCanceled();
                throw new FileNotFoundException("blocked photo released by cleanup");
            case "next":
                event(NEXT);
                throw new FileNotFoundException("next photo deliberately unreadable: no network upload");
            default:
                throw new FileNotFoundException(uri.toString());
        }
    }

    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
