package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The app library's page: names 39 high, rows 118, about 400 in view. 14 apps on Home (3 rows), 4 more (1 row). */
public class LibraryScrollTest {
    private static final int[] TOPS = AppLibraryDialog.tops(14, 18, 6, 39, 118);

    private static int to(int app, int now) {
        return AppLibraryDialog.top(TOPS, AppLibraryDialog.line(app, 14, 6), now, 400);
    }

    @Test public void linesAreNamesAndRows() {
        assertArrayEquals(new int[]{0, 39, 157, 275, 393, 432, 550}, TOPS);
        assertArrayEquals(new int[]{0, 39, 157}, AppLibraryDialog.tops(0, 4, 6, 39, 118));
        assertArrayEquals(new int[]{0, 39, 157}, AppLibraryDialog.tops(4, 4, 6, 39, 118));
        assertEquals(1, AppLibraryDialog.line(5, 14, 6));
        assertEquals(3, AppLibraryDialog.line(13, 14, 6));
        assertEquals(5, AppLibraryDialog.line(14, 14, 6));
        assertEquals(1, AppLibraryDialog.line(3, 0, 6));
    }

    @Test public void whatFitsDoesNotScroll() {
        assertEquals(0, to(0, 0));
        assertEquals(0, to(13, 0));
        assertEquals(157, to(12, 157));
    }

    @Test public void downStopsAtTheTopOfALine() {
        assertEquals(157, to(14, 0));
    }

    @Test public void upBringsTheNameOfTheSectionAlong() {
        assertEquals(0, to(2, 157));
        assertEquals(157, to(7, 275));
        assertEquals(393, AppLibraryDialog.top(TOPS, 5, 432, 400));
    }

    @Test public void aRowTallerThanThePageStillStartsAtItsTop() {
        assertEquals(157, AppLibraryDialog.top(TOPS, 2, 0, 100));
    }
}
