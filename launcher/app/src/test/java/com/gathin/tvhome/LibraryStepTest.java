package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import android.view.KeyEvent;

import org.junit.Test;

/** Where the arrows go in the app library: 8 apps not on Home (rows of 6 and 2), then 13 on Home. */
public class LibraryStepTest {
    private static int from(int app, int key) {
        return AppLibraryDialog.step(app, key, 8, 21, 6);
    }

    @Test public void rowsDoNotWrap() {
        assertEquals(1, from(0, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(-1, from(5, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(-1, from(6, KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(-1, from(7, KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    @Test public void downGoesToTheShorterRowAndOnToTheNextSection() {
        assertEquals(6, from(0, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(7, from(4, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(9, from(7, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(20, from(17, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(-1, from(20, KeyEvent.KEYCODE_DPAD_DOWN));
    }

    @Test public void upComesBackThroughTheSections() {
        assertEquals(-1, from(3, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(1, from(7, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(7, from(12, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(6, from(8, KeyEvent.KEYCODE_DPAD_UP));
    }

    @Test public void oneSectionAlone() {
        assertEquals(-1, AppLibraryDialog.step(2, KeyEvent.KEYCODE_DPAD_UP, 0, 13, 6));
        assertEquals(-1, AppLibraryDialog.step(2, KeyEvent.KEYCODE_DPAD_DOWN, 4, 4, 6));
    }
}
