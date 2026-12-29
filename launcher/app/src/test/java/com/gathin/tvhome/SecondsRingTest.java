package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The seconds ring: one mark more each second, all dim again when the minute turns. */
public class SecondsRingTest {

    private static int count(int second, int like) {
        int n = 0;
        for (int mark = 0; mark < 60; mark++) if (SecondsRing.color(mark, second) == like) n++;
        return n;
    }

    @Test
    public void oneMoreMarkIsLitEachSecond() {
        int dim = SecondsRing.color(59, 0), lit = SecondsRing.color(0, 59), now = SecondsRing.color(0, 0);
        assertNotEquals(dim, lit);
        assertNotEquals(now, lit);
        for (int s = 0; s < 60; s++) {
            assertEquals(1, count(s, now));
            assertEquals(s, count(s, lit));
            assertEquals(59 - s, count(s, dim));
        }
    }

    @Test
    public void theNextTickLandsJustAfterTheSecond() {
        for (long now : new long[]{0, 1, 499, 994, 999, 1_798_582_081_955L}) {
            long at = now + SecondsRing.untilNext(now);
            assertEquals(now / 1000 + 1, at / 1000);
            assertTrue(at % 1000 < 50);
        }
    }
}
