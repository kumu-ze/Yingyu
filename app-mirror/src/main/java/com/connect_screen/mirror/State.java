package com.connect_screen.mirror;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.lifecycle.MutableLiveData;

import com.connect_screen.mirror.job.Job;
import com.connect_screen.mirror.job.YieldException;
import com.connect_screen.mirror.shizuku.IUserService;
import com.connect_screen.mirror.shizuku.ShizukuUtils;
import com.connect_screen.mirror.shizuku.UserService;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import rikka.shizuku.Shizuku;

public class State {
    // 弱引用保存当前的 MainActivity 实例
    private static volatile WeakReference<MirrorMainActivity> currentActivity =
            new WeakReference<>(null);
    public static final MutableLiveData<MirrorUiState> uiState =
            new MutableLiveData<>(MirrorUiState.idle(""));
    public static FloatingButtonService floatingButtonService;
    private static Job currentJob;
    private static long nextJobId;
    private static final int MAX_LOG_LINES = 300;
    public static final List<String> logs = Collections.synchronizedList(new ArrayList<>());
    private static volatile boolean errorStatusVisible;
    public static DisplaylinkState displaylinkState = new DisplaylinkState();
    private static volatile MediaProjection mediaProjection;
    public static volatile MediaProjection mediaProjectionInUse;
    public static int lastSingleAppDisplay;
    public static String displaylinkDeviceName;
    public static volatile VirtualDisplay mirrorVirtualDisplay;
    public static Activity isInPureBlackActivity = null;
    public static volatile IUserService userService;
    private static volatile boolean userServiceBound;

    public static MirrorMainActivity getCurrentActivity() {
        WeakReference<MirrorMainActivity> reference = currentActivity;
        if (reference == null) {
            return null;
        }
        return reference.get();
    }

    public static void setCurrentActivity(MirrorMainActivity activity) {
        currentActivity = new WeakReference<>(activity);
    }

    public static final ServiceConnection userServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder binder) {
            IUserService connectedService = binder == null
                    ? null : IUserService.Stub.asInterface(binder);
            if (connectedService == null) {
                State.userServiceBound = false;
                State.log("user service 连接失败：收到空 binder");
                return;
            }
            State.userService = connectedService;
            State.userServiceBound = true;
            State.log("Shizuku 控制服务已连接");
            com.connect_screen.mirror.job.CreateVirtualDisplay.onPowerServiceReady();
            MirrorMainActivity context = State.getCurrentActivity();
            if (context != null) {
                context.runOnUiThread(() -> {
                    if (currentJob instanceof com.connect_screen.mirror.job.AcquireShizuku) State.resumeJob();
                });
            }
            State.refreshMainActivity();
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            State.userService = null;
            State.userServiceBound = false;
            State.log("Shizuku 控制服务已断开");
            State.refreshMainActivity();
            mainHandler.postDelayed(() -> {
                if (WiredDisplayService.instance != null && ShizukuUtils.hasPermission()) bindUserService();
            }, 1000);
        }
    };

    public static final Shizuku.UserServiceArgs userServiceArgs = new Shizuku.UserServiceArgs(new ComponentName(BuildConfig.APPLICATION_ID, UserService.class.getName()))
            .daemon(true)
            .tag("wired-mirror")
            .processNameSuffix("connect-screen")
            .debuggable(false)
            .version(BuildConfig.VERSION_CODE);

    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static synchronized boolean isJobRunning() {
        return currentJob != null;
    }

    public static synchronized void cancelJob(Class<? extends Job> type) {
        if (type.isInstance(currentJob)) currentJob = null;
    }

    public static synchronized long projectionJobId() {
        return currentJob instanceof com.connect_screen.mirror.job.ProjectViaMirror
                || currentJob instanceof com.connect_screen.mirror.job.ProjectViaDisplaylink ? nextJobId : 0;
    }

    public static synchronized void startNewJob(Job job) {
        if (job == null) {
            return;
        }
        if (currentJob != null) {
            State.log("当前任务 " + currentJob.getClass().getSimpleName() + " 正在进行中");
            return;
        }
        currentJob = job;
        nextJobId++;
        runCurrentJob("开始任务");
    }

    public static synchronized void resumeJob() {
        if (currentJob == null) {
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
            State.log(action + " " + job.getClass().getSimpleName());
            job.start();
            State.log("任务 " + job.getClass().getSimpleName() + " 完成");
            currentJob = null;
        } catch (YieldException exception) {
            State.log("任务 " + job.getClass().getSimpleName() + " 暂停, " + exception.getMessage());
        } catch (RuntimeException exception) {
            State.log("任务 " + job.getClass().getSimpleName() + " 失败");
            State.log("堆栈跟踪: " + Log.getStackTraceString(exception));
            currentJob = null;
        } finally {
            refreshMainActivity();
        }
    }

    public static void resumeJobLater(long delayMillis) {
        mainHandler.postDelayed(State::resumeJob, Math.max(0L, delayMillis));
    }

    public static void log(String message) {
        String safeMessage = message == null ? "" : message;
        synchronized (logs) {
            logs.add(safeMessage);
            while (logs.size() > MAX_LOG_LINES) {
                logs.remove(0);
            }
        }
        Log.i("ConnectScreen", safeMessage);
        MirrorMainActivity activity = getCurrentActivity();
        if (activity != null) {
            activity.runOnUiThread(activity::updateLogs);
        }
    }

    public static MediaProjection getMediaProjection() {
        return mediaProjection;
    }

    public static synchronized void setMediaProjection(MediaProjection newMediaProjection) {
        if (newMediaProjection == null) {
            Log.d("State", "MediaProjection released");
            mediaProjection = null;
        } else {
            Log.d("State", "MediaProjection acquired");
            mediaProjection = newMediaProjection;
            mediaProjectionInUse = newMediaProjection;
        }
    }

    /** Clear only the authorization token that the caller actually consumed. */
    public static synchronized void clearMediaProjectionIfSame(MediaProjection expected) {
        if (expected != null && mediaProjection == expected) {
            mediaProjection = null;
            Log.d("State", "MediaProjection consumed");
        }
    }

    public static int getDisplaylinkVirtualDisplayId() {
        if (displaylinkState == null) {
            return -1;
        }
        VirtualDisplay display = displaylinkState.getVirtualDisplay();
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

    public static synchronized void unbindUserService() {
        if (!userServiceBound && userService == null) {
            return;
        }
        try {
            Shizuku.unbindUserService(State.userServiceArgs, userServiceConnection, false); // 解绑用户服务
        } catch (RuntimeException exception) {
            Log.w("State", "解绑 user service 失败", exception);
        } finally {
            userServiceBound = false;
            State.userService = null;
        }
    }

    public static boolean isProjecting() {
        return com.connect_screen.mirror.job.MirrorDisplayMonitor.nativeMirror
                || mirrorVirtualDisplay != null || getDisplaylinkVirtualDisplayId() > 0 || lastSingleAppDisplay > 0;
    }

    public static void refreshMainActivity() {
        WiredDisplayService service = WiredDisplayService.instance;
        if (service != null) service.updateWakeLock();
        MirrorMainActivity mirrorMainActivity = getCurrentActivity();
        if (mirrorMainActivity != null) {
            mirrorMainActivity.runOnUiThread(mirrorMainActivity::refresh);
        }
    }

    public static void showErrorStatus(String msg) {
        String safeMessage = msg == null || msg.trim().isEmpty() ? "发生未知错误。" : msg;
        errorStatusVisible = true;
        State.log(safeMessage);
        publishUiState(MirrorUiState.error(safeMessage));
    }

    public static boolean hasErrorStatus() {
        return errorStatusVisible;
    }

    public static void clearErrorStatus() {
        errorStatusVisible = false;
    }

    public static void publishUiState(MirrorUiState state) {
        if (state == null) {
            return;
        }
        Runnable update = () -> {
            // Ignore stale non-error states that were queued before a failure was reported.
            if (state.getStatus() != MirrorUiState.Status.ERROR && errorStatusVisible) {
                return;
            }
            uiState.setValue(state);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            update.run();
        } else {
            mainHandler.post(update);
        }
    }

    public static Context getContext() {
        MirrorMainActivity activity = getCurrentActivity();
        if (activity != null) {
            return activity;
        }
        if (WiredDisplayService.instance != null) {
            return WiredDisplayService.instance;
        }
        return null;
    }

    public static synchronized void bindUserService() {
        if (userServiceBound || userService != null) {
            return;
        }
        userServiceBound = true;
        try {
            Shizuku.bindUserService(State.userServiceArgs, State.userServiceConnection);
        } catch (RuntimeException exception) {
            userServiceBound = false;
            State.log("绑定 user service 失败: " + exception.getMessage());
        }
    }
}
