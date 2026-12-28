package com.connect_screen.extend;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.connect_screen.extend.job.Job;
import com.connect_screen.extend.job.YieldException;
import com.connect_screen.extend.shizuku.IUserService;
import com.connect_screen.extend.shizuku.UserService;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import rikka.shizuku.Shizuku;

/** Process-level state shared by the extension workflow and its background jobs. */
public final class State {
    private static final String TAG = "ConnectScreen";
    private static final int MAX_LOG_LINES = 300;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);
    public static volatile BreadcrumbManager breadcrumbManager;
    public static final List<String> logs = Collections.synchronizedList(new ArrayList<>());
    public static volatile IUserService userService;
    public static volatile VirtualDisplay bridgeVirtualDisplay;
    public static int bridgeDisplayId = -1;
    public static volatile VirtualDisplay mirrorVirtualDisplay;
    public static int mirrorDisplayId = -1;
    public static FloatingButtonService floatingButtonService;
    public static Activity isInPureBlackActivity;

    private static Job currentJob;
    private static volatile boolean userServiceBound;
    private static volatile MediaProjection mediaProjection;
    public static volatile MediaProjection mediaProjectionInUse;
    public static int lastSingleAppDisplay;

    private State() {
    }

    public static Activity getCurrentActivity() {
        WeakReference<Activity> reference = currentActivity;
        return reference == null ? null : reference.get();
    }

    public static void setCurrentActivity(Activity activity) {
        currentActivity = new WeakReference<>(activity);
    }

    public static final ServiceConnection userServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder binder) {
            IUserService connectedService = binder == null
                    ? null : IUserService.Stub.asInterface(binder);
            if (connectedService == null) {
                userService = null;
                userServiceBound = false;
                log("user service 连接失败：收到空 binder");
                return;
            }
            userService = connectedService;
            userServiceBound = true;
            log("user service connected");
            Activity activity = getCurrentActivity();
            if (activity != null) {
                activity.runOnUiThread(State::resumeJob);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            userService = null;
            userServiceBound = false;
            log("user service disconnected");
        }
    };

    public static final Shizuku.UserServiceArgs userServiceArgs =
            new Shizuku.UserServiceArgs(
                    new ComponentName(BuildConfig.APPLICATION_ID, UserService.class.getName()))
                    .daemon(true)
                    .tag("wired-extend")
                    .processNameSuffix("connect-screen")
                    .debuggable(false)
                    .version(BuildConfig.VERSION_CODE);

    public static synchronized boolean isJobRunning() {
        return currentJob != null;
    }

    public static synchronized void startNewJob(Job job) {
        if (job == null) {
            return;
        }
        if (currentJob != null) {
            log("当前任务 " + currentJob.getClass().getSimpleName() + " 正在进行中");
            return;
        }

        currentJob = job;
        runCurrentJob("开始任务");
    }

    public static synchronized void resumeJob() {
        if (currentJob == null) {
            refreshNavigation();
            return;
        }
        runCurrentJob("恢复任务");
    }

    private static void runCurrentJob(String action) {
        Job job = currentJob;
        if (job == null) {
            return;
        }

        try {
            log(action + " " + job.getClass().getSimpleName());
            job.start();
            log("任务 " + job.getClass().getSimpleName() + " 完成");
            currentJob = null;
        } catch (YieldException exception) {
            log("任务 " + job.getClass().getSimpleName() + " 暂停, " + exception.getMessage());
        } catch (RuntimeException exception) {
            log("任务 " + job.getClass().getSimpleName() + " 失败");
            log("堆栈跟踪: " + Log.getStackTraceString(exception));
            currentJob = null;
        } finally {
            refreshNavigation();
        }
    }

    public static void resumeJobLater(long delayMillis) {
        MAIN_HANDLER.postDelayed(State::resumeJob, Math.max(0L, delayMillis));
    }

    public static void log(String message) {
        String safeMessage = message == null ? "" : message;
        synchronized (logs) {
            logs.add(safeMessage);
            while (logs.size() > MAX_LOG_LINES) {
                logs.remove(0);
            }
        }
        Log.i(TAG, safeMessage);

        Activity activity = getCurrentActivity();
        if (activity instanceof IMainActivity) {
            activity.runOnUiThread(() -> ((IMainActivity) activity).updateLogs());
        }
    }

    private static void refreshNavigation() {
        BreadcrumbManager manager = breadcrumbManager;
        if (manager != null) {
            MAIN_HANDLER.post(manager::refreshCurrentFragment);
        }
    }

    public static MediaProjection getMediaProjection() {
        return mediaProjection;
    }

    public static synchronized void setMediaProjection(MediaProjection newMediaProjection) {
        mediaProjection = newMediaProjection;
        if (newMediaProjection != null) {
            mediaProjectionInUse = newMediaProjection;
        }
    }

    /** Clear only the authorization token that the caller actually consumed. */
    public static synchronized void clearMediaProjectionIfSame(MediaProjection expected) {
        if (expected != null && mediaProjection == expected) {
            mediaProjection = null;
        }
    }

    public static int getBridgeVirtualDisplayId() {
        VirtualDisplay display = bridgeVirtualDisplay;
        if (display == null) {
            return -1;
        }
        try {
            android.view.Display actualDisplay = display.getDisplay();
            return actualDisplay == null ? -1 : actualDisplay.getDisplayId();
        } catch (RuntimeException exception) {
            return -1;
        }
    }

    public static int getMirrorVirtualDisplayId() {
        VirtualDisplay display = mirrorVirtualDisplay;
        if (display == null) {
            return -1;
        }
        try {
            android.view.Display actualDisplay = display.getDisplay();
            return actualDisplay == null ? -1 : actualDisplay.getDisplayId();
        } catch (RuntimeException exception) {
            return -1;
        }
    }

    public static synchronized void bindUserService() {
        if (userServiceBound || userService != null) {
            return;
        }
        userServiceBound = true;
        try {
            Shizuku.bindUserService(userServiceArgs, userServiceConnection);
        } catch (RuntimeException exception) {
            userServiceBound = false;
            log("绑定 user service 失败: " + exception.getMessage());
        }
    }

    public static synchronized void unbindUserService() {
        if (!userServiceBound && userService == null) {
            return;
        }
        try {
            Shizuku.unbindUserService(userServiceArgs, userServiceConnection, false);
        } catch (RuntimeException exception) {
            Log.w(TAG, "解绑 user service 失败", exception);
        } finally {
            userServiceBound = false;
            userService = null;
        }
    }

    public static Context getContext() {
        Activity activity = getCurrentActivity();
        return activity;
    }
}
