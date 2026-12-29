package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The clock screensaver's spot: always on screen, always close to the middle, never quite still. */
public class ClockSpotTest {

    @Test
    public void middlePickIsTheMiddle() {
        assertEquals(485f, ClockScene.spot(970, 0.5f), 0.01f);
    }

    @Test
    public void staysNearTheMiddleAndOnScreen() {
        for (int i = 0; i <= 100; i++) {
            float at = ClockScene.spot(970, i / 100f);
            assertTrue(at >= 970 * 0.42f - 0.01f && at <= 970 * 0.58f + 0.01f);
        }
        assertTrue(ClockScene.spot(970, 0f) < ClockScene.spot(970, 1f));
    }

    @Test
    public void aClockWiderThanTheScreenStartsAtTheEdge() {
        assertEquals(0f, ClockScene.spot(-40, 0.9f), 0f);
    }
}
