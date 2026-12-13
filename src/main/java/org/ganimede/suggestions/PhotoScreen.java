package org.ganimede.suggestions;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.ganimede.suggestions.core.Crop;
import org.ganimede.suggestions.core.PhotoEngines.Result;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Choice -> crop -> send. Only Starter and Sender cross the screen's external boundaries. */
public final class PhotoScreen {
    private static final int PICK_PHOTO = 301;
    private static final String PICK_IMAGES = "android.provider.action.PICK_IMAGES";
    private final Activity host;
    private final String engine;
    private final PhotoStyle style;
    private final Bundle givenStyle;
    private final Starter starter;
    private final Sender sender;
    private final Executor work;
    private final Consumer<Boolean> busyChanged;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout content;
    private final LinearLayout bar;
    private final TextView search;
    private final ProgressBar progress;
    private CropView crop;
    private Uri photo;
    private Crop restored;
    private CancellationSignal sending;
    private boolean closed;
    private int loading;

    PhotoScreen(Activity host, String engine, Bundle givenStyle, Uri givenPhoto, Bundle saved,
                Starter starter, Sender sender, Executor work, Consumer<Boolean> busyChanged) {
        this.host = host;
        this.engine = engine;
        this.givenStyle = givenStyle;
        this.starter = starter;
        this.sender = sender;
        this.work = work;
        this.busyChanged = busyChanged;
        style = new PhotoStyle(host, givenStyle);
        if (saved != null) {
            String uri = saved.getString("photo");
            givenPhoto = uri == null ? null : Uri.parse(uri);
            int[] box = saved.getIntArray("crop");
            if (box != null && box.length == 6) restored = Crop.of(box[0], box[1], box[2], box[3], box[4], box[5]);
        }
        FrameLayout root = new FrameLayout(style.context);
        LinearLayout page = new LinearLayout(style.context);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(style.scrim);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = new LinearLayout(style.context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(style.dp(8), style.dp(8), style.dp(16), style.dp(8));
        TextView back = style.text("←", 24, style.text, false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(style.context.getString(android.R.string.cancel));
        back.setBackground(style.button(0, 24));
        back.setOnClickListener(v -> host.onBackPressed());
        top.addView(back, new LinearLayout.LayoutParams(style.dp(48), style.dp(48)));
        TextView title = style.text(style.context.getString(R.string.photo_title), 28, style.text, true);
        title.setId(R.id.photo_title);
        title.setPadding(style.dp(8), 0, 0, 0);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(top, new LinearLayout.LayoutParams(-1, -2));
        content = new FrameLayout(style.context);
        content.setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(24));
        page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        bar = new LinearLayout(style.context);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.setPadding(style.dp(12), style.dp(10), style.dp(16), style.dp(10));
        bar.setBackgroundColor(style.sheet);
        progress = new ProgressBar(style.context, null, android.R.attr.progressBarStyleSmall);
        progress.setId(R.id.photo_progress);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(style.accentText));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressSize = new LinearLayout.LayoutParams(style.dp(24), style.dp(24));
        progressSize.setMarginEnd(style.dp(16));
        bar.addView(progress, progressSize);
        search = style.text(style.context.getString(R.string.photo_search, engine), 16, style.onAccent, true);
        search.setId(R.id.photo_search);
        search.setGravity(Gravity.CENTER);
        search.setPadding(style.dp(28), 0, style.dp(28), 0);
        search.setMinHeight(style.dp(52));
        search.setBackground(style.button(style.accent, 26));
        search.setOnClickListener(v -> send());
        bar.addView(search, new LinearLayout.LayoutParams(-2, -2));
        bar.setVisibility(View.GONE);
        page.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        style.insets(host, root);
        host.setContentView(root);
        root.requestApplyInsets();
        choice();
        if (givenPhoto != null) load(givenPhoto);
    }

    private void choice() {
        content.removeAllViews();
        ScrollView scroll = new ScrollView(style.context);
        LinearLayout card = new LinearLayout(style.context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(0, style.dp(6), 0, style.dp(6));
        card.setBackground(style.round(style.card, 24));
        card.setClipToOutline(true);
        card.addView(row(R.id.photo_gallery, R.string.photo_gallery, true, this::gallery));
        card.addView(row(R.id.photo_file, R.string.photo_file, false,
                () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE))));
        scroll.addView(card);
        content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    }

    private TextView row(int id, int label, boolean image, Runnable tap) {
        TextView row = style.text(style.context.getString(label), 17, style.text, false);
        row.setId(id);
        row.setMinHeight(style.dp(56));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(style.dp(20), style.dp(12), style.dp(16), style.dp(12));
        Drawable glyph = new Glyph(image, style.accentText);
        glyph.setBounds(0, 0, style.dp(40), style.dp(40));
        row.setCompoundDrawablesRelative(glyph, null, null, null);
        row.setCompoundDrawablePadding(style.dp(16));
        row.setBackground(style.button(0, 0));
        row.setOnClickListener(v -> tap.run());
        return row;
    }

    private void gallery() {
        try {
            starter.startForResult(new Intent(PICK_IMAGES).setType("image/*"), PICK_PHOTO);
        } catch (ActivityNotFoundException e) {
            pick(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE));
        }
    }

    private void pick(Intent intent) {
        try { starter.startForResult(intent, PICK_PHOTO); }
        catch (ActivityNotFoundException e) { failed(); }
    }

    void result(int request, int result, Intent data) {
        if (request == PICK_PHOTO && result == Activity.RESULT_OK && data != null && data.getData() != null) load(data.getData());
    }

    private void load(Uri uri) {
        photo = uri;
        int version = ++loading;
        work.execute(() -> {
            CleanPhoto.Preview loaded = null;
            try { loaded = CleanPhoto.preview(host.getContentResolver(), uri); }
            catch (IOException e) { /* The same system message as a failed send. */ }
            CleanPhoto.Preview ready = loaded;
            main.post(() -> {
                if (closed || version != loading) {
                    if (ready != null) ready.bitmap().recycle();
                    return;
                }
                if (ready == null) {
                    photo = null;
                    failed();
                    return;
                }
                if (crop != null) crop.close();
                crop = new CropView(style.context);
                crop.setContentDescription(style.context.getString(R.string.photo_title));
                crop.photo(ready, restored, style.accent);
                restored = null;
                content.removeAllViews();
                content.addView(crop, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
                bar.setVisibility(View.VISIBLE);
            });
        });
    }

    private void send() {
        if (sending != null || crop == null || closed) return;
        // Without a WebView that keeps Lens's limits the results could not show: the photo never goes to Google.
        if ("Google Lens".equals(engine) && !LensActivity.available(host)) {
            LensActivity.sayUnavailable(style.context);
            return;
        }
        CancellationSignal stop = new CancellationSignal();
        sending = stop;
        busy(true);
        sender.send(photo, crop.crop(), stop, page -> {
            if (closed || stop.isCanceled() || sending != stop) return;
            sending = null;
            busy(false);
            if (page != null) {
                try {
                    Intent result;
                    if ("Google Lens".equals(engine)) {
                        result = new Intent(host, LensActivity.class).setData(Uri.parse(page.url()))
                                .putExtra("style", givenStyle)
                                .putStringArrayListExtra("cookies", new java.util.ArrayList<>(page.cookies()));
                    } else {
                        result = new Intent(Intent.ACTION_VIEW, Uri.parse(page.url())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    }
                    starter.start(result);
                    host.finish();
                    return;
                } catch (ActivityNotFoundException e) { /* Return to the crop and report the failure. */ }
            }
            failed();
        });
    }

    private void busy(boolean busy) {
        search.setEnabled(!busy);
        search.setAlpha(busy ? 0.35f : 1f);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (crop != null) crop.setEnabled(!busy);
        busyChanged.accept(busy);
    }

    /** Back only consumes an active send. */
    boolean back() {
        if (sending == null) return false;
        sending.cancel();
        sending = null;
        busy(false);
        return true;
    }

    private void failed() { Toast.makeText(style.context, R.string.photo_failed, Toast.LENGTH_SHORT).show(); }

    void save(Bundle state) {
        state.putString("photo", photo == null ? null : photo.toString());
        Crop box = crop == null ? restored : crop.crop();
        if (box != null) state.putIntArray("crop", new int[] {box.width, box.height, box.left, box.top, box.right, box.bottom});
    }

    void close() {
        closed = true;
        back();
        if (crop != null) crop.close();
    }

    /** Activity.startActivity and startActivityForResult; may throw ActivityNotFoundException. */
    public interface Starter {
        void start(Intent intent);
        void startForResult(Intent intent, int request);
    }

    public interface Sender {
        /** Answers once on main with the results page or null; never answers after cancellation. */
        void send(Uri photo, Crop crop, CancellationSignal stop, Consumer<Result> done);
    }

    /** Image/folder paths copied from Ganimede's Glyph.java (24-unit grid, 1.8-unit round stroke). */
    private static final class Glyph extends Drawable {
        private final boolean image;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Glyph(boolean image, int color) {
            this.image = image;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 40f, getBounds().height() / 40f);
            canvas.translate(7, 7);
            canvas.scale(26 / 24f, 26 / 24f);
            path.reset();
            if (image) {
                canvas.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 19.5f), 2.5f, 2.5f, paint);
                canvas.drawCircle(9, 9.5f, 1.8f, paint);
                path.moveTo(3.5f, 17);
                path.lineTo(9, 12.5f);
                path.lineTo(13, 16);
                path.lineTo(16, 13.5f);
                path.lineTo(20.5f, 17.5f);
            } else {
                path.moveTo(3.5f, 7);
                path.lineTo(3.5f, 18.5f);
                path.lineTo(20.5f, 18.5f);
                path.lineTo(20.5f, 8.5f);
                path.lineTo(12, 8.5f);
                path.lineTo(10, 5.5f);
                path.lineTo(5, 5.5f);
                path.close();
            }
            canvas.drawPath(path, paint);
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
