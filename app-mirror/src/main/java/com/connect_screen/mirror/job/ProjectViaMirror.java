package com.connect_screen.mirror.job;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Build;
import com.connect_screen.shared.WiredPresentation;
import android.hardware.display.VirtualDisplay;
import android.view.Surface;
import android.view.Display;
import android.view.DisplayHidden;
import android.view.IWindowManager;

import com.connect_screen.mirror.BridgeActivity;
import com.connect_screen.mirror.MirrorActivity;
import com.connect_screen.mirror.MirrorMainActivity;
import com.connect_screen.mirror.MirrorSettingsActivity;
import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.shizuku.ServiceUtils;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import dev.rikka.tools.refine.Refine;

public class ProjectViaMirror implements Job {
    private static final int TYPE_WIFI = 3;
    private final Display mirrorDisplay;
    private boolean mediaProjectionRequested;
    public ProjectViaMirror(Display mirrorDisplay) {
        this.mirrorDisplay = mirrorDisplay;
    }

    @Override
    public void start() throws YieldException {
        if (mirrorDisplay == null || !mirrorDisplay.isValid()) {
            State.log("目标显示器已失效，跳过镜像任务");
            return;
        }
        Context context = State.getContext();
        if (context == null) {
            return;
        }
        boolean singleAppMode = Pref.getSingleAppMode();
        boolean useTouchscreen = Pref.getUseTouchscreen();
        if (singleAppMode && Pref.getSelectedAppPackage().isEmpty()) {
            State.showErrorStatus("请先选择副屏应用");
            return;
        }
        int id = mirrorDisplay.getDisplayId();
        Intent target = new Intent(context, singleAppMode ? BridgeActivity.class : MirrorActivity.class);
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean canLaunch = com.connect_screen.shared.OutputRouting.canHost(context, mirrorDisplay, target);
        if (singleAppMode) {
            if (!ShizukuUtils.hasPermission() || (!useTouchscreen && canLaunch)) {
                if (canLaunch) launchDirect(context, mirrorDisplay);
                else State.showErrorStatus("该外屏需要 Shizuku 创建独立副屏，请先授权");
                return;
            }
            Point size = new Point();
            mirrorDisplay.getRealSize(size);
            if (size.x <= 0 || size.y <= 0) {
                State.showErrorStatus("无法读取外屏尺寸，请重新连接");
                return;
            }
            VirtualDisplayArgs args = new VirtualDisplayArgs("Mirror", size.x, size.y,
                    Math.round(mirrorDisplay.getRefreshRate()), Pref.getSingleAppDpi(), Pref.getAutoRotate());
            if (!canLaunch || Build.VERSION.SDK_INT >= 37) {
                present(context, args, canLaunch);
                return;
            }
            target.putExtra("outputDisplayId", id);
            target.putExtra("virtualDisplayArgs", args);
        } else {
            if (!canLaunch) {
                // Android 17 mirror-only outputs already receive the default display from the OS.
                MirrorDisplayMonitor.nativeMirror = true;
                State.log("使用系统原生镜像");
                CreateVirtualDisplay.powerOffScreen();
                return;
            }
            if (!requestMediaProjectionPermission()) return;
        }
        try {
            context.startActivity(target, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
        } catch (RuntimeException error) {
            if (singleAppMode) launchDirect(context, mirrorDisplay);
            else State.showErrorStatus("无法启动镜像，" + error.getMessage());
        }
    }

    private static WiredPresentation presentation;

    public static void dismissPresentation() {
        if (presentation != null) presentation.dismiss();
    }

    private void present(Context context, VirtualDisplayArgs args, boolean canLaunch) {
        if (presentation != null) return;
        State.log("外屏使用 Presentation 输出，" + args.width + " × " + args.height);
        WiredPresentation.Session session = new WiredPresentation.Session() {
            @Override public VirtualDisplay create(Surface surface) {
                return CreateVirtualDisplay.createVirtualDisplay(args, surface);
            }

            @Override public void onReady(VirtualDisplay display) {
                State.mirrorVirtualDisplay = display;
                int id = display.getDisplay().getDisplayId();
                if (!ServiceUtils.launchPackage(State.getContext(), Pref.getSelectedAppPackage(), id)) {
                    throw new IllegalStateException("所选应用无法在独立副屏运行");
                }
                State.refreshMainActivity();
                InputRouting.moveImeToExternal(id);
                CreateVirtualDisplay.powerOffScreen();
            }

            @Override public void onClosed(VirtualDisplay display) {
                presentation = null;
                if (State.mirrorVirtualDisplay == display) {
                    State.mirrorVirtualDisplay = null;
                    State.lastSingleAppDisplay = 0;
                    CreateVirtualDisplay.powerOnScreen();
                    State.refreshMainActivity();
                }
            }

            @Override public void onFailure(Throwable error) {
                State.log("副屏输出失败，" + error);
                if (canLaunch && mirrorDisplay.isValid()) launchDirect(context, mirrorDisplay);
                else State.showErrorStatus("无法创建副屏，" + error.getMessage());
            }

            @Override public void sendTouch(android.view.MotionEvent event) {
                ServiceUtils.getInputManager().injectInputEvent(event, 0);
            }
        };
        try {
            presentation = new WiredPresentation(context.getApplicationContext(), mirrorDisplay,
                    args.width, args.height, session);
            presentation.show();
        } catch (RuntimeException error) {
            dismissPresentation();
            session.onFailure(error);
        }
    }

    private boolean requestMediaProjectionPermission() throws YieldException {
        if (mirrorDisplay == null) {
            return false;
        }
        try {
            DisplayHidden hidden = Refine.unsafeCast(mirrorDisplay);
            if (hidden.getType() == TYPE_WIFI) {
                MirrorDisplayMonitor.nativeMirror = true;
                State.log("使用系统无线显示");
                CreateVirtualDisplay.powerOffScreen();
                return false;
            }
        } catch (RuntimeException | LinkageError error) {
            State.log("无法读取显示器类型，按有线屏处理");
        }
        if (State.mirrorVirtualDisplay != null) {
            return true;
        }
        if (State.getMediaProjection() != null) {
            State.log("MediaProjection 已经存在，跳过重复请求");
            return true;
        }
        if (mediaProjectionRequested) {
            State.log("因为未授予投屏权限，跳过任务");
            return false;
        }
        mediaProjectionRequested = true;
        MirrorMainActivity mirrorMainActivity = State.getCurrentActivity();
        if (mirrorMainActivity == null || mirrorMainActivity.isFinishing()
                || mirrorMainActivity.isDestroyed()) {
            mediaProjectionRequested = false;
            return false;
        }
        if (!mirrorMainActivity.requestScreenCapture()) return false;
        throw new YieldException("等待用户投屏授权");
    }

    public static boolean launchDirect(Context context, Display display) {
        if (display == null || !display.isValid() || display.getDisplayId() <= 0) return false;
        int id = display.getDisplayId();
        if (!ServiceUtils.launchPackage(context, Pref.getSelectedAppPackage(), id)) {
            State.showErrorStatus("无法在外屏启动应用，请重新选择应用或检查权限");
            return false;
        }
        State.refreshMainActivity();
        if (ShizukuUtils.hasPermission()) {
            try {
                IWindowManager wm = ServiceUtils.getWindowManager();
                if (wm != null) wm.setForcedDisplayDensityForUser(id, Pref.getSingleAppDpi(), 0);
                InputRouting.moveImeToExternal(id);
                InputRouting.bindAllExternalInputToDisplay(id);
            } catch (Exception | LinkageError error) {
                State.log("副屏已启动，显示或输入设置未生效，" + error.getMessage());
            }
        }
        CreateVirtualDisplay.powerOffScreen();
        return true;
    }
}
