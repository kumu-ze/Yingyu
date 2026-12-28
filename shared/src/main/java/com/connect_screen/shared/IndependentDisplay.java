package com.connect_screen.shared;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.IDisplayManager;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import java.lang.reflect.Constructor;

public final class IndependentDisplay {
    private IndependentDisplay() {}

    public static VirtualDisplay create(Context context, IDisplayManager manager, String name,
            int width, int height, int dpi, int refreshRate, boolean rotate, Surface surface) {
        if (context == null || width <= 0 || height <= 0 || dpi <= 0
                || surface == null || !surface.isValid()) {
            throw new IllegalArgumentException("副屏尺寸、DPI 或输出画面无效");
        }
        if (name == null || name.trim().isEmpty()) name = "映屿";
        int sdk = Build.VERSION.SDK_INT;
        if (manager != null) {
            try {
                return createTrusted(manager, name, width, height, dpi, refreshRate, surface,
                        DisplayPolicy.independentFlags(sdk, rotate, false));
            } catch (Exception | LinkageError failure) {
                Log.w("ConnectScreen", "系统拒绝增强副屏，尝试应用自有副屏", failure);
            }
        }
        // Do not consume a screen-capture grant to create an independent display.
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        if (dm == null) throw new IllegalStateException("无法连接显示服务");
        VirtualDisplay display = dm.createVirtualDisplay(name, width, height, dpi, surface,
                DisplayPolicy.independentFlags(sdk, rotate, true));
        if (display == null || display.getDisplay() == null) {
            if (display != null) display.release();
            throw new IllegalStateException("系统拒绝创建独立副屏");
        }
        return display;
    }

    @android.annotation.SuppressLint("NewApi")
    private static VirtualDisplay createTrusted(IDisplayManager manager, String name,
            int width, int height, int dpi, int refreshRate, Surface surface, int flags) {
        VirtualDisplayConfig config = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            config = new VirtualDisplayConfig.Builder(
                    name,
                    width, height, dpi)
                    .setSurface(surface)
                    .setFlags(flags)
                    .setRequestedRefreshRate(refreshRate)
                    .build();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11-13 exposes this builder only through the hidden API used by Shizuku.
            try {
                Class<?> builderType = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
                Object builder = builderType.getConstructor(String.class, int.class, int.class, int.class)
                        .newInstance(name, width,
                                height, dpi);
                builderType.getMethod("setSurface", Surface.class).invoke(builder, surface);
                builderType.getMethod("setFlags", int.class).invoke(builder, flags);
                // This guarded Shizuku path intentionally uses the pre-public API type.
                VirtualDisplayConfig legacyConfig = (VirtualDisplayConfig) builderType.getMethod("build").invoke(builder);
                config = legacyConfig;
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("系统不支持此虚拟显示器配置", exception);
            }
        } else {
            // config = null
        }
        IVirtualDisplayCallback callback = new Callback();
        int id = Build.VERSION.SDK_INT >= 30
                ? manager.createVirtualDisplay(config, callback, null, "com.android.shell")
                : manager.createVirtualDisplay(callback, null, "com.android.shell",
                        name, width, height, dpi, surface, flags, name);
        if (id < 0) throw new IllegalStateException("系统拒绝创建增强副屏");
        try {
            return wrap(config, callback, id, surface);
        } catch (Exception | LinkageError failure) {
            try { manager.releaseVirtualDisplay(callback); }
            catch (Exception | LinkageError release) { failure.addSuppressed(release); }
            throw new IllegalStateException("无法取得副屏对象", failure);
        }
    }

    @android.annotation.SuppressLint("NewApi")
    private static VirtualDisplay wrap(VirtualDisplayConfig config, IVirtualDisplayCallback callback,
            int displayId, Surface surface) {
        VirtualDisplay virtualDisplay = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            virtualDisplay = DisplayManagerGlobal.getInstance().createVirtualDisplayWrapper(config, callback, displayId);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            virtualDisplay = DisplayManagerGlobal.getInstance().createVirtualDisplayWrapper(config, null, callback, displayId);
        } else {
            try {
                DisplayManagerGlobal displayManagerGlobal = DisplayManagerGlobal.getInstance();
                Class<?> virtualDisplayClass = VirtualDisplay.class;
                Constructor<?> constructor = virtualDisplayClass.getDeclaredConstructor(
                        DisplayManagerGlobal.class,
                        Display.class,
                        IVirtualDisplayCallback.class,
                        Surface.class
                );
                constructor.setAccessible(true);
                Display display = displayManagerGlobal.getRealDisplay(displayId);
                if (display == null) {
                    throw new IllegalStateException("创建虚拟显示器后无法获取 Display 对象");
                }
                virtualDisplay = (VirtualDisplay) constructor.newInstance(
                        displayManagerGlobal,
                        display,
                        callback,
                        surface
                );
            } catch(ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }
        if (virtualDisplay == null || virtualDisplay.getDisplay() == null) {
            throw new IllegalStateException("无法创建虚拟显示器包装对象");
        }
        return virtualDisplay;
    }

    private static final class Callback extends IVirtualDisplayCallback.Stub {
        public void onPaused() {}
        public void onResumed() {}
        public void onStopped() {}
    }
}
