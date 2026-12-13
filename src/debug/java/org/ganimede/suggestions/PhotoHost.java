package org.ganimede.suggestions;

import android.content.Intent;

/**
 * PhotoActivity with the test's Starter and Sender (PhotoScreenFlow), debug builds only. Everything else is PhotoActivity's:
 * the engine check, the screen, the saved state, «back», the end of a send on destroy.
 */
public final class PhotoHost extends PhotoActivity {
    /** Set by the test before each launch. */
    public static PhotoScreen.Starter testStarter;
    public static PhotoScreen.Sender testSender;

    @Override
    protected PhotoScreen.Starter starter() {
        return testStarter;
    }

    @Override
    protected PhotoScreen.Sender sender() {
        return testSender;
    }

    /** The answer of an activity the test's Starter was asked to start for a result, as Android would deliver it. */
    public void deliver(int request, int result, Intent data) {
        onActivityResult(request, result, data);
    }
}
