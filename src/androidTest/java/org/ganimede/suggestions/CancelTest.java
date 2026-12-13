package org.ganimede.suggestions;

import static org.junit.Assert.assertThrows;

import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * CONTRACT.md §2: a cancelled request ends in OperationCanceledException, a cursor included. Called in process (an IPC client
 * checks the signal itself before sending); the network path is not covered here, only the check before the cursor goes back.
 */
@RunWith(AndroidJUnit4.class)
public class CancelTest {
    @Test
    public void cancelledBeforeTheCursorGoesBackIsCancelled() {
        CancellationSignal stop = new CancellationSignal();
        stop.cancel();
        Uri oneCharacter = Uri.parse("content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a");
        assertThrows("an empty cursor for a cancelled request", OperationCanceledException.class,
                () -> new SuggestProvider().query(oneCharacter, null, null, null, null, stop));
    }
}
