package com.connect_screen.shared;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;

/** A control page must not keep showing stale frames or input after an unplug. */
public final class ControlTarget implements DisplayManager.DisplayListener {
    private final Activity host;
    private final DisplayManager manager;
    private final int id;

    public ControlTarget(Activity host, int id) {
        this.host = host;
        this.id = id;
        manager = host.getSystemService(DisplayManager.class);
        manager.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
        if (id < 0 || manager.getDisplay(id) == null) host.finish();
    }

    public void close() { manager.unregisterDisplayListener(this); }
    @Override public void onDisplayChanged(int displayId) {}
    @Override public void onDisplayAdded(int displayId) {}
    @Override public void onDisplayRemoved(int displayId) {
        if (id == displayId && !host.isFinishing()) host.finish();
    }
}
