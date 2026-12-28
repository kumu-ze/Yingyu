package com.connect_screen.mirror.job;


import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.IAudioService;
import android.os.Build;
import android.view.Display;
import android.view.Surface;

import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.shizuku.ServiceUtils;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import java.util.HashMap;
import java.util.List;

public class MirrorDisplayMonitor {
    private static boolean registered = false;
    private static DisplayManager registeredDisplayManager;
    private static DisplayManager.DisplayListener displayListener;

    public static synchronized void init(DisplayManager displayManager) {
        if (displayManager == null) {
            return;
        }
        if (registered) {
            return;
        }
        try {
            DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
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
                    if (State.floatingButtonService != null) State.floatingButtonService.onDisplayRemoved(displayId);
                    if (displayId == outputId) {
                        outputId = -1;
                        State.log("外屏已断开，正在恢复主屏");
                        endSession();
                    } else if (displayId > 0 && displayId == State.getMirrorVirtualDisplayId()) {
                        State.log("系统已移除投屏显示器，正在恢复主屏");
                        endSession();
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId == outputId) State.refreshMainActivity();
                    if (State.floatingButtonService != null) {
                        State.floatingButtonService.onDisplayChanged(displayId);
                    }
                }
            };
            displayManager.registerDisplayListener(listener, null);
            registeredDisplayManager = displayManager;
            displayListener = listener;
            registered = true;
            rescan();
        } catch (RuntimeException exception) {
            State.log("注册显示器监听失败: " + exception.getMessage());
        }
    }

    public static synchronized void release() {
        if (!registered) {
            return;
        }
        if (registeredDisplayManager != null && displayListener != null) {
            try {
                registeredDisplayManager.unregisterDisplayListener(displayListener);
            } catch (RuntimeException exception) {
                State.log("注销显示器监听失败: " + exception.getMessage());
            }
        }
        registeredDisplayManager = null;
        displayListener = null;
        registered = false;
        outputId = -1;
    }

    private static int outputId = -1;
    public static boolean nativeMirror;

    public static Display output() {
        return registeredDisplayManager == null || outputId < 0 ? null
                : registeredDisplayManager.getDisplay(outputId);
    }

    public static void retryIndependent() {
        if (Pref.getSingleAppMode() && !Pref.getSelectedAppPackage().isEmpty() && output() != null
                && !State.isProjecting() && !State.isJobRunning()) rescan();
    }

    public static void rescan() {
        if (registeredDisplayManager == null) return;
        Display current = output();
        if (current != null && current.isValid()) {
            connect(current);
            return;
        }
        for (Display display : registeredDisplayManager.getDisplays()) {
            handleNewDisplay(display);
            if (output() != null) break;
        }
        State.refreshMainActivity();
    }

    private static void handleNewDisplay(Display display) {
        if (display == null || !display.isValid() || display.getDisplayId() <= 0
                || output() != null || CreateVirtualDisplay.isCreating
                || display.getDisplayId() == State.getDisplaylinkVirtualDisplayId()
                || display.getDisplayId() == State.getMirrorVirtualDisplayId()
                || (display.getFlags() & Display.FLAG_PRIVATE) != 0
                || "DisplayLink".equals(display.getName()) || "Mirror".equals(display.getName())
                || "Displaylink Mirror".equals(display.getName())) return;
        try {
            android.view.DisplayHidden hidden = dev.rikka.tools.refine.Refine.unsafeCast(display);
            int type = hidden.getType();
            // External, Wi-Fi and the platform's simulated secondary displays.
            if (type != 2 && type != 3 && type != 4) return;
        } catch (RuntimeException | LinkageError unavailable) {
            if ((display.getFlags() & Display.FLAG_PRESENTATION) == 0) return;
        }
        outputId = display.getDisplayId();
        State.log("发现外屏 " + display.getName() + " · " + outputId);
        connect(display);
    }

    private static void connect(Display display) {
        Context context = State.getContext();
        if (context == null || State.isJobRunning()) return;
        if (State.isProjecting()) return;
        State.clearErrorStatus();
        State.startNewJob(new ProjectViaMirror(display));
        try { handleDisableUsbAudio(context); }
        catch (RuntimeException | LinkageError error) { State.log("无法更改 USB 音频，" + error.getMessage()); }
    }

    public static void endSession() {
        State.cancelJob(ProjectViaMirror.class);
        nativeMirror = false;
        ProjectViaMirror.dismissPresentation();
        State.lastSingleAppDisplay = 0;
        State.clearErrorStatus();
        CreateVirtualDisplay.powerOnScreen();
        CreateVirtualDisplay.restoreAspectRatio();
        com.connect_screen.mirror.BridgeActivity bridge = com.connect_screen.mirror.BridgeActivity.getInstance();
        if (bridge != null) bridge.finish();
        com.connect_screen.mirror.MirrorActivity mirror = com.connect_screen.mirror.MirrorActivity.getInstance();
        if (mirror != null) mirror.finish();
        com.connect_screen.mirror.BridgeActivity.stopVirtualDisplay();
        com.connect_screen.mirror.WiredDisplayService.stopProjection();
        InputRouting.moveImeToDefault();
        State.refreshMainActivity();
    }

    private static void handleDisableUsbAudio(Context context) {
        if (!ShizukuUtils.hasPermission()) {
            return;
        }
        boolean isDisabled = Pref.getDisableUsbAudio();
        if (!isDisabled) {
            return;
        }
        IAudioService audioManager = ServiceUtils.getAudioManager();
        if (audioManager == null) {
            State.log("无法连接音频服务，跳过禁用 USB 音频");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            List<AudioDeviceAttributes> devices = audioManager.getDevicesForAttributes(new AudioAttributes.Builder().build());
            if (devices == null) {
                return;
            }
            for (AudioDeviceAttributes device : devices) {
                if (device != null && device.getType() == AudioDeviceInfo.TYPE_HDMI) {
                    try {
                        audioManager.setWiredDeviceConnectionState(device, 0, "com.android.shell");
                        State.log("禁用音频输出设备：" + device);
                    } catch(Throwable e) {
                        State.log("禁用音频输出设备失败: " + e);
                    }
                }
            }
        } else {
            AudioManager audioManager2 = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (audioManager2 == null) {
                return;
            }
            AudioDeviceInfo[] devices = audioManager2.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            if (devices == null) {
                return;
            }
            for (AudioDeviceInfo device : devices) {
                if (device == null) {
                    continue;
                }
                if (device.getType() == AudioDeviceInfo.TYPE_HDMI) {
                    try {
                        audioManager.setWiredDeviceConnectionState(device.getType(), 0, device.getAddress(), "", "com.android.shell");
                        State.log("禁用音频输出设备：" + device.getType() + ", " + device.getProductName());
                    } catch(Throwable e) {
                        State.log("禁用音频输出设备失败: " + e);
                    }
                } else if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    try {
                        audioManager.setWiredDeviceConnectionState(device.getType(), 1, device.getAddress(), "", "com.android.shell");
                        State.log("启用音频输出设备：" + device.getType() + ", " + device.getProductName());
                    } catch(Throwable e) {
                        State.log("启用音频输出设备失败: " + e);
                    }
                }
            }
        }
    }
}
