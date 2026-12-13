package org.ganimede.suggestions;

import static androidx.test.espresso.Espresso.onIdle;

import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;

import androidx.test.espresso.IdlingResource;
import androidx.test.espresso.UiController;
import androidx.test.espresso.IdlingRegistry;
import androidx.test.platform.app.InstrumentationRegistry;

import java.util.function.Predicate;

/**
 * An event-driven Espresso wait for a state reached while a view lays out, animates, or detaches.
 * Copied from Ganimede, src/androidTest/java/org/ganimede/launcher/ViewConditionIdlingResource.java (issue 273: the plugin is
 * another repository).
 */
final class ViewConditionIdlingResource implements IdlingResource, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnWindowFocusChangeListener, AutoCloseable {
    private final String name;
    private final View view;
    private final Predicate<View> condition;
    private ResourceCallback callback;
    private boolean transitioned;

    ViewConditionIdlingResource(String name, View view, Predicate<View> condition) {
        this.name = name;
        this.view = view;
        this.condition = condition;
        onMain(() -> {
            view.addOnAttachStateChangeListener(this);
            listen();
        });
    }

    /** The same wait from inside a ViewAction, on the main thread, where Espresso's onIdle is not allowed: the UiController loops until the condition holds. */
    static void await(UiController ui, String name, View view, Predicate<View> condition) {
        try (ViewConditionIdlingResource idle = new ViewConditionIdlingResource(name, view, condition)) {
            IdlingRegistry.getInstance().register(idle);
            try {
                ui.loopMainThreadUntilIdle();
            } finally {
                IdlingRegistry.getInstance().unregister(idle);
            }
        }
    }

    private static void onMain(Runnable work) {
        if (Looper.myLooper() == Looper.getMainLooper()) work.run();
        else InstrumentationRegistry.getInstrumentation().runOnMainSync(work);
    }

    static void await(String name, View view, Predicate<View> condition) {
        try (ViewConditionIdlingResource idle = new ViewConditionIdlingResource(name, view, condition)) {
            IdlingRegistry.getInstance().register(idle);
            try {
                onIdle(); // A closing or not-yet-focused window cannot be the root of a ViewInteraction.
            } finally {
                IdlingRegistry.getInstance().unregister(idle);
            }
        }
    }

    @Override public String getName() { return name; }

    @Override public boolean isIdleNow() {
        boolean idle = condition.test(view);
        if (idle) transition();
        else transitioned = false; // busy again (a window losing the focus while it rebuilds): its next idle needs its own message
        return idle;
    }

    @Override public void registerIdleTransitionCallback(ResourceCallback callback) {
        this.callback = callback;
        if (condition.test(view)) transition();
    }

    @Override public boolean onPreDraw() { transitionIfReady(); return true; }

    @Override public void onGlobalLayout() { transitionIfReady(); }

    @Override public void onWindowFocusChanged(boolean hasFocus) { transitionIfReady(); }

    @Override public void onViewAttachedToWindow(View v) { listen(); transitionIfReady(); }

    @Override public void onViewDetachedFromWindow(View v) { transitionIfReady(); }

    @Override public void close() {
        onMain(() -> {
            view.removeOnAttachStateChangeListener(this);
            ViewTreeObserver observer = view.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(this);
                observer.removeOnGlobalLayoutListener(this);
                observer.removeOnWindowFocusChangeListener(this);
            }
        });
    }

    private void listen() {
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
            observer.removeOnGlobalLayoutListener(this);
            observer.addOnPreDrawListener(this);
            observer.addOnGlobalLayoutListener(this);
            observer.removeOnWindowFocusChangeListener(this);
            observer.addOnWindowFocusChangeListener(this);
        }
    }

    private void transitionIfReady() {
        if (condition.test(view)) transition();
    }

    private void transition() {
        if (transitioned) return;
        transitioned = true;
        if (callback != null) callback.onTransitionToIdle();
    }
}
