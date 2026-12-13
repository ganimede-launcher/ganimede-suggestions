package org.ganimede.suggestions.core;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

/**
 * Crop: the crop rectangle's math (v8.md «Ritaglio»): the first rectangle, the edges, the minimum side, from the view to the
 * shown photo, from the shown photo to the file in the eight EXIF orientations. Expected values worked out by hand.
 */
public class CropTest {
    /** width, height, left, top, right, bottom. */
    private static int[] of(Crop c) {
        return new int[] {c.width, c.height, c.left, c.top, c.right, c.bottom};
    }

    @Test
    public void theFirstRectangleIsTheWholePhoto() {
        assertArrayEquals(new int[] {4000, 3000, 0, 0, 4000, 3000}, of(Crop.whole(4000, 3000)));
    }

    @Test
    public void ofKeepsWhatItIsGiven() {
        assertArrayEquals(new int[] {400, 300, 10, 20, 110, 70}, of(Crop.of(400, 300, 10, 20, 110, 70)));
    }

    @Test
    public void eachCornerMovesItsOwnTwoSides() {
        Crop whole = Crop.whole(4000, 3000);
        assertArrayEquals(new int[] {4000, 3000, 700, 500, 4000, 3000}, of(whole.corner(Crop.TOP_LEFT, 700, 500, 100)));
        assertArrayEquals(new int[] {4000, 3000, 0, 500, 3000, 3000}, of(whole.corner(Crop.TOP_RIGHT, 3000, 500, 100)));
        assertArrayEquals(new int[] {4000, 3000, 700, 0, 4000, 2500}, of(whole.corner(Crop.BOTTOM_LEFT, 700, 2500, 100)));
        assertArrayEquals(new int[] {4000, 3000, 0, 0, 3000, 2000}, of(whole.corner(Crop.BOTTOM_RIGHT, 3000, 2000, 100)));
    }

    @Test
    public void aCornerDraggedOutStopsAtTheEdge() {
        Crop inner = Crop.of(4000, 3000, 1000, 1000, 3000, 2000);
        assertArrayEquals("past the bottom right", new int[] {4000, 3000, 1000, 1000, 4000, 3000},
                of(inner.corner(Crop.BOTTOM_RIGHT, 5000, 3500, 100)));
        assertArrayEquals("past the top left", new int[] {4000, 3000, 0, 0, 3000, 2000},
                of(inner.corner(Crop.TOP_LEFT, -40, -10, 100)));
    }

    @Test
    public void noSideGoesUnderTheMinimum() {
        assertArrayEquals("the top left dragged onto the bottom right corner", new int[] {4000, 3000, 3800, 2800, 4000, 3000},
                of(Crop.whole(4000, 3000).corner(Crop.TOP_LEFT, 3950, 2990, 200)));
        assertArrayEquals("the bottom right dragged past the top left", new int[] {4000, 3000, 1000, 1000, 1200, 1200},
                of(Crop.of(4000, 3000, 1000, 1000, 2000, 2000).corner(Crop.BOTTOM_RIGHT, 500, 500, 200)));
    }

    @Test
    public void aViewPointOfAPhotoWiderThanTheView() {
        // 4000×1000 in 300×400: scale 300/4000 = 0.075, drawn 300×75 from y = (400 - 75) / 2 = 162.5
        assertArrayEquals(new float[] {400, 100}, Crop.fromView(30, 170, 300, 400, 4000, 1000), 0.01f);
    }

    @Test
    public void aViewPointOfAPhotoTallerThanTheView() {
        // 1000×4000 in 300×400: scale 400/4000 = 0.1, drawn 100×400 from x = (300 - 100) / 2 = 100
        assertArrayEquals(new float[] {300, 400}, Crop.fromView(130, 40, 300, 400, 1000, 4000), 0.01f);
    }

    // inFile: a file of 400×300; shown 400×300 for orientations 0-4, 300×400 for 5-8; the same rectangle (10, 20)-(110, 70)

    private static int[] inFile(int shownWidth, int shownHeight, int orientation) {
        return of(Crop.of(shownWidth, shownHeight, 10, 20, 110, 70).inFile(orientation));
    }

    @Test
    public void undefinedAndNormalAreAsStored() {
        assertArrayEquals("0, no orientation tag", new int[] {400, 300, 10, 20, 110, 70}, inFile(400, 300, 0));
        assertArrayEquals("1, normal", new int[] {400, 300, 10, 20, 110, 70}, inFile(400, 300, 1));
    }

    @Test
    public void flipHorizontal() { // 2: x' = 400 - x
        assertArrayEquals(new int[] {400, 300, 290, 20, 390, 70}, inFile(400, 300, 2));
    }

    @Test
    public void rotate180() { // 3: x' = 400 - x, y' = 300 - y
        assertArrayEquals(new int[] {400, 300, 290, 230, 390, 280}, inFile(400, 300, 3));
    }

    @Test
    public void flipVertical() { // 4: y' = 300 - y
        assertArrayEquals(new int[] {400, 300, 10, 230, 110, 280}, inFile(400, 300, 4));
    }

    @Test
    public void transpose() { // 5: file (x, y) is shown at (y, x)
        assertArrayEquals(new int[] {400, 300, 20, 10, 70, 110}, inFile(300, 400, 5));
    }

    @Test
    public void rotate90() { // 6: file (x, y) is shown at (300 - y, x)
        assertArrayEquals(new int[] {400, 300, 20, 190, 70, 290}, inFile(300, 400, 6));
    }

    @Test
    public void transverse() { // 7: file (x, y) is shown at (300 - y, 400 - x)
        assertArrayEquals(new int[] {400, 300, 330, 190, 380, 290}, inFile(300, 400, 7));
    }

    @Test
    public void rotate270() { // 8: file (x, y) is shown at (y, 400 - x)
        assertArrayEquals(new int[] {400, 300, 330, 10, 380, 110}, inFile(300, 400, 8));
    }
}
