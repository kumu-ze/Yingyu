package com.connect_screen.extend;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.hardware.display.DisplayManager;

import com.connect_screen.extend.job.StartFloatingButton;
import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;

public class FloatingButtonService extends Service {
    private WindowManager windowManager;
    private View floatingView;
    private int displayId;
    private float initialX, initialY;
    private float initialTouchX, initialTouchY;
    private static final String PREFS_NAME = "FloatingButtonPrefs";
    private static final String KEY_X = "button_x";
    private static final String KEY_Y = "button_y";
    private static final int FADE_DELAY = 5000; // 5秒
    private Runnable fadeOutRunnable;
    private android.os.Handler handler;
    private boolean isReady = true;
    private static final long DOUBLE_CLICK_TIME_DELTA = 300; //双击间隔时间（毫秒）
    private long lastClickTime = 0;

    public static boolean startFloating(Context context, int displayId, boolean dryRun) {
        if (context == null || displayId < 0) {
            State.log("无法启动悬浮按钮：上下文或显示器无效");
            return false;
        }
        // 检查悬浮窗权限
        boolean canDrawOverlays;
        try {
            canDrawOverlays = Settings.canDrawOverlays(context);
        } catch (RuntimeException exception) {
            State.log("检查悬浮窗权限失败: " + exception.getMessage());
            return false;
        }
        if (!canDrawOverlays) {
            if (dryRun) {
                return false;
            }
            // 请求悬浮窗权限
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName())
            );
            launchSettings(context, intent);
            return false;
        }

        if (ShizukuUtils.hasShizukuStarted()) {
            if (!dryRun) {
                State.startNewJob(new StartFloatingButton(displayId, context));
            }
            return true;
        }

        // 检查无障碍服务权限并尝试启动服务
        if (!TouchpadAccessibilityService.isAccessibilityServiceEnabled(context)) {
            if (!dryRun) {
                Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                launchSettings(context, intent);
            }
            return false;
        }

        if (dryRun) {
            return true;
        }
        // 启动无障碍服务
        Intent serviceIntent = new Intent(context, TouchpadAccessibilityService.class);
        context.startService(serviceIntent);

        // 延迟1秒后启动触控板
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (TouchpadAccessibilityService.getInstance() == null) {
                Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                launchSettings(context, intent);
            } else {
                Intent serviceIntent2 = new Intent(context, FloatingButtonService.class);
                serviceIntent2.putExtra("display_id", displayId);
                try {
                    context.startService(serviceIntent2);
                } catch (RuntimeException exception) {
                    State.log("启动悬浮按钮服务失败: " + exception.getMessage());
                }
            }
        }, 1000);
        return true;
    }

    private static void launchSettings(Context context, Intent intent) {
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(intent);
        } catch (RuntimeException exception) {
            State.log("打开系统设置失败: " + exception.getMessage());
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        int requestedDisplayId = intent.getIntExtra("display_id", -1);
        if (requestedDisplayId < 0) {
            State.log("悬浮按钮服务收到无效的显示器 ID");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        clearFloatingView();
        displayId = requestedDisplayId;
        State.floatingButtonService = this;
        createFloatingButton();
        return START_NOT_STICKY;
    }

    public void onDisplayRemoved(int displayId) {
        if (this.displayId == displayId) {
            stopSelf();
        }
    }

    public void onSingleAppLaunched() {
        resetButtonVisibility();
    }

    private void createFloatingButton() {
        handler = new Handler(Looper.getMainLooper());
        fadeOutRunnable = new Runnable() {
            @Override
            public void run() {
                fadeOutButton();
            }
        };

        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null) {
            State.log("无法获取显示器服务，悬浮按钮启动失败");
            stopSelf();
            return;
        }
        Display display = displayManager.getDisplay(displayId);
        if (display == null) {
            State.log("目标显示器不存在，悬浮按钮启动失败");
            stopSelf();
            return;
        }

        Context displayContext = createDisplayContext(display);
        WindowManager targetWindowManager =
                (WindowManager) displayContext.getSystemService(Context.WINDOW_SERVICE);
        if (targetWindowManager == null) {
            State.log("无法获取目标显示器窗口服务，悬浮按钮启动失败");
            stopSelf();
            return;
        }
        windowManager = targetWindowManager;
        floatingView = LayoutInflater.from(displayContext).inflate(R.layout.floating_back_button, null);
        ImageView backButton = floatingView.findViewById(R.id.floating_back_image);
        backButton.setImageResource(R.drawable.ic_back);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        
        // 读取强制横屏设置
        SharedPreferences appPreferences = getSharedPreferences("app_preferences", Context.MODE_PRIVATE);
        boolean forceLandscape = appPreferences.getBoolean("FLOATING_BUTTON_FORCE_LANDSCAPE", false);
        if (forceLandscape) {
            params.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        }
        // 读取上次保存的位置
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        params.x = prefs.getInt(KEY_X, 0);
        params.y = prefs.getInt(KEY_Y, 100);
        if (params.x < 0) {
            params.x = 0;
        }
        if (params.y < 0) {
            params.y = 0;
        }

        try {
            windowManager.addView(floatingView, params);
        } catch (Exception e) {
            State.log("添加悬浮窗失败: " + e.getMessage());
            floatingView = null;
            stopSelf();
            return;
        }

        // 添加触摸事件处理
        floatingView.setOnTouchListener((v, event) -> {
            // 触摸时重置透明度
            resetButtonVisibility();

            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = params.x;
                    initialY = params.y;
                    initialTouchX = event.getRawX();
                    initialTouchY = event.getRawY();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    params.x = (int) (initialX + (event.getRawX() - initialTouchX));
                    params.y = (int) (initialY + (event.getRawY() - initialTouchY));
                    try {
                        if (windowManager != null && floatingView != null) {
                            windowManager.updateViewLayout(floatingView, params);
                        }
                    } catch (RuntimeException exception) {
                        State.log("更新悬浮按钮位置失败: " + exception.getMessage());
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (Math.abs(event.getRawX() - initialTouchX) < 10
                            && Math.abs(event.getRawY() - initialTouchY) < 10) {
                        long clickTime = System.currentTimeMillis();
                        if (clickTime - lastClickTime < DOUBLE_CLICK_TIME_DELTA) {
                            TouchpadActivity.launchLastPackage(this, displayId);
                            lastClickTime = 0; // 重置最后点击时间
                        } else {
                            // 单击事件
                            if (!isReady) {
                                resetButtonVisibility();
                            } else {
                                TouchpadActivity.performBackGesture(ServiceUtils.getInputManager(), displayId);
                            }
                            lastClickTime = clickTime;
                        }
                    } else {
                        // 保存新的位置
                        SharedPreferences.Editor editor = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
                        editor.putInt(KEY_X, params.x);
                        editor.putInt(KEY_Y, params.y);
                        editor.apply();
                    }
                    return true;
            }
            return false;
        });

        // 初始启动淡出计时器
        startFadeOutTimer();
    }

    private void startFadeOutTimer() {
        if (handler == null || fadeOutRunnable == null) {
            return;
        }
        handler.removeCallbacks(fadeOutRunnable);
        handler.postDelayed(fadeOutRunnable, FADE_DELAY);
    }

    private void fadeOutButton() {
        if (floatingView == null) {
            return;
        }
        floatingView.animate()
                .alpha(0.0f)
                .setDuration(500)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        isReady = false;
                    }
                })
                .start();
    }

    private void resetButtonVisibility() {
        if (handler == null || floatingView == null) {
            return;
        }
        handler.removeCallbacks(fadeOutRunnable);
        floatingView.animate()
                .alpha(1.0f)
                .setDuration(200)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        isReady = true;
                    }
                })
                .start();
        startFadeOutTimer();
    }

    @Override
    public void onDestroy() {
        clearFloatingView();
        super.onDestroy();
        if (State.floatingButtonService == this) {
            State.floatingButtonService = null;
        }
    }

    private void clearFloatingView() {
        if (handler != null && fadeOutRunnable != null) {
            handler.removeCallbacks(fadeOutRunnable);
        }
        if (floatingView != null && windowManager != null) {
            floatingView.animate().cancel();
            try {
                windowManager.removeView(floatingView);
            } catch (RuntimeException exception) {
                State.log("移除悬浮按钮失败: " + exception.getMessage());
            }
        }
        floatingView = null;
        handler = null;
        fadeOutRunnable = null;
        windowManager = null;
        isReady = true;
    }

    public void onDisplayChanged(int displayId) {
        if (this.displayId == displayId) {
            resetButtonVisibility();
        }
    }
}
