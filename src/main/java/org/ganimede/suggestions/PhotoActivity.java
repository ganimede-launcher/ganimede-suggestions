package org.ganimede.suggestions;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.ganimede.suggestions.core.PhotoEngines;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** CONTRACT.md §3: the engine check and the screen's Android lifecycle. */
public class PhotoActivity extends Activity {
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private PhotoScreen screen;
    private OnBackInvokedCallback backCallback;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String engine = getIntent().getStringExtra("engine");
        if (!PhotoEngines.known(engine)) {
            finish();
            return;
        }
        PhotoStyle.window(this);
        screen = new PhotoScreen(this, engine, getIntent().getBundleExtra("style"), getIntent().getData(), saved,
                starter(), sender(), work, this::busy);
    }

    private void busy(boolean busy) {
        if (Build.VERSION.SDK_INT < 33) return;
        if (busy && backCallback == null) {
            backCallback = () -> { if (screen != null) screen.back(); };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } else if (!busy && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (screen == null || !screen.back()) super.onBackPressed();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (screen != null) screen.result(request, result, data);
    }

    @Override protected void onSaveInstanceState(Bundle saved) {
        if (screen != null) screen.save(saved);
        super.onSaveInstanceState(saved);
    }

    @Override protected void onDestroy() {
        if (screen != null) screen.close();
        busy(false);
        work.shutdownNow();
        super.onDestroy();
    }

    protected PhotoScreen.Starter starter() {
        return new PhotoScreen.Starter() {
            @Override public void start(Intent intent) { startActivity(intent); }
            @Override public void startForResult(Intent intent, int request) { startActivityForResult(intent, request); }
        };
    }

    protected PhotoScreen.Sender sender() {
        return new Sender(getContentResolver(), getIntent().getStringExtra("engine"), work);
    }
}
