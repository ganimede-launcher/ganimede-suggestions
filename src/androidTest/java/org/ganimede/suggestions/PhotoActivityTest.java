package org.ganimede.suggestions;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.Locale;
import java.util.Map;

/**
 * CONTRACT.md §3: with an engine other than the three, or none, PhotoActivity finishes at once and draws nothing. Started
 * here, in the plugin's own process, where the permission is the plugin's own (the caller's tests prove the permission).
 */
@RunWith(AndroidJUnit4.class)
public class PhotoActivityTest {
    private static Intent photoActivity() {
        Context plugin = InstrumentationRegistry.getInstrumentation().getTargetContext();
        return new Intent().setClassName(plugin, "org.ganimede.suggestions.PhotoActivity"); // the name is the contract's
    }

    @Test
    public void lensActivityIsPrivate() throws Exception {
        Context plugin = InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.pm.ActivityInfo info = plugin.getPackageManager().getActivityInfo(
                new android.content.ComponentName(plugin, "org.ganimede.suggestions.LensActivity"), 0);
        assertFalse(info.exported);
    }

    @Test
    public void unknownEngineFinishes() {
        try (ActivityScenario<PhotoActivity> s = ActivityScenario.launch(photoActivity().putExtra("engine", "Yandex"))) {
            assertEquals(Lifecycle.State.DESTROYED, s.getState());
        }
    }

    @Test
    public void missingEngineFinishes() {
        try (ActivityScenario<PhotoActivity> s = ActivityScenario.launch(photoActivity())) {
            assertEquals(Lifecycle.State.DESTROYED, s.getState());
        }
    }

    @Test public void lensUnavailableMessageIsTranslated() {
        Context plugin = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Map.of(
                "en", "Google Lens is not available on this phone",
                "it", "Google Lens non è disponibile su questo telefono",
                "fr", "Google Lens n’est pas disponible sur ce téléphone",
                "es", "Google Lens no está disponible en este teléfono",
                "pt", "O Google Lens não está disponível neste telemóvel"
        ).forEach((language, expected) -> {
            Configuration configuration = new Configuration(plugin.getResources().getConfiguration());
            configuration.setLocale(Locale.forLanguageTag(language));
            assertEquals(language, expected, plugin.createConfigurationContext(configuration).getString(R.string.lens_unavailable));
        });
    }
}
