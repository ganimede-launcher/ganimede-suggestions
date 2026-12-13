package org.ganimede.suggestions.core;

/**
 * The crop rectangle, in the pixels of the photo as shown (orientation applied, full size): its math, without Android.
 * Edges are exclusive on the right and bottom, like android.graphics.Rect.
 */
public final class Crop {
    public static final int TOP_LEFT = 0, TOP_RIGHT = 1, BOTTOM_LEFT = 2, BOTTOM_RIGHT = 3;

    /** The photo as shown. */
    public final int width, height;
    /** The rectangle inside it. */
    public final int left, top, right, bottom;

    private Crop(int width, int height, int left, int top, int right, int bottom) {
        this.width = width;
        this.height = height;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    /** A rectangle already known (the saved state). */
    public static Crop of(int width, int height, int left, int top, int right, int bottom) {
        if (width <= 0 || height <= 0 || left < 0 || top < 0 || right > width || bottom > height
                || right <= left || bottom <= top) throw new IllegalArgumentException("invalid crop");
        return new Crop(width, height, left, top, right, bottom);
    }

    /** The whole photo: the first rectangle. */
    public static Crop whole(int width, int height) {
        return of(width, height, 0, 0, width, height);
    }

    /** {@code corner} dragged to ({@code x}, {@code y}): kept inside the photo, each side at least {@code min} long. */
    public Crop corner(int corner, int x, int y, int min) {
        int l = left, t = top, r = right, b = bottom;
        if (corner < TOP_LEFT || corner > BOTTOM_RIGHT) throw new IllegalArgumentException("invalid corner");
        int minX = Math.min(width, Math.max(1, min)), minY = Math.min(height, Math.max(1, min));
        if (corner == TOP_LEFT || corner == BOTTOM_LEFT) l = clamp(x, 0, Math.max(0, right - minX));
        else r = clamp(x, Math.min(width, left + minX), width);
        if (corner == TOP_LEFT || corner == TOP_RIGHT) t = clamp(y, 0, Math.max(0, bottom - minY));
        else b = clamp(y, Math.min(height, top + minY), height);
        return of(width, height, l, t, r, b);
    }

    /** The point ({@code x}, {@code y}) of a view {@code viewWidth}×{@code viewHeight} showing the whole photo centred, in the photo's pixels. */
    public static float[] fromView(float x, float y, int viewWidth, int viewHeight, int width, int height) {
        float scale = Math.min(viewWidth / (float) width, viewHeight / (float) height);
        return new float[] {(x - (viewWidth - width * scale) / 2) / scale,
                (y - (viewHeight - height * scale) / 2) / scale};
    }

    /** This rectangle in the pixels of the file, whose EXIF {@code orientation} (0-8, 0 and 1 as stored) turned it into the shown photo. */
    public Crop inFile(int orientation) {
        return switch (orientation) {
            case 2 -> of(width, height, width - right, top, width - left, bottom);
            case 3 -> of(width, height, width - right, height - bottom, width - left, height - top);
            case 4 -> of(width, height, left, height - bottom, right, height - top);
            case 5 -> of(height, width, top, left, bottom, right);
            case 6 -> of(height, width, top, width - right, bottom, width - left);
            case 7 -> of(height, width, height - bottom, width - right, height - top, width - left);
            case 8 -> of(height, width, height - bottom, left, height - top, right);
            default -> this;
        };
    }

    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
}
