package com.connect_screen.extend.job;

import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.view.Display;
import android.view.Surface;

import com.connect_screen.extend.State;
import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;



public class CreateVirtualDisplay {

    public static volatile boolean isCreating;

    public static VirtualDisplay createVirtualDisplay(VirtualDisplayArgs args, Surface surface) {
        if (args == null) throw new IllegalArgumentException("缺少副屏参数");
        isCreating = true;
        try {
            VirtualDisplay display = com.connect_screen.shared.IndependentDisplay.create(
                    State.getContext(), ShizukuUtils.hasPermission() ? ServiceUtils.getDisplayManager() : null,
                    args.virtualDisplayName, args.width, args.height, args.dpi, args.refreshRate,
                    args.rotatesWithContent, surface);
            State.log("独立副屏已创建，ID " + display.getDisplay().getDisplayId());
            return display;
        } finally {
            isCreating = false;
        }
    }

}
