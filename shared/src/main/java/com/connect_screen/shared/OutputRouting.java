package com.connect_screen.shared;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.Display;

/** A display can be present and visible but be restricted to presentations. */
public final class OutputRouting {
    private OutputRouting() {}

    public static boolean canHost(Context context, Display display, Intent activity) {
        if (display == null || !display.isValid()) return false;
        if (Build.VERSION.SDK_INT < 29) return true;
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            return manager != null && manager.isActivityStartAllowedOnDisplay(
                    context, display.getDisplayId(), activity);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
