package org.ganimede.suggestions;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;

import org.ganimede.suggestions.core.Body;
import org.ganimede.suggestions.core.Crop;
import org.ganimede.suggestions.core.PhotoEngines.Result;
import org.ganimede.suggestions.core.Engines;
import org.ganimede.suggestions.core.Multipart;
import org.ganimede.suggestions.core.LensPolicy;
import org.ganimede.suggestions.core.PhotoEngines;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The one upload of the cleaned JPEG; no redirects, cache or photo on disk; Lens keeps only its response cookies. */
final class Sender implements PhotoScreen.Sender {
    private final ContentResolver resolver;
    private final String engine;
    private final Executor work;
    private final Handler main = new Handler(Looper.getMainLooper());

    Sender(ContentResolver resolver, String engine, Executor work) {
        this.resolver = resolver;
        this.engine = engine;
        this.work = work;
    }

    @Override public void send(Uri photo, Crop crop, CancellationSignal stop, Consumer<Result> done) {
        work.execute(() -> {
            Result result = null;
            try {
                stop.throwIfCanceled();
                byte[] jpeg = CleanPhoto.jpeg(resolver, photo, crop, stop);
                stop.throwIfCanceled();
                result = upload(jpeg, stop);
            } catch (IOException | RuntimeException e) {
                // A failed send is displayed by the screen, never logged with photo data or addresses.
            }
            Result page = result;
            main.post(() -> { if (!stop.isCanceled()) done.accept(page); });
        });
    }

    private Result upload(byte[] jpeg, CancellationSignal stop) throws IOException {
        String boundary = "Ganimede" + UUID.randomUUID();
        PhotoEngines.Upload upload = PhotoEngines.upload(engine, boundary, jpeg);
        if (upload == null) return null;
        HttpURLConnection connection = (HttpURLConnection) new URL(upload.url()).openConnection();
        try {
            stop.setOnCancelListener(connection::disconnect);
            stop.throwIfCanceled();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("User-Agent", Engines.USER_AGENT);
            connection.setRequestProperty("Content-Type", Multipart.type(boundary));
            connection.setFixedLengthStreamingMode(upload.body().length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(upload.body());
            }
            stop.throwIfCanceled();
            int status = connection.getResponseCode();
            String body = null;
            // Only TinEye has a JSON response; Lens and Bing return a Location.
            if (status == 200 && "TinEye".equals(engine)) {
                try (InputStream in = connection.getInputStream()) {
                    body = new String(Body.bytes(in, 64 * 1024), StandardCharsets.UTF_8);
                }
            }
            stop.throwIfCanceled();
            String page = PhotoEngines.result(engine, status, connection.getHeaderField("Location"), body);
            return page == null ? null : new Result(page, "Google Lens".equals(engine)
                    ? LensPolicy.cookies(connection.getHeaderFields()) : java.util.List.of());
        } finally {
            stop.setOnCancelListener(null);
            connection.disconnect();
        }
    }
}
