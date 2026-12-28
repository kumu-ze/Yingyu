package com.connect_screen.extend;

import static android.app.Activity.RESULT_OK;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;

public class MediaProjectionService extends Service {

    public static Service instance;
    public static volatile boolean isStarting = false;
    private final IBinder binder = new LocalBinder();
    private static final int NOTIFICATION_ID = 1;
    private static final String CHANNEL_ID = "MediaProjectionServiceChannel";

    public class LocalBinder extends Binder {
        MediaProjectionService getService() {
            return MediaProjectionService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        State.log("MediaProjectionService onCreate");
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, createNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        State.log("MediaProjectionService onStartCommand");
        isStarting = false;
        if (intent != null && intent.hasExtra("data")) {
            MediaProjectionManager mediaProjectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            Intent data;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data = intent.getParcelableExtra("data", Intent.class);
            } else {
                data = intent.getParcelableExtra("data");
            }
            if (mediaProjectionManager == null || data == null) {
                State.log("MediaProjectionService 无法获取授权数据");
                State.resumeJob();
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            MediaProjection projection;
            try {
                projection = mediaProjectionManager.getMediaProjection(RESULT_OK, data);
            } catch (RuntimeException exception) {
                State.log("MediaProjectionService 获取投屏授权失败: " + exception.getMessage());
                State.resumeJob();
                return START_NOT_STICKY;
            }
            final MediaProjection registeredProjection = projection;
            State.setMediaProjection(registeredProjection);
            if (projection == null) {
                State.log("MediaProjectionService 获取投屏授权失败");
                State.resumeJob();
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            try {
                registeredProjection.registerCallback(new MediaProjection.Callback() {
                    @Override
                    public void onStop() {
                        super.onStop();
                        State.log("MediaProjection onStop 回调");
                        State.clearMediaProjectionIfSame(registeredProjection);
                    }
                }, null);
            } catch (RuntimeException exception) {
                State.clearMediaProjectionIfSame(registeredProjection);
                try {
                    registeredProjection.stop();
                } catch (RuntimeException ignored) {
                    // The projection may already have been stopped by the system.
                }
                State.log("MediaProjection 回调注册失败: " + exception.getMessage());
                State.resumeJob();
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            State.resumeJob();
        } else {
            MediaProjectionService.isStarting = false;
            State.log("MediaProjectionService 收到错误数据");
            State.resumeJob();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
        isStarting = false;
        State.log("MediaProjectionService onDestroy");
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID,
                    "Media Projection Service",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(serviceChannel);
            }
        }
    }

    private Notification createNotification() {
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("正在向外接显示器共享画面")
                .setSmallIcon(R.drawable.yingyu_notification)
                .setPriority(Notification.PRIORITY_DEFAULT);
        return builder.build();
    }
}
