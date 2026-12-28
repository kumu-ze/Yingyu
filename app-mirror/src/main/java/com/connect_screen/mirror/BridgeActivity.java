package com.connect_screen.mirror;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.MotionEventHidden;
import android.view.Surface;
import android.view.Window;
import android.view.WindowManager;
import android.view.SurfaceView;
import android.view.SurfaceHolder;

import androidx.appcompat.app.AppCompatActivity;

import com.connect_screen.mirror.job.CreateVirtualDisplay;
import com.connect_screen.mirror.job.ExitAll;
import com.connect_screen.mirror.job.InputRouting;
import com.connect_screen.mirror.job.VirtualDisplayArgs;
import com.connect_screen.mirror.shizuku.ServiceUtils;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import dev.rikka.tools.refine.Refine;

public class BridgeActivity extends AppCompatActivity {

    private static BridgeActivity instance;

    public static BridgeActivity getInstance() {
        return instance;
    }

    private SurfaceView surfaceView;
    private ImageReader fallbackImageReader;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private boolean returnToMainActivity = true;

    // 添加坐标调整方法
    private static float[] adjustTouchCoordinates(float x, float y, int rotation,
                                                  int targetWidth, int targetHeight, int sourceWidth, int sourceHeight) {
        // 计算缩放比例
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            return new float[]{x, y};
        }
        float scaleX = (float) targetWidth / sourceWidth;
        float scaleY = (float) targetHeight / sourceHeight;

        // 应用缩放
        x *= scaleX;
        y *= scaleY;

        // 根据旋转角度调整坐标
        float[] result = new float[2];
        switch (rotation) {
            case Surface.ROTATION_0:
                result[0] = x;
                result[1] = y;
                break;
            case Surface.ROTATION_90:
                result[0] = y;
                result[1] = targetWidth - x;
                break;
            case Surface.ROTATION_180:
                result[0] = targetWidth - x;
                result[1] = targetHeight - y;
                break;
            case Surface.ROTATION_270:
                result[0] = targetHeight - y;
                result[1] = x;
                break;
        }
        return result;
    }

    public static void stopVirtualDisplay() {
        if (State.mirrorVirtualDisplay == null) {
            return;
        }
        android.hardware.display.VirtualDisplay display = State.mirrorVirtualDisplay;
        State.mirrorVirtualDisplay = null;
        display.release();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;

        // 隐藏标题栏
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        // 设置全屏
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        Window window = getWindow();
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

        // 创建并设置 SurfaceView
        surfaceView = new SurfaceView(this);
        VirtualDisplayArgs args = getIntent().getParcelableExtra("virtualDisplayArgs");
        if (args == null || args.width <= 0 || args.height <= 0 || args.dpi <= 0) {
            returnToMainActivity = false;
            State.log("Bridge Activity 缺少有效的虚拟显示参数");
            finish();
            return;
        }
        
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                Surface surface = holder.getSurface();
                if (surface == null || !surface.isValid()) {
                    returnToMainActivity = false;
                    State.log("Bridge Activity 收到无效的 Surface");
                    finish();
                    return;
                }
                try {
                    if (State.mirrorVirtualDisplay == null) {
                        stopVirtualDisplay();
                        State.mirrorVirtualDisplay = CreateVirtualDisplay.createVirtualDisplay(args, surface);
                    } else {
                        State.mirrorVirtualDisplay.setSurface(surface);
                    }
                } catch (RuntimeException | LinkageError exception) {
                    returnToMainActivity = false;
                    State.log("桥接失败，尝试直连，" + exception.getMessage());
                    launchDirect();
                    finish();
                    return;
                }
                if (State.mirrorVirtualDisplay == null
                        || State.mirrorVirtualDisplay.getDisplay() == null) {
                    returnToMainActivity = false;
                    State.log("Bridge Activity 未获得有效的虚拟显示器");
                    finish();
                    return;
                }
                int mirrorDisplayId = State.mirrorVirtualDisplay.getDisplay().getDisplayId();
                String selectedAppPackage = Pref.getSelectedAppPackage();
                if (!ServiceUtils.launchPackage(BridgeActivity.this, selectedAppPackage, mirrorDisplayId)) {
                    returnToMainActivity = false;
                    stopVirtualDisplay();
                    launchDirect();
                    finish();
                    return;
                }
                State.refreshMainActivity();
                CreateVirtualDisplay.powerOffScreen();
                if (ShizukuUtils.hasPermission()) {
                    InputRouting.bindAllExternalInputToDisplay(mirrorDisplayId);
                }
                InputRouting.moveImeToExternal(mirrorDisplayId);
                displayManager = (DisplayManager) BridgeActivity.this
                        .getSystemService(Context.DISPLAY_SERVICE);
                if (displayManager == null) {
                    State.log("无法获取显示器服务，跳过显示器监听");
                    return;
                }
                if (displayListener != null) {
                    try {
                        displayManager.unregisterDisplayListener(displayListener);
                    } catch (RuntimeException ignored) {
                        // The previous surface may already have been destroyed.
                    }
                }
                displayListener = new DisplayManager.DisplayListener() {
                    @Override
                    public void onDisplayAdded(int i) {

                    }

                    @Override
                    public void onDisplayRemoved(int i) {
                        if (i == mirrorDisplayId && State.lastSingleAppDisplay == i) {
                            State.lastSingleAppDisplay = 0;
                            CreateVirtualDisplay.powerOnScreen();
                            finish();
                            State.refreshMainActivity();
                        }
                    }

                    @Override
                    public void onDisplayChanged(int i) {

                    }
                };
                try {
                    displayManager.registerDisplayListener(displayListener, null);
                } catch (RuntimeException exception) {
                    State.log("注册虚拟显示监听失败: " + exception.getMessage());
                    displayListener = null;
                }
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                if (State.mirrorVirtualDisplay != null) {
                    ImageReader replacement = null;
                    try {
                        replacement = ImageReader.newInstance(args.width, args.height, android.graphics.PixelFormat.RGBA_8888, 2);
                        State.mirrorVirtualDisplay.setSurface(replacement.getSurface());
                        if (fallbackImageReader != null) {
                            fallbackImageReader.close();
                        }
                        fallbackImageReader = replacement;
                    } catch (RuntimeException exception) {
                        if (replacement != null) {
                            replacement.close();
                        }
                        State.log("Surface 销毁后切换备用画面失败: " + exception.getMessage());
                    }
                }
            }
        });
        
        // 修改触摸事件监听器
        surfaceView.setOnTouchListener((v, event) -> {
            if (State.mirrorVirtualDisplay != null) {
                Display virtualDisplay = State.mirrorVirtualDisplay.getDisplay();
                if (virtualDisplay == null || surfaceView.getWidth() <= 0
                        || surfaceView.getHeight() <= 0) {
                    return true;
                }
                int rotation = virtualDisplay.getRotation();
                int displayId = virtualDisplay.getDisplayId();

                float x = event.getX();
                float y = event.getY();
                
                float[] adjustedCoords = adjustTouchCoordinates(x, y, rotation, 
                    args.width, args.height,
                    surfaceView.getWidth(), surfaceView.getHeight());
                
                event.setLocation(adjustedCoords[0], adjustedCoords[1]);
                
                MotionEventHidden motionEventHidden = Refine.unsafeCast(event);
                motionEventHidden.setDisplayId(displayId);
                try {
                    android.hardware.input.IInputManager inputManager = ServiceUtils.getInputManager();
                    if (inputManager != null) {
                        inputManager.injectInputEvent(event, 0);
                    }
                } catch (Exception e) {
                    Log.e("BridgeActivity", "注入触摸事件失败", e);
                }
            }
            return true;
        });
        
        setContentView(surfaceView);
    }

    private void launchDirect() {
        int id = getIntent().getIntExtra("outputDisplayId", -1);
        DisplayManager dm = getSystemService(DisplayManager.class);
        if (dm == null || id <= 0 || !com.connect_screen.mirror.job.ProjectViaMirror
                .launchDirect(this, dm.getDisplay(id))) {
            State.showErrorStatus("无法启动独立副屏，请检查显示器及所选应用");
        }
    }

    @Override
    protected void onDestroy() {
        Log.i("BridgeActivity", "BridgeActivity onDestroy");
        if (displayManager != null && displayListener != null) {
            try {
                displayManager.unregisterDisplayListener(displayListener);
            } catch (RuntimeException exception) {
                Log.w("BridgeActivity", "注销虚拟显示监听失败", exception);
            }
            displayListener = null;
            displayManager = null;
        }
        if (fallbackImageReader != null) {
            fallbackImageReader.close();
            fallbackImageReader = null;
        }
        super.onDestroy();
        if (instance == this) {
            instance = null;
        }
        if (returnToMainActivity && !isChangingConfigurations()) {
            try {
                Intent intent = new Intent(this, MirrorMainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setLaunchDisplayId(0);
                startActivity(intent, options.toBundle());
            } catch (RuntimeException exception) {
                Log.w("BridgeActivity", "返回主界面失败", exception);
            }
        }
    }
}
