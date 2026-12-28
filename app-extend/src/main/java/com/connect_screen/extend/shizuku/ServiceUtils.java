package com.connect_screen.extend.shizuku;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.ActivityOptionsHidden;
import android.app.PendingIntentHidden;
import android.content.ComponentName;
import android.app.IActivityManager;
import android.app.IActivityTaskManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.hardware.display.IDisplayManager;
import android.hardware.input.IInputManager;
import android.media.IAudioService;
import android.os.Build;
import android.permission.IPermissionManager;
import android.view.Display;
import android.view.IWindowManager;
import android.widget.Toast;

import com.connect_screen.extend.FloatingButtonService;
import com.connect_screen.extend.BreadcrumbManager;
import com.connect_screen.extend.State;
import com.connect_screen.extend.job.BindAllExternalInputToDisplay;

import dev.rikka.tools.refine.Refine;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

import java.util.List;

public class ServiceUtils {
    private static final int WINDOWING_MODE_FULLSCREEN = 1;

    private static IActivityManager activityManager;
    private static IActivityTaskManager activityTaskManager;
    private static IWindowManager windowManager;
    private static IDisplayManager displayManager;
    private static IInputManager inputManager;
    private static IPermissionManager permissionManager;
    private static IPackageManager packageManager;
    private static IAudioService audioManager;

    private static void initWithShizuku() {
        if (!ShizukuUtils.hasPermission()) {
            return;
        }
        activityTaskManager = IActivityTaskManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("activity_task")));
        activityManager = IActivityManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.ACTIVITY_SERVICE)));
        windowManager = IWindowManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.WINDOW_SERVICE)));
        displayManager = IDisplayManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.DISPLAY_SERVICE)));
        inputManager = IInputManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.INPUT_SERVICE)));
        try {
            permissionManager = IPermissionManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("permissionmgr")));
        } catch(Throwable e) {
            // ignore;
        }
        packageManager = IPackageManager.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("package")));
        audioManager = IAudioService.Stub.asInterface(new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.AUDIO_SERVICE)));
    }

    /**
     * 判断某个服务是否正在运行的方法
     *
     * @param mContext    上下文
     * @param serviceName 是包名+服务的类名（例如：net.loonggg.testbackstage.TestService）
     * @return true代表正在运行，false代表服务没有正在运行
     */
    public static boolean isServiceWork(Context mContext, String serviceName) {
        boolean isWork = false;
        ActivityManager myAM = (ActivityManager) mContext
                .getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningServiceInfo> myList = myAM.getRunningServices(40);
        if (myList.isEmpty()) {
            return false;
        }
        for (int i = 0; i < myList.size(); i++) {
            String mName = myList.get(i).service.getClassName();
            if (mName.equals(serviceName)) {
                isWork = true;
                break;
            }
        }
        return isWork;
    }

    public static int startActivity(Intent intent, ActivityOptions options) {
        if (activityManager == null) {
            initWithShizuku();
        }
        
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                return activityManager.startActivityAsUserWithFeature(
                        null, "com.android.shell", null, intent,
                        intent.getType(), null, null, 0, 0,
                        null, options.toBundle(), 0
                );
            } else {
                return activityManager.startActivity(
                        null, "com.android.shell", intent,
                        intent.getType(), null, null, 0, 0,
                        null, options.toBundle()
                );
            }
        } catch (Exception e) {            
            State.log("failed to start activity: " + e.getMessage());
            return -1;
        }
    }

    public static boolean launchPackage(Context context, String packageName, int targetDisplayId) {
        if (context == null || packageName == null || packageName.trim().isEmpty()) {
            State.log("请先选择要在副屏打开的应用");
            return false;
        }
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        Display display = dm == null ? null : dm.getDisplay(targetDisplayId);
        if (display == null || !display.isValid()) {
            State.log("目标显示器已断开");
            return false;
        }
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null || launch.getComponent() == null) {
            State.log("找不到可启动的应用，请重新选择");
            return false;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (targetDisplayId != Display.DEFAULT_DISPLAY && targetDisplayId != State.getBridgeVirtualDisplayId()
                && !com.connect_screen.shared.OutputRouting.canHost(context, display, launch)) {
            return com.connect_screen.extend.job.ProjectViaBridge.launchOnRestrictedOutput(context, display, packageName);
        }
        ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(targetDisplayId);
        boolean started = false;
        if (ShizukuUtils.hasPermission()) {
            try {
                ActivityOptionsHidden hidden = Refine.unsafeCast(options);
                hidden.setLaunchWindowingMode(WINDOWING_MODE_FULLSCREEN);
                int result = startActivity(launch, options);
                // START_ABORTED and other non-fatal refusals are also positive.
                started = result >= 0 && result < 100;
                State.log("副屏启动返回 " + result + "，目标 " + targetDisplayId);
            } catch (Exception | LinkageError failure) {
                State.log("全屏启动不可用，转用系统启动方式，" + failure.getClass().getSimpleName());
            }
        }
        if (!started) {
            try {
                ActivityOptions standard = ActivityOptions.makeBasic().setLaunchDisplayId(targetDisplayId);
                context.startActivity(launch, standard.toBundle());
            } catch (RuntimeException failure) {
                State.log("无法在目标屏打开应用，" + failure.getMessage());
                return false;
            }
        }
        SharedPreferences appPreferences = context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE);
        if (appPreferences.getBoolean("FLOATING_BUTTON_" + display.getName(), false)) {
            if (FloatingButtonService.startFloating(context, targetDisplayId, true)) {
                FloatingButtonService.startFloating(context, targetDisplayId, false);
            } else {
                appPreferences.edit().putBoolean("FLOATING_BUTTON_" + display.getName(), false).apply();
            }
        }
        if (targetDisplayId != Display.DEFAULT_DISPLAY) {
            State.lastSingleAppDisplay = targetDisplayId;
            refreshNavigation();
        }
        if (!State.isJobRunning() && ShizukuUtils.hasPermission()) {
            State.startNewJob(new BindAllExternalInputToDisplay(targetDisplayId));
        }
        return true;
    }

    public static int callPendingIntent(PendingIntent pendingIntent, ActivityOptions options, int displayId) {
        if (activityManager == null) {
            throw new IllegalStateException("ServiceUtils 未初始化，请先调用 initWithShizuku()");
        }
        
        try {
            PendingIntentHidden pendingIntentHidden = Refine.unsafeCast(pendingIntent);
            ActivityOptionsHidden optionsHidden = Refine.unsafeCast(options);
            optionsHidden.setCallerDisplayId(displayId);

            return activityManager.sendIntentSender(
                pendingIntentHidden.getTarget(), pendingIntentHidden.getWhitelistToken(), 0, null,
                null, null, null, optionsHidden.toBundle()
            );
        } catch (Exception e) {
            State.log("failed to send pending intent: " + e.getMessage());
            return -1;
        }
    }

    public static IWindowManager getWindowManager() {
        if (windowManager == null) {
            initWithShizuku();
        }
        return windowManager;
    }

    public static IDisplayManager getDisplayManager() {
        if (displayManager == null) {
            initWithShizuku();
        }
        return displayManager;
    }

    public static IInputManager getInputManager() {
        if (inputManager == null) {
            initWithShizuku();
        }
        return inputManager;
    }

    public static IActivityTaskManager getActivityTaskManager() {
        if (activityTaskManager == null) {
            initWithShizuku();
        }
        return activityTaskManager;
    }

    public static IPermissionManager getPermissionManager() {
        if (permissionManager == null) {
            initWithShizuku();
        }
        return permissionManager;
    }

    public static IPackageManager getPackageManager() {
        if (packageManager == null) {
            initWithShizuku();
        }
        return packageManager;
    }

    public static IAudioService getAudioManager() {
        if (audioManager == null) {
            initWithShizuku();
        }
        return audioManager;
    }

    public static void launchActivity(Context context, Class<?> activityClass, int targetDisplayId) {
        if (context == null || activityClass == null) {
            State.log("启动活动失败：上下文或活动类为空");
            return;
        }
        DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null) {
            State.log("启动活动失败：无法获取显示器服务");
            return;
        }
        Display display = displayManager.getDisplay(targetDisplayId);
        if (display == null) {
            return;
        }
        _launchActivity(context, activityClass, targetDisplayId);
        if (android.os.Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            _launchActivity(context, activityClass, targetDisplayId);
        }
        if (targetDisplayId != Display.DEFAULT_DISPLAY) {
            State.lastSingleAppDisplay = targetDisplayId;
            refreshNavigation();
        }
    }

    private static void refreshNavigation() {
        BreadcrumbManager manager = State.breadcrumbManager;
        if (manager != null) {
            manager.refreshCurrentFragment();
        }
    }

    private static void _launchActivity(Context context, Class<?> activityClass, int targetDisplayId) {
        if (ShizukuUtils.hasPermission()) {
            launchActivityWithShizuku(context, activityClass, targetDisplayId);
            return;
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launchActivityNormally(context, activityClass, targetDisplayId);
            } else {
                if (State.getBridgeVirtualDisplayId() == targetDisplayId) {
                    launchActivityWithShizuku(context, activityClass, targetDisplayId);
                } else {
                    launchActivityNormally(context, activityClass, targetDisplayId);
                }
            }
        } catch (Exception e) {
            launchActivityWithShizuku(context, activityClass, targetDisplayId);
        }
    }

    private static void launchActivityNormally(Context context, Class<?> activityClass, int targetDisplayId) {
        Intent launchIntent = new Intent(context, activityClass);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchDisplayId(targetDisplayId);
        context.startActivity(launchIntent, options.toBundle());
    }

    private static void launchActivityWithShizuku(Context context, Class<?> activityClass, int targetDisplayId) {
        try {
            Intent intent = new Intent(context, activityClass);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchDisplayId(targetDisplayId);
            ActivityOptionsHidden optionsHidden = Refine.unsafeCast(options);
            optionsHidden.setLaunchWindowingMode(WINDOWING_MODE_FULLSCREEN);
            int result = ServiceUtils.startActivity(intent, options);
            if (result < 0) {
                Toast.makeText(context, "使用 Shizuku 启动活动失败", Toast.LENGTH_SHORT).show();
                State.log("使用 Shizuku 启动活动失败，返回值: " + result);
            } else {
                State.log("使用 Shizuku 启动活动成功: " + activityClass.getName());
            }
        } catch (Exception e) {
            Toast.makeText(context, "使用 Shizuku 启动活动失败", Toast.LENGTH_SHORT).show();
            State.log("使用 Shizuku 启动活动失败: " + e.getMessage());
        }
    }
}
