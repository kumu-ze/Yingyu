package com.connect_screen.mirror.job;

import org.junit.Test;
import static org.junit.Assert.*;

public class AutoSleepTest {
    @Test public void timeoutAndServiceArrivalCannotBothBlank() {
        AutoSleep sleep = new AutoSleep();
        long request = sleep.schedule(7);
        assertTrue(sleep.pending());
        assertTrue(sleep.consume(sleep.ticket(), 7, true));
        assertFalse(sleep.consume(request, 7, true));
        assertFalse(sleep.pending());
    }

    @Test public void disconnectOrManualWakeCancelsEvenIfDisplayIdIsReused() {
        AutoSleep sleep = new AutoSleep();
        long old = sleep.schedule(6);
        sleep.cancel();
        assertFalse(sleep.consume(old, 6, true));
        long next = sleep.schedule(6);
        assertFalse(sleep.consume(old, 6, true));
        assertTrue(sleep.consume(next, 6, true));
    }

    @Test public void neverBlankAfterChangingTargetOrDisablingAutoSleep() {
        AutoSleep sleep = new AutoSleep();
        assertFalse(sleep.consume(sleep.schedule(5), 1, true));
        assertFalse(sleep.consume(sleep.schedule(5), 5, false));
        assertFalse(sleep.consume(sleep.schedule(0), 0, true));
        assertFalse(sleep.consume(sleep.schedule(-1), -1, true));
    }
}
