package org.ganimede.suggestions;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.ganimede.suggestions.core.Crop;

/** A fitted photo and four draggable corners; the full photo is the accessible initial selection. */
public final class CropView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF photoBounds = new RectF(), box = new RectF();
    private Bitmap bitmap;
    private Crop crop;
    private int accent, dragging = -1;

    public CropView(Context context) {
        super(context);
        setId(R.id.photo_crop);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void photo(CleanPhoto.Preview photo, Crop saved, int accent) {
        bitmap = photo.bitmap();
        crop = saved != null && saved.width == photo.width() && saved.height == photo.height()
                ? saved : Crop.whole(photo.width(), photo.height());
        this.accent = accent;
        requestLayout();
        invalidate();
    }

    /** The rectangle in full-size, oriented photo pixels. */
    public Crop crop() { return crop; }

    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float scale() { return Math.min(getWidth() / (float) crop.width, getHeight() / (float) crop.height); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = crop == null ? 0 : Math.round(width * (float) crop.height / crop.width);
        setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(height, heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null) return;
        float scale = scale();
        float x = (getWidth() - crop.width * scale) / 2, y = (getHeight() - crop.height * scale) / 2;
        photoBounds.set(x, y, x + crop.width * scale, y + crop.height * scale);
        box.set(x + crop.left * scale, y + crop.top * scale, x + crop.right * scale, y + crop.bottom * scale);
        clip.reset();
        clip.addRoundRect(photoBounds, dp(24), dp(24), Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        canvas.drawBitmap(bitmap, null, photoBounds, paint);
        paint.setColor(0x80000000);
        canvas.drawRect(photoBounds.left, photoBounds.top, photoBounds.right, box.top, paint);
        canvas.drawRect(photoBounds.left, box.bottom, photoBounds.right, photoBounds.bottom, paint);
        canvas.drawRect(photoBounds.left, box.top, box.left, box.bottom, paint);
        canvas.drawRect(box.right, box.top, photoBounds.right, box.bottom, paint);
        paint.setColor(accent);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        canvas.drawRect(box, paint);
        paint.setStrokeWidth(dp(4));
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int corner = 0; corner < 4; corner++) {
            boolean left = corner % 2 == 0, top = corner < 2;
            float cx = left ? box.left : box.right, cy = top ? box.top : box.bottom;
            canvas.drawLine(cx, cy, cx + (left ? dp(24) : -dp(24)), cy, paint);
            canvas.drawLine(cx, cy, cx, cy + (top ? dp(24) : -dp(24)), paint);
        }
        canvas.restoreToCount(save);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || crop == null) return false;
        float[] point = Crop.fromView(event.getX(), event.getY(), getWidth(), getHeight(), crop.width, crop.height);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float nearest = Float.MAX_VALUE;
                for (int corner = 0; corner < 4; corner++) {
                    float dx = (point[0] - (corner % 2 == 0 ? crop.left : crop.right)) * scale();
                    float dy = (point[1] - (corner < 2 ? crop.top : crop.bottom)) * scale();
                    float distance = dx * dx + dy * dy;
                    // Shift the 48dp target inside the view when a corner is at its edge.
                    float left = Math.max(0, Math.min(event.getX() - dx - dp(24), getWidth() - dp(48)));
                    float top = Math.max(0, Math.min(event.getY() - dy - dp(24), getHeight() - dp(48)));
                    if (event.getX() >= left && event.getX() <= left + dp(48)
                            && event.getY() >= top && event.getY() <= top + dp(48) && distance < nearest) {
                        dragging = corner;
                        nearest = distance;
                    }
                }
                if (dragging == -1) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging == -1) return false;
                crop = crop.corner(dragging, Math.round(point[0]), Math.round(point[1]), (int) Math.ceil(dp(48) / scale()));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging == -1) return false;
                dragging = -1;
                getParent().requestDisallowInterceptTouchEvent(false);
                if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                return true;
            default:
                return dragging != -1;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    void close() {
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
    }
}
