package com.gathin.tvhome;

import static com.gathin.tvhome.SettingsFocus.SECTIONS;
import static com.gathin.tvhome.SettingsFocus.after;
import static com.gathin.tvhome.SettingsFocus.next;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class SettingsFocusTest {
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN,
            LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;

    @Test
    public void cardsStandSideBySide() {
        assertEquals(1, next(RIGHT, 0, 3, 8, 0));
        assertEquals(2, next(RIGHT, 2, 3, 8, 0));
        assertEquals(1, next(LEFT, 2, 3, 8, 0));
        assertEquals(SECTIONS, next(LEFT, 0, 3, 8, 0));
        assertEquals(1, next(UP, 1, 3, 8, 0));
    }

    @Test
    public void rowsStandUnderThem() {
        assertEquals(3, next(DOWN, 1, 3, 8, 0));
        assertEquals(1, next(UP, 3, 3, 8, 1));
        assertEquals(3, next(UP, 4, 3, 8, 1));
        assertEquals(7, next(DOWN, 7, 3, 8, 0));
        assertEquals(5, next(RIGHT, 5, 3, 8, 0));
        assertEquals(SECTIONS, next(LEFT, 5, 3, 8, 0));
    }

    @Test
    public void sectionsWithOnlyOneKind() {
        assertEquals(0, next(UP, 0, 0, 3, 0));
        assertEquals(1, next(DOWN, 0, 0, 3, 0));
        assertEquals(1, next(DOWN, 1, 2, 2, 0));
        assertEquals(1, next(UP, 2, 2, 5, 9));
    }

    @Test
    public void everyStopIsReached() {
        for (int cards = 0; cards <= 3; cards++) {
            for (int rows = 0; rows <= 14; rows++) {
                int count = cards + rows;
                if (count == 0) continue;
                Set<Integer> seen = new HashSet<>();
                int at = 0;
                for (int i = 0; i < 20; i++) {
                    seen.add(at);
                    at = next(RIGHT, at, cards, count, 0);
                }
                for (int i = 0; i < 20; i++) {
                    seen.add(at);
                    at = next(DOWN, at, cards, count, 0);
                    assertTrue(at >= 0 && at < count);
                }
                assertEquals(count, seen.size());
            }
        }
    }

    @Test
    public void okGoesRoundTheChoices() {
        Integer[] columns = {4, 5, 6, 7};
        assertEquals(Integer.valueOf(5), after(columns, 4));
        assertEquals(Integer.valueOf(4), after(columns, 7));
        assertEquals(Integer.valueOf(4), after(columns, 9));
    }
}
