package com.connect_screen.shared;

/** Values from Display.STATE_*, not SurfaceControl's hardware power modes. */
public final class DisplayPolicy {
    private DisplayPolicy() {}

    public static int requestedState(boolean blank) {
        // STATE_UNKNOWN removes the override. STATE_ON would force the panel to stay on.
        return blank ? 1 : 0;
    }

    public static int independentFlags(int sdk, boolean rotate, boolean minimal) {
        int flags = 1 | (1 << 3); // PUBLIC, OWN_CONTENT_ONLY. Never mirror the phone on an empty desktop.
        if (rotate) flags |= 1 << 7;
        if (!minimal) {
            flags |= 1 << 6; // SUPPORTS_TOUCH
            if (sdk >= 33) {
                // A standalone display has no VirtualDevice. DEVICE_DISPLAY_GROUP is inappropriate.
                flags |= (1 << 10) | (1 << 11) | (1 << 13); // TRUSTED, OWN_DISPLAY_GROUP, no touch feedback
            }
        }
        return flags;
    }
}
