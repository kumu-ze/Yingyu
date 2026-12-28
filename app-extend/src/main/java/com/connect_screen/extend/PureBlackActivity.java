package com.connect_screen.extend;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.hardware.input.IInputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteException;
import android.view.Display;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.MotionEventHidden;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.content.BroadcastReceiver;

import androidx.appcompat.app.AppCompatActivity;

import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;
import com.connect_screen.extend.shizuku.SurfaceControl;

import dev.rikka.tools.refine.Refine;

import java.util.HashSet;
import java.util.Set;

public class PureBlackActivity extends AppCompatActivity {
    // 添加 Set 来存储外部设备 ID
    private final Set<Integer> externalDeviceIds = new HashSet<>();
    private final boolean hasShizukuPermission = ShizukuUtils.hasPermission();
    private IInputManager inputManager;
    private boolean useRealScreenOff;

    // 将 ExitReceiver 修改为静态内部类
    public static class ExitReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("com.connect_screen.extend.EXIT_PURE_BLACK".equals(intent.getAction())) {
                if (State.isInPureBlackActivity != null) {
                    State.isInPureBlackActivity.finish();
                }
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int target = State.lastSingleAppDisplay;
        if (target <= 0 || getSystemService(DisplayManager.class).getDisplay(target) == null) {
            finish();
            return;
        }
        State.isInPureBlackActivity = this;

        // 隐藏标题栏
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        // 设置全屏
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        Window window = getWindow();
        WindowManager.LayoutParams dim = window.getAttributes();
        dim.screenBrightness = 0.01f;
        window.setAttributes(dim);
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        androidx.core.view.WindowInsetsControllerCompat bars =
                new androidx.core.view.WindowInsetsControllerCompat(window, window.getDecorView());
        bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        bars.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }

        // 支持刘海屏
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams layoutParams = window.getAttributes();
            layoutParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            window.setAttributes(layoutParams);
        }

        // 设置状态栏和导航栏透明
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        // 设置纯黑背景
        View view = new View(this);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setBackgroundColor(Color.BLACK);
        setContentView(view);

        useRealScreenOff = getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getBoolean("use_real_screen_off", false);
        
        // 添加鼠标捕获
        view.setOnGenericMotionListener((v, event) -> {
            TouchpadActivity.setFocus(inputManager, Display.DEFAULT_DISPLAY);
            view.requestFocus();
            view.requestFocusFromTouch();
            view.requestPointerCapture();
            return false;
        });
        
        DisplayManager displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);

        // 修改触摸监听器
        view.setOnTouchListener((v, event) -> {
            if (isExternalDevice(event)) {
                Display targetDisplay = displayManager.getDisplay(State.lastSingleAppDisplay);
                if (targetDisplay == null || State.lastSingleAppDisplay != target || inputManager == null)
                    return true;

                // 获取原始坐标
                float x = event.getX();
                float y = event.getY();
                
                // 计算相对坐标
                float relativeX = x / v.getWidth();
                float relativeY = y / v.getHeight();

                // 获取目标显示器的旋转角度
                int rotation = targetDisplay.getRotation();
                float targetWidth = targetDisplay.getWidth();
                float targetHeight = targetDisplay.getHeight();
                
                // 根据旋转角度调整坐标映射
                float mappedX, mappedY;
                switch (rotation) {
                    case Surface.ROTATION_270:
                        mappedX = (1 - relativeY) * targetWidth;
                        mappedY = relativeX * targetHeight;
                        break;
                    case Surface.ROTATION_180:
                        mappedX = (1 - relativeX) * targetWidth;
                        mappedY = (1 - relativeY) * targetHeight;
                        break;
                    case Surface.ROTATION_90:
                        mappedX = relativeY * targetWidth;
                        mappedY = (1 - relativeX) * targetHeight;
                        break;
                    default: // Surface.ROTATION_0
                        mappedX = relativeX * targetWidth;
                        mappedY = relativeY * targetHeight;
                        break;
                }
                // 设置整后的坐标
                event.setLocation(mappedX, mappedY);

                MotionEventHidden motionEventHidden = Refine.unsafeCast(event);
                motionEventHidden.setDisplayId(State.lastSingleAppDisplay);
                inputManager.injectInputEvent(event, 0);
                return true;
            }
            finish();
            return true;
        });
        if (hasShizukuPermission) inputManager = ServiceUtils.getInputManager();
        TouchpadActivity.setFocus(inputManager, target);
        if (hasShizukuPermission) powerOffScreen();
        view.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed() && target == State.lastSingleAppDisplay) {
                TouchpadActivity.setFocus(inputManager, target);
            }
        }, 500);
    }

    private void powerOffScreen() {
        if (useRealScreenOff && State.userService != null) {
            try {
                if (!State.userService.blankInternalDisplay(new android.os.Binder())) {
                    State.log("系统未接受息屏，已使用低亮度黑屏");
                }
            } catch (RemoteException | RuntimeException e) {
                State.log("powerOffScreen failed: " + e.getMessage());
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (State.isInPureBlackActivity == this) State.isInPureBlackActivity = null;
        if (useRealScreenOff && State.userService != null) {
            try {
                State.userService.setScreenPower(SurfaceControl.POWER_MODE_NORMAL);
            } catch (RemoteException | RuntimeException e) {
                State.log("powerUpScreen failed: " + e.getMessage());
            }
        }
    }

    private boolean isExternalDevice(MotionEvent event) {
        if (!hasShizukuPermission) {
            return false;
        }
        int deviceId = event.getDeviceId();
        if (externalDeviceIds.contains(deviceId)) {
            return true;
        }
        InputDevice device = InputDevice.getDevice(deviceId);
        if (device != null) {
            if (com.connect_screen.extend.InputDeviceCompat.isExternal(device)) {
                externalDeviceIds.add(deviceId);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (useRealScreenOff) {
           if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
               finish();
               return true;
           }
        }
        return super.onKeyDown(keyCode, event);
    }
}