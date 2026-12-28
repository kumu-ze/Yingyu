package com.connect_screen.mirror.job;

import android.app.ActivityOptions;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.view.Display;
import android.view.IWindowManager;
import android.view.Surface;

import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.PureBlackActivity;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.TouchpadActivity;
import com.connect_screen.mirror.shizuku.ServiceUtils;
import com.connect_screen.mirror.shizuku.ShizukuUtils;
import com.connect_screen.mirror.shizuku.SurfaceControl;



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

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AutoSleep AUTO = new AutoSleep();

    private static int activeTarget() {
        int target = State.lastSingleAppDisplay;
        if (target <= 0) target = State.getMirrorVirtualDisplayId();
        if (target <= 0) target = State.getDisplaylinkVirtualDisplayId();
        if (target <= 0 && MirrorDisplayMonitor.nativeMirror) {
            Display output = MirrorDisplayMonitor.output();
            if (output != null) target = output.getDisplayId();
        }
        Context context = State.getContext();
        if (context == null || target <= 0) return -1;
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        Display display = dm == null ? null : dm.getDisplay(target);
        return display != null && display.isValid() ? target : -1;
    }

    public static void powerOffScreen() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(CreateVirtualDisplay::powerOffScreen);
            return;
        }
        int target = activeTarget();
        if (target <= 0 || !Pref.getAutoScreenOff()) return;
        long request = AUTO.schedule(target);
        if (State.userService == null && ShizukuUtils.hasPermission()
                && !(State.lastSingleAppDisplay > 0 && Pref.getUseBlackImage())) {
            State.bindUserService();
            MAIN.postDelayed(() -> finishAutoSleep(request), 1800);
        } else {
            finishAutoSleep(request);
        }
    }

    public static void onPowerServiceReady() {
        MAIN.post(() -> {
            if (AUTO.pending()) finishAutoSleep(AUTO.ticket());
        });
    }

    private static void finishAutoSleep(long request) {
        if (AUTO.consume(request, activeTarget(), Pref.getAutoScreenOff())) {
            doPowerOffScreen(State.getContext());
        }
    }

    public static void doPowerOffScreen(Context context) {
        AUTO.cancel();
        if (context == null || activeTarget() <= 0) {
            State.log("外屏不可用，保留主屏画面");
            return;
        }
        if (State.floatingButtonService != null) {
            State.floatingButtonService.resetButtonVisibility();
        }
        boolean independent = State.lastSingleAppDisplay > 0;
        boolean blank = false;
        if (State.userService != null && !(independent && Pref.getUseBlackImage())) {
            try {
                blank = State.userService.blankInternalDisplay(CLIENT);
            } catch (RemoteException | RuntimeException e) {
                State.log("系统息屏失败，" + e.getMessage());
            }
        }
        if (blank) {
            State.log("内屏已息屏，按音量键恢复");
        } else if (independent) {
            State.log("使用低亮度黑屏，轻触主屏恢复");
            startPureBlackActivity(context);
        } else {
            String hint = "镜像时需要 Shizuku 息屏，已保留主屏画面";
            State.log(hint);
            new Handler(Looper.getMainLooper()).post(() ->
                    android.widget.Toast.makeText(context, hint, android.widget.Toast.LENGTH_SHORT).show());
        }
        if (independent) {
            TouchpadActivity.setFocus(ShizukuUtils.hasPermission() ? ServiceUtils.getInputManager() : null,
                    State.lastSingleAppDisplay);
        }
    }

    private static final android.os.IBinder CLIENT = new android.os.Binder();

    public static boolean wakeOnVolumeKey(int key) {
        if (key != android.view.KeyEvent.KEYCODE_VOLUME_UP && key != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        try {
            if (State.userService == null || !State.userService.isPanelBlank()) return false;
            powerOnScreen();
            return true;
        } catch (RemoteException | RuntimeException failure) {
            State.log("唤醒主屏失败，" + failure.getMessage());
            return false;
        }
    }

    public static void powerOnScreen() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(CreateVirtualDisplay::powerOnScreen);
            return;
        }
        AUTO.cancel();
        Activity black = State.isInPureBlackActivity;
        if (black != null && !black.isFinishing()) black.runOnUiThread(black::finish);
        if (State.userService != null) {
            try {
                if (!State.userService.setScreenPower(SurfaceControl.POWER_MODE_NORMAL)) {
                    State.log("系统拒绝恢复主屏，请重试");
                }
            } catch (RemoteException | RuntimeException e) {
                State.log("恢复主屏失败，" + e.getMessage());
            }
        }
        if (State.floatingButtonService != null) State.floatingButtonService.resetButtonVisibility();
    }

    // Restore only a size that this projection actually applied. A user may already
    // have a custom display size, or change it while a session is running.
    private static Point originalSize;
    private static Point projectedSize;
    private static boolean wasDefaultSize;

    public static synchronized void changeAspectRatio(int width, int height) {
        if (width <= 0 || height <= 0 || !ShizukuUtils.hasPermission()
                || !Pref.getAutoMatchAspectRatio() || projectedSize != null) return;
        try {
            IWindowManager wm = ServiceUtils.getWindowManager();
            if (wm == null) return;
            Point initial = new Point();
            Point current = new Point();
            wm.getInitialDisplaySize(Display.DEFAULT_DISPLAY, initial);
            wm.getBaseDisplaySize(Display.DEFAULT_DISPLAY, current);
            int shortSide = Math.min(current.x, current.y);
            if (shortSide <= 0 || initial.x <= 0 || initial.y <= 0) return;
            int longSide = Math.round(shortSide * ((float) Math.max(width, height) / Math.min(width, height)));
            if (longSide < 1600) return;
            Point wanted = current.x > current.y ? new Point(longSide, shortSide) : new Point(shortSide, longSide);
            if (current.equals(wanted)) return;
            wm.setForcedDisplaySize(Display.DEFAULT_DISPLAY, wanted.x, wanted.y);
            originalSize = current;
            wasDefaultSize = current.equals(initial);
            projectedSize = wanted;
        } catch (RuntimeException | LinkageError error) {
            State.log("设置自动匹配比例失败，" + error.getMessage());
        }
    }

    public static synchronized void restoreAspectRatio() {
        if (projectedSize == null || !ShizukuUtils.hasPermission()) return;
        try {
            IWindowManager wm = ServiceUtils.getWindowManager();
            if (wm == null) return;
            Point current = new Point();
            wm.getBaseDisplaySize(Display.DEFAULT_DISPLAY, current);
            if (projectedSize.equals(current)) {
                if (wasDefaultSize) wm.clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
                else wm.setForcedDisplaySize(Display.DEFAULT_DISPLAY, originalSize.x, originalSize.y);
            }
            projectedSize = null;
            originalSize = null;
        } catch (RuntimeException | LinkageError error) {
            State.log("恢复屏幕比例失败，" + error.getMessage());
        }
    }

    private static void startPureBlackActivity(Context context) {
        try {
            Intent intent = new Intent(context, PureBlackActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY);
            context.startActivity(intent, options.toBundle());
        } catch (RuntimeException exception) {
            State.log("启动纯黑屏失败: " + exception.getMessage());
        }
    }
}
