package com.connect_screen.mirror.job;

import android.content.Context;
import android.content.Intent;
import com.connect_screen.mirror.FloatingButtonService;
import com.connect_screen.mirror.MirrorMainActivity;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.WiredDisplayService;

/** Finish owned resources without disrupting Android-managed accessibility services. */
public final class ExitAll {
    private ExitAll() {}

    public static void execute(Context context, boolean restartDisplayLink) {
        if (context == null) return;
        MirrorDisplayMonitor.endSession();
        CreateVirtualDisplay.restoreAspectRatio();
        if (State.displaylinkDeviceName != null) MirrorDisplaylinkMonitor.disconnect();
        context.stopService(new Intent(context, FloatingButtonService.class));
        if (restartDisplayLink) {
            // Enumerate the already attached USB device with the new projection mode.
            MirrorDisplaylinkMonitor.init(context);
            return;
        }
        MirrorDisplayMonitor.release();
        MirrorDisplaylinkMonitor.release(context);
        context.stopService(new Intent(context, WiredDisplayService.class));
        MirrorMainActivity main = State.getCurrentActivity();
        if (main != null) main.finishAndRemoveTask();
    }
}
