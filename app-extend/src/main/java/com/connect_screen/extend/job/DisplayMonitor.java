package com.connect_screen.extend.job;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.IAudioService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;

import com.connect_screen.extend.BridgePref;
import com.connect_screen.extend.State;
import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;

import java.util.List;

public class DisplayMonitor {
    private static boolean registered = false;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static synchronized void init(DisplayManager displayManager) {
        if (displayManager == null) {
            return;
        }
        try {
            Display[] displays = displayManager.getDisplays();
            if (displays != null) {
                for (Display display : displays) {
                    handleNewDisplay(display);
                }
            }
        } catch (RuntimeException exception) {
            State.log("读取显示器列表失败: " + exception.getMessage());
        }
        if (registered) {
            return;
        }
        try {
            displayManager.registerDisplayListener(new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    State.log("新增显示器，displayId: " + displayId);
                    Display display = displayManager.getDisplay(displayId);
                    if (display != null) {
                        handleNewDisplay(display);
                    }
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    State.log("移除显示器，displayId: " + displayId);
                    if (displayId == State.bridgeDisplayId) {
                        com.connect_screen.extend.BridgeActivity.stopVirtualDisplay();
                    }
                    if (displayId == State.lastSingleAppDisplay) {
                        State.lastSingleAppDisplay = 0;
                        if (State.isInPureBlackActivity != null) State.isInPureBlackActivity.finish();
                    }
                    if (State.floatingButtonService != null) {
                        State.floatingButtonService.onDisplayRemoved(displayId);
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    // 显示器状态变化时的处理
                    if (State.floatingButtonService != null) {
                        State.floatingButtonService.onDisplayChanged(displayId);
                    }
                }
            }, null);
            registered = true;
        } catch (RuntimeException exception) {
            State.log("注册显示器监听失败: " + exception.getMessage());
        }
    }

    private static void handleNewDisplay(Display display) {
        if (display == null) {
            return;
        }
        if (display.getDisplayId() == Display.DEFAULT_DISPLAY || !display.isValid()
                || display.getDisplayId() == State.getBridgeVirtualDisplayId()
                || (display.getFlags() & Display.FLAG_PRIVATE) != 0
                || "独立副屏".equals(display.getName()) || CreateVirtualDisplay.isCreating) {
            return;
        }
        Context context = State.getCurrentActivity();
        if (context == null) {
            return;
        }
        handleAutoOpenLastApp(context, display);
        handleDisableUsbAudio(context);
    }

    private static void handleDisableUsbAudio(Context context) {
        if (context == null || !ShizukuUtils.hasPermission()) {
            return;
        }
        boolean isDisabled = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getBoolean("usb_audio_disabled", false);
        if (!isDisabled) {
            return;
        }
        IAudioService audioService = ServiceUtils.getAudioManager();
        if (audioService == null) {
            State.log("无法连接音频服务，跳过禁用 USB 音频");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                List<AudioDeviceAttributes> devices = audioService.getDevicesForAttributes(
                        new AudioAttributes.Builder().build());
                if (devices == null) {
                    return;
                }
                for (AudioDeviceAttributes device : devices) {
                    if (device != null && device.getType() == AudioDeviceInfo.TYPE_HDMI) {
                        try {
                            audioService.setWiredDeviceConnectionState(device, 0, "com.android.shell");
                            State.log("禁用音频输出设备：" + device);
                        } catch (Throwable e) {
                            State.log("禁用音频输出设备失败: " + e);
                        }
                    }
                }
            } else {
                AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (audioManager == null) {
                    return;
                }
                AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                if (devices == null) {
                    return;
                }
                for (AudioDeviceInfo device : devices) {
                    if (device == null) {
                        continue;
                    }
                    String address = getAudioDeviceAddress(device);
                    if (address == null) continue;
                    if (device.getType() == AudioDeviceInfo.TYPE_HDMI) {
                        try {
                            audioService.setWiredDeviceConnectionState(device.getType(), 0,
                                    address, "", "com.android.shell");
                            State.log("禁用音频输出设备：" + device.getType() + ", " + device.getProductName());
                        } catch (Throwable e) {
                            State.log("禁用音频输出设备失败: " + e);
                        }
                    } else if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        try {
                            audioService.setWiredDeviceConnectionState(device.getType(), 1,
                                    address, "", "com.android.shell");
                            State.log("启用音频输出设备：" + device.getType() + ", " + device.getProductName());
                        } catch (Throwable e) {
                            State.log("启用音频输出设备失败: " + e);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            State.log("读取音频输出设备失败: " + e);
        }
    }

    private static String getAudioDeviceAddress(AudioDeviceInfo device) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) return device.getAddress();
        try {
            return (String) AudioDeviceInfo.class.getMethod("getAddress").invoke(device);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            State.log("系统不支持读取此音频设备地址，跳过自动切换");
            return null;
        }
    }
    private static void handleAutoOpenLastApp(Context context, Display display) {
        if (context == null || display == null) {
            return;
        }
        final int displayId = display.getDisplayId();
        final String displayName = display.getName();
        SharedPreferences appPreferences = context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE);
        boolean autoBridge = appPreferences.getBoolean("AUTO_BRIDGE_" + displayName, false);
        if (displayId == State.bridgeDisplayId) return;
        if (ShizukuUtils.hasPermission() && autoBridge) {
            BridgePref.load(context);
            MAIN_HANDLER.postDelayed(() -> {
                Display currentDisplay = getDisplay(context, displayId);
                if (currentDisplay == null) {
                    return;
                }
                DisplayMetrics metrics = new DisplayMetrics();
                currentDisplay.getMetrics(metrics);
                State.startNewJob(new ProjectViaBridge(currentDisplay, new VirtualDisplayArgs("桥接屏幕", currentDisplay.getWidth(), currentDisplay.getHeight(), (int) currentDisplay.getRefreshRate(), metrics.densityDpi, BridgePref.rotatesWithContent)));
            }, 500);
            return;
        }
        boolean autoOpen = appPreferences.getBoolean("AUTO_OPEN_LAST_APP_" + displayName, false);
        if (!autoOpen) {
            return;
        }
        String lastPackageName = appPreferences.getString("LAST_PACKAGE_NAME", null);
        if (lastPackageName == null) {
            return;
        }
        State.log("尝试自动打开显示器 " + displayName + " 上投屏的应用 " + lastPackageName);
        MAIN_HANDLER.postDelayed(() -> {
            if (getDisplay(context, displayId) != null) {
                ServiceUtils.launchPackage(context, lastPackageName, displayId);
            }
        }, 500);
    }

    private static Display getDisplay(Context context, int displayId) {
        DisplayManager displayManager =
                (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        return displayManager == null ? null : displayManager.getDisplay(displayId);
    }
}
