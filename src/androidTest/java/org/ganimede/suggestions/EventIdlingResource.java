package org.ganimede.suggestions;

import static androidx.test.espresso.Espresso.onIdle;

import androidx.test.espresso.IdlingRegistry;
import androidx.test.espresso.IdlingResource;

import java.util.concurrent.atomic.AtomicBoolean;

/** One event from a worker or a remote provider; Espresso owns the wait. */
final class EventIdlingResource implements IdlingResource {
    private final String name;
    private final AtomicBoolean signalled = new AtomicBoolean();
    private volatile ResourceCallback callback;

    EventIdlingResource(String name) { this.name = name; }

    void signal() {
        signalled.set(true);
        ResourceCallback ready = callback;
        if (ready != null) ready.onTransitionToIdle();
    }

    void await() {
        IdlingRegistry.getInstance().register(this);
        try { onIdle(); }
        finally { IdlingRegistry.getInstance().unregister(this); }
    }

    @Override public String getName() { return name; }
    @Override public boolean isIdleNow() { return signalled.get(); }
    @Override public void registerIdleTransitionCallback(ResourceCallback callback) {
        this.callback = callback;
        if (signalled.get()) callback.onTransitionToIdle();
    }
}
