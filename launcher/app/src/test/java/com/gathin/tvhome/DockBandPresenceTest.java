package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The dock's band, 140 high, while the grid scrolls it off its upper edge at 0. */
public class DockBandPresenceTest {
    @Test public void fullyInViewItIsWhole() {
        assertEquals(1f, DockDecoration.presence(4, 144), 0f);
        assertEquals(1f, DockDecoration.presence(-10, 130), 0f);
    }

    @Test public void aStripAtTheEdgeIsNotDrawn() {
        assertEquals(0f, DockDecoration.presence(-128, 12), 0f);
        assertEquals(0f, DockDecoration.presence(-150, -10), 0f);
    }

    @Test public void inBetweenItFades() {
        float half = DockDecoration.presence(-70, 70);
        assertTrue(half > 0f && half < 1f);
    }
}
