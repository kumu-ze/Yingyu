package com.connect_screen.mirror;

import static android.app.Activity.RESULT_OK;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.connect_screen.mirror.job.MirrorDisplayMonitor;
import com.connect_screen.mirror.job.MirrorDisplaylinkMonitor;
import com.connect_screen.mirror.shizuku.ShizukuUtils;



public class WiredDisplayService extends Service {
    public static final String ACTION_USB_PERMISSION = "com.connect_screen.mirror.USB_PERMISSION";
    public static WiredDisplayService instance;
    private static final String CHANNEL_ID = "WiredDisplayServiceChannel";
    private static final int NOTIFICATION_ID = 2;
    private static final String TAG = "WiredDisplayService";
    private boolean runtimeInitialized;
    private boolean receiverRegistered;
    private final rikka.shizuku.Shizuku.OnBinderReceivedListener binderReady = () -> {
        if (instance != this) return;
        if (ShizukuUtils.hasPermission()) {
            State.bindUserService();
            MirrorDisplayMonitor.retryIndependent();
        }
        State.refreshMainActivity();
    };

    private final BroadcastReceiver usbPermissionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            android.util.Log.d("WiredDisplayService", "received action: " + intent.getAction());
            String action = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(action)) {
                State.resumeJob();
            }
        }
    };

    private android.os.PowerManager.WakeLock sessionLock;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        createNotificationChannel();
        promote(false);
        rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderReady);
    }

    private void promote(boolean capture) {
        Notification notification = createNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            int type = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (capture) type |= android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            startForeground(NOTIFICATION_ID, notification, type);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, capture
                    ? android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
        rikka.shizuku.Shizuku.removeBinderReceivedListener(binderReady);
        MirrorDisplayMonitor.endSession();
        if (State.displaylinkDeviceName != null) MirrorDisplaylinkMonitor.disconnect();
        releaseWakeLock();
        if (receiverRegistered) {
            try {
                unregisterReceiver(usbPermissionReceiver);
            } catch (RuntimeException e) {
                Log.w(TAG, "注销 USB 权限接收器失败", e);
            }
            receiverRegistered = false;
        }
        runtimeInitialized = false;
        MirrorDisplayMonitor.release();
        MirrorDisplaylinkMonitor.release(this);
        State.unbindUserService();
    }

    private void releaseWakeLock() {
        if (sessionLock != null && sessionLock.isHeld()) sessionLock.release();
        sessionLock = null;
    }

    /** A process-owned, bounded lock cannot leave a changed system timeout after a crash. */
    @SuppressWarnings("deprecation")
    public void updateWakeLock() {
        if (android.os.Looper.myLooper() != getMainLooper()) {
            new Handler(getMainLooper()).post(this::updateWakeLock);
            return;
        }
        if (instance != this || !State.isProjecting() || !Pref.getPreventAutoLock()) {
            releaseWakeLock();
            return;
        }
        if (sessionLock != null) return;
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        if (power == null) return;
        sessionLock = power.newWakeLock(android.os.PowerManager.SCREEN_DIM_WAKE_LOCK, "ConnectScreen:WiredSession");
        sessionLock.setReferenceCounted(false);
        sessionLock.acquire(4L * 60 * 60 * 1000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra("data")) {
            acceptProjection(intent);
        }
        if (runtimeInitialized) return START_NOT_STICKY;
        runtimeInitialized = true;
        if (ShizukuUtils.hasPermission()) State.bindUserService();
        if (BuildConfig.DISPLAYLINK) registerUsbReceiver();
        MirrorDisplayMonitor.init(getSystemService(DisplayManager.class));
        if (BuildConfig.DISPLAYLINK) MirrorDisplaylinkMonitor.init(this);
        State.refreshMainActivity();
        return START_NOT_STICKY;
    }

    public static void stopProjection() {
        MediaProjection current = State.mediaProjectionInUse;
        if (current == null) return;
        State.mediaProjectionInUse = null;
        State.clearMediaProjectionIfSame(current);
        try {
            current.stop();
        } catch (RuntimeException error) {
            Log.w(TAG, "录屏已停止", error);
        } finally {
            if (instance != null) instance.promote(false);
        }
    }

    private void acceptProjection(Intent intent) {
        long request = intent.getLongExtra("projectionJob", 0);
        if (request == 0 || request != State.projectionJobId()) return;
        MediaProjectionManager mediaProjectionManager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        Intent data = null;
        if (intent != null && intent.hasExtra("data")) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data = intent.getParcelableExtra("data", Intent.class);
            } else {
                data = intent.getParcelableExtra("data");
            }
        }
        try {
            if (mediaProjectionManager == null || data == null) {
                throw new IllegalStateException("缺少录屏授权");
            }
            promote(true);
            MediaProjection projection = mediaProjectionManager.getMediaProjection(RESULT_OK, data);
            if (projection == null) throw new IllegalStateException("录屏授权已失效");
            try {
                projection.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() {
                        State.clearMediaProjectionIfSame(projection);
                        if (State.mediaProjectionInUse != projection) return;
                        State.mediaProjectionInUse = null;
                        if (instance == WiredDisplayService.this) promote(false);
                        if (State.getDisplaylinkVirtualDisplayId() > 0) {
                            MirrorDisplaylinkMonitor.disconnect();
                        } else {
                            MirrorDisplayMonitor.endSession();
                        }
                        State.refreshMainActivity();
                    }
                }, new Handler(getMainLooper()));
            } catch (RuntimeException error) {
                projection.stop();
                throw error;
            }
            State.setMediaProjection(projection);
        } catch (RuntimeException error) {
            promote(false);
            State.showErrorStatus("无法开始镜像，" + error.getMessage());
        }
        State.resumeJob();
    }

    private void registerUsbReceiver() {
        // 注册 USB 权限广播接收器
        if (!receiverRegistered) {
            IntentFilter permissionFilter = new IntentFilter(ACTION_USB_PERMISSION);
            try {
                androidx.core.content.ContextCompat.registerReceiver(this, usbPermissionReceiver,
                        permissionFilter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
                receiverRegistered = true;
            } catch (RuntimeException exception) {
                State.log("注册 USB 权限接收器失败: " + exception.getMessage());
            }
        }

    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                CHANNEL_ID,
                "有线投屏",
                NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(serviceChannel);
            }
        }
    }

    private Notification createNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("正在监听外接显示器 · 点按打开控制台")
            .setContentIntent(android.app.PendingIntent.getActivity(this, 1,
                    new Intent(this, MirrorMainActivity.class), android.app.PendingIntent.FLAG_IMMUTABLE))
            .setSmallIcon(R.drawable.yingyu_notification)
            .build();
    }
}
