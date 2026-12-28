package com.connect_screen.shared;

import org.junit.Test;
import static org.junit.Assert.*;

public class DisplayPolicyTest {
    @Test public void android17OffAndResetAreNotSurfaceModes() {
        assertEquals(1, DisplayPolicy.requestedState(true));
        assertEquals(0, DisplayPolicy.requestedState(false));
    }

    @Test public void independentOutputNeverMirrorsAnEmptyDisplay() {
        for (int sdk : new int[]{26, 28, 30, 33, 34, 35, 36, 37}) {
            for (boolean minimal : new boolean[]{true, false}) {
                int flags = DisplayPolicy.independentFlags(sdk, false, minimal);
                assertEquals(1 | 8, flags & (1 | 8));
                assertEquals(0, flags & (16 | 128 | 32768));
                assertEquals(flags | 128, DisplayPolicy.independentFlags(sdk, true, minimal));
            }
        }
    }

    @Test public void reducedFlagsDoNotRequireTrustedDisplayPermissions() {
        assertEquals(9, DisplayPolicy.independentFlags(37, false, true));
        assertEquals(0, DisplayPolicy.independentFlags(30, false, false) & 3072);
        assertEquals(3072, DisplayPolicy.independentFlags(37, false, false) & 3072);
    }
}
