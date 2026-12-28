package com.connect_screen.mirror;

import android.os.Build;
import android.view.InputDevice;

/** Keeps external-device detection available before the API became public. */
public final class InputDeviceCompat {
    private InputDeviceCompat() {}

    public static boolean isExternal(InputDevice device) {
        if (device == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return device.isExternal();
        try {
            return Boolean.TRUE.equals(InputDevice.class.getMethod("isExternal").invoke(device));
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return false; // Do not reroute an unidentified internal input device.
        }
    }
}
