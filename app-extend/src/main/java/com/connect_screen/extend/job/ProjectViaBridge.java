package com.connect_screen.extend.job;

import android.app.ActivityOptions;
import android.app.Activity;
import android.hardware.display.VirtualDisplay;
import com.connect_screen.shared.WiredPresentation;
import com.connect_screen.extend.BreadcrumbManager;
import com.connect_screen.extend.DisplayDetailFragment;
import com.connect_screen.extend.shizuku.ServiceUtils;
import android.content.Context;
import android.content.Intent;
import android.view.Display;

import com.connect_screen.extend.BridgeActivity;
import com.connect_screen.extend.MainActivity;
import com.connect_screen.extend.State;
import com.connect_screen.extend.shizuku.ShizukuUtils;


public class ProjectViaBridge implements Job {
    private final AcquireShizuku acquireShizuku = new AcquireShizuku();
    private final Display bridgeDisplay;
    private final VirtualDisplayArgs virtualDisplayArgs;
    private final String packageName;

    public ProjectViaBridge(Display bridgeDisplay, VirtualDisplayArgs virtualDisplayArgs) {
        this(bridgeDisplay, virtualDisplayArgs, null);
    }

    private ProjectViaBridge(Display bridgeDisplay, VirtualDisplayArgs virtualDisplayArgs, String packageName) {
        this.packageName = packageName;
        this.bridgeDisplay = bridgeDisplay;
        this.virtualDisplayArgs = virtualDisplayArgs;
    }

    public static boolean launchOnRestrictedOutput(Context context, Display display, String pkg) {
        if (display.getDisplayId() == State.bridgeDisplayId && State.getBridgeVirtualDisplayId() > 0) {
            return ServiceUtils.launchPackage(context, pkg, State.getBridgeVirtualDisplayId());
        }
        if (State.isJobRunning() || State.getCurrentActivity() == null) return false;
        if (!ShizukuUtils.hasPermission()) {
            android.widget.Toast.makeText(context, "该外屏需要先授权 Shizuku", android.widget.Toast.LENGTH_LONG).show();
            return false;
        }
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        display.getRealMetrics(metrics);
        com.connect_screen.extend.BridgePref.load(context);
        VirtualDisplayArgs args = new VirtualDisplayArgs("独立副屏", metrics.widthPixels, metrics.heightPixels,
                Math.round(display.getRefreshRate()), metrics.densityDpi, com.connect_screen.extend.BridgePref.rotatesWithContent);
        State.startNewJob(new ProjectViaBridge(display, args, pkg));
        return true;
    }

    @Override
    public void start() throws YieldException {
        if (bridgeDisplay == null || virtualDisplayArgs == null) {
            State.log("桥接任务缺少显示器或虚拟显示参数");
            return;
        }
        if (!bridgeDisplay.isValid() || virtualDisplayArgs.width <= 0
                || virtualDisplayArgs.height <= 0 || virtualDisplayArgs.dpi <= 0) {
            State.log("桥接任务的显示器或虚拟显示参数无效");
            return;
        }
        if (!ShizukuUtils.hasPermission()) {
            acquireShizuku.start();
            if (!acquireShizuku.acquired) {
                return;
            }
        }
        Activity activity = State.getCurrentActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            State.log("当前没有可用的主界面，暂时无法启动桥接");
            return;
        }
        if (packageName != null || android.os.Build.VERSION.SDK_INT >= 37) {
            openPresentation(activity);
            return;
        }
        Intent intent = new Intent(activity, BridgeActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra("virtualDisplayArgs", virtualDisplayArgs);
        ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(bridgeDisplay.getDisplayId());
        try {
            activity.startActivity(intent, options.toBundle());
            State.bridgeDisplayId = bridgeDisplay.getDisplayId();
        } catch (RuntimeException exception) {
            State.log("无法直接打开外屏窗口，尝试 Presentation");
            openPresentation(activity);
        }
    }

    private static WiredPresentation presentation;

    public static void closePresentation() {
        if (presentation != null) presentation.dismiss();
    }

    private void openPresentation(Activity activity) {
        closePresentation();
        if (State.bridgeVirtualDisplay != null) BridgeActivity.stopVirtualDisplay();
        State.bridgeDisplayId = bridgeDisplay.getDisplayId();
        WiredPresentation.Session session = new WiredPresentation.Session() {
            @Override public VirtualDisplay create(android.view.Surface surface) {
                return CreateVirtualDisplay.createVirtualDisplay(virtualDisplayArgs, surface);
            }

            @Override public void onReady(VirtualDisplay display) {
                State.bridgeVirtualDisplay = display;
                int id = display.getDisplay().getDisplayId();
                if (packageName != null && !ServiceUtils.launchPackage(activity, packageName, id)) {
                    throw new IllegalStateException("所选应用无法在副屏打开");
                }
                BreadcrumbManager manager = State.breadcrumbManager;
                if (manager != null) manager.showExternalDisplay(id);
            }

            @Override public void onClosed(VirtualDisplay previous) {
                presentation = null;
                State.bridgeDisplayId = -1;
                if (previous != null && previous == State.bridgeVirtualDisplay) {
                    if (State.lastSingleAppDisplay == State.getBridgeVirtualDisplayId()) {
                        State.lastSingleAppDisplay = 0;
                        if (State.isInPureBlackActivity != null) State.isInPureBlackActivity.finish();
                    }
                    State.bridgeVirtualDisplay = null;
                }
            }

            @Override public void onFailure(Throwable error) {
                String message = "无法启动独立副屏，" + error.getMessage();
                State.log(message);
                android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show();
            }

            @Override public void sendTouch(android.view.MotionEvent event) {
                ServiceUtils.getInputManager().injectInputEvent(event, 0);
            }
        };
        try {
            presentation = new WiredPresentation(activity.getApplicationContext(), bridgeDisplay,
                    virtualDisplayArgs.width, virtualDisplayArgs.height, session);
            presentation.show();
        } catch (RuntimeException failure) {
            closePresentation();
            State.bridgeDisplayId = -1;
            session.onFailure(failure);
        }
    }
}
