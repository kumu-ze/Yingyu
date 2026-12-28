package com.connect_screen.mirror.job;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.WiredDisplayService;

public class MirrorDisplaylinkMonitor {

    private static boolean registered = false;
    private static Context registeredContext;
    private static final BroadcastReceiver usbDetachedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            android.util.Log.d("MainActivity", "received action: " + intent.getAction());
            String action = intent.getAction();
            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                MirrorDisplaylinkMonitor.onUsbDeviceDetached(device);
            }
        }
    };

    // 添加一个新的广播接收器来处理 USB 设备连接
    private static final BroadcastReceiver usbAttachedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            android.util.Log.d("MainActivity", "received action: " + intent.getAction());
            String action = intent.getAction();
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                MirrorDisplaylinkMonitor.onUsbDeviceAttached(context, device);
            }
        }
    };

    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        Context applicationContext = context.getApplicationContext();
        if (applicationContext == null) {
            applicationContext = context;
        }
        UsbManager usbManager = (UsbManager) applicationContext.getSystemService(Context.USB_SERVICE);
        if (usbManager == null) {
            State.log("无法获取 USB 服务");
            return;
        }
        if (usbManager.getDeviceList() != null) {
            for (UsbDevice usbDevice : usbManager.getDeviceList().values()) {
                handleDisplaylink(applicationContext, usbDevice);
            }
        }
        if (registered) {
            return;
        }
        try {
            // 注册 USB 设备断开广播接收器
            IntentFilter detachedFilter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
            registerReceiver(applicationContext, usbDetachedReceiver, detachedFilter);

            // 注册 USB 设备连接广播接收器
            IntentFilter attachedFilter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            registerReceiver(applicationContext, usbAttachedReceiver, attachedFilter);
            registeredContext = applicationContext;
            registered = true;
        } catch (RuntimeException exception) {
            try {
                applicationContext.unregisterReceiver(usbDetachedReceiver);
            } catch (RuntimeException ignored) {
                // The first registration may have failed before a receiver was installed.
            }
            State.log("注册 USB 监听失败: " + exception.getMessage());
        }
    }

    public static synchronized void release(Context context) {
        if (!registered) {
            return;
        }
        Context receiverContext = registeredContext != null ? registeredContext : context;
        if (receiverContext != null) {
            try {
                receiverContext.unregisterReceiver(usbDetachedReceiver);
            } catch (RuntimeException exception) {
                State.log("注销 USB 断开监听失败: " + exception.getMessage());
            }
            try {
                receiverContext.unregisterReceiver(usbAttachedReceiver);
            } catch (RuntimeException exception) {
                State.log("注销 USB 连接监听失败: " + exception.getMessage());
            }
        }
        registeredContext = null;
        registered = false;
    }

    private static void registerReceiver(Context context, BroadcastReceiver receiver,
                                          IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, null, null, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }
    public static void handleDisplaylink(Context context, UsbDevice device) {
        if (device == null) {
            return;
        }
        if (State.displaylinkDeviceName != null) {
            if (context != null) {
                UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
                if (usbManager != null
                        && usbManager.getDeviceList().get(State.displaylinkDeviceName) == null) {
                    disconnect();
                }
            }
        }
        if (device.getVendorId() == 6121 && State.displaylinkDeviceName == null) {
            State.displaylinkDeviceName = device.getDeviceName();
            State.displaylinkState.device = device;
            State.log("发现 Displaylink 设备：" + device.getProductName());
        }
        // 处理 USB 设备连接的逻辑
        if (device.getDeviceName().equals(State.displaylinkDeviceName)) {
            State.displaylinkState.virtualDisplayArgs = new VirtualDisplayArgs("DisplayLink", Pref.getDisplaylinkWidth(), Pref.getDisplaylinkHeight(), Pref.getDisplaylinkRefreshRate(), Pref.getSingleAppDpi(), Pref.getAutoRotate());
            State.startNewJob(new ProjectViaDisplaylink(device, State.displaylinkState.virtualDisplayArgs));
        }
    }
    public static void onUsbDeviceAttached(Context context, UsbDevice device) {
        if (device == null) {
            return;
        }
        handleDisplaylink(context, device);
    }

    public static void onUsbDeviceDetached(UsbDevice device) {
        if (device != null && device.getDeviceName().equals(State.displaylinkDeviceName)) {
            State.log("Displaylink设备断开：" + device.getProductName());
            disconnect();
        }
    }

    public static void disconnect() {
        State.cancelJob(ProjectViaDisplaylink.class);
        if (AutoRotateAndScaleForDisplaylink.instance != null) AutoRotateAndScaleForDisplaylink.instance.release();
        State.displaylinkState.stopVirtualDisplay();
        State.displaylinkState.destroy();
        State.lastSingleAppDisplay = 0;
        State.displaylinkDeviceName = null;
        State.displaylinkState.device = null;
        com.connect_screen.mirror.WiredDisplayService.stopProjection();
        CreateVirtualDisplay.powerOnScreen();
        CreateVirtualDisplay.restoreAspectRatio();
        InputRouting.moveImeToDefault();
        State.refreshMainActivity();
    }
}
