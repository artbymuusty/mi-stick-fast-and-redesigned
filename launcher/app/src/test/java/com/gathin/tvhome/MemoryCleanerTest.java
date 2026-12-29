package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MemoryCleanerTest {
    private static final long STICK = 2_059_694_080L;   // 2 GB

    @Test public void asksForThreeEighthsAtMost() {
        assertEquals(23, MemoryCleaner.steps(STICK));
        assertEquals(11, MemoryCleaner.steps(1_000_000_000L));
    }

    @Test public void stopsBeforeWhatIsInUseIsAtRisk() {
        assertFalse(MemoryCleaner.low(260L << 20, STICK));
        assertTrue(MemoryCleaner.low(180L << 20, STICK));
    }

    @Test public void theProfilePageOfTheStockHomeCountsAsIt() {
        assertTrue(StockHomeWatch.isProfileChooser(
                "com.google.android.apps.tv.launcherx.profile.chooser.ProfileChooserActivity"));
        assertFalse(StockHomeWatch.isProfileChooser("com.google.android.apps.tv.launcherx.LauncherDeepLink"));
    }

    @Test public void givesUpWhenTheFirmwareInsistsOnItsOwnHome() {
        assertTrue(StockHomeWatch.mayReturn(StockHomeWatch.MOST));
        assertFalse(StockHomeWatch.mayReturn(StockHomeWatch.MOST + 1));
    }
}
