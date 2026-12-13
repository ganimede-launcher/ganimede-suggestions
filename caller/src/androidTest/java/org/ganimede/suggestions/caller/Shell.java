package org.ganimede.suggestions.caller;

import android.os.ParcelFileDescriptor;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * The device's shell (uid shell, what adb runs as) for what the app's process may not do: install and remove the plugin.
 * Returns once the command has ended. Copied from Ganimede (src/androidTest/.../Shell.java), trimmed to run().
 */
final class Shell {
    private Shell() {}

    /** Runs the command and returns what it printed. */
    static String run(String command) {
        ParcelFileDescriptor out = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
        try (InputStream in = new FileInputStream(out.getFileDescriptor())) {
            ByteArrayOutputStream text = new ByteArrayOutputStream(); // InputStream.readAllBytes is API 33; this runs on 26 too
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) text.write(buffer, 0, n);
            return text.toString("UTF-8");
        } catch (IOException e) {
            throw new UncheckedIOException(command, e);
        } finally {
            try {
                out.close();
            } catch (IOException ignored) { // the output was read whole, or the exception above says why not
            }
        }
    }
}
