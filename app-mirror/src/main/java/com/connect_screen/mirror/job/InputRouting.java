package com.connect_screen.mirror.job;


import android.content.Context;
import android.hardware.display.IDisplayManager;
import android.hardware.input.IInputManager;
import android.hardware.input.InputManager;
import android.hardware.usb.UsbDevice;
import android.os.RemoteException;
import android.view.Display;
import android.view.DisplayAddress;
import android.view.DisplayInfo;
import android.view.IWindowManager;
import android.view.InputDevice;
import android.widget.Toast;

import com.connect_screen.mirror.Pref;
import com.connect_screen.mirror.State;
import com.connect_screen.mirror.shizuku.ServiceUtils;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import java.util.HashMap;
import java.util.Map;

public class InputRouting {
    public static Map<String, String> getInputDeviceDescriptorToPortMap() {
        if (State.userService == null) {
            State.log("user service 未启动，无法获取输入设备 descriptor -> port 的映射");
            return new HashMap<>();
        }
        Map<String, String> map = new HashMap<>();
        try {
            String inputDump = State.userService.executeCommand("dumpsys input");
            if (inputDump == null || inputDump.isEmpty()) {
                State.log("dumpsys input 返回为空，无法获取输入设备端口");
                return map;
            }
            String[] lines = inputDump.split("\n");
            String lastDescriptor = "";
            for (String line : lines) {
                if (line == null) {
                    continue;
                }
                line = line.trim();
                if (line.startsWith("Descriptor:")) {
                    lastDescriptor = line.substring("Descriptor:".length()).trim();
                }
                if (line.startsWith("Location:")) {
                    String inputPort = line.substring("Location:".length()).trim();
                    if (!lastDescriptor.isEmpty() && !inputPort.isEmpty()) {
                        map.put(lastDescriptor, inputPort);
                    }
                }
            }
        } catch (RemoteException ex) {
            State.log("读取输入设备端口失败: " + ex.getMessage());
        } catch (RuntimeException ex) {
            State.log("解析输入设备端口失败: " + ex.getMessage());
        }
        return map;
    }

    public static void bindInputToDisplay(DisplayInfo displayInfo, InputDevice inputDevice, IInputManager inputManager, Map<String, String> inputDeviceDescriptorToPortMap) {
        if (displayInfo == null || inputDevice == null || inputManager == null) {
            State.log("显示器、输入设备或输入服务不可用，无法绑定输入设备");
            return;
        }
        if (!com.connect_screen.mirror.InputDeviceCompat.isExternal(inputDevice)) {
            return;
        }
        if (inputDeviceDescriptorToPortMap == null) {
            inputDeviceDescriptorToPortMap = new HashMap<>();
        }
        String descriptor = inputDevice.getDescriptor();
        String displayUniqueId = String.valueOf(displayInfo.uniqueId);
        State.log("尝试绑定设备 " + inputDevice.getId());
        Throwable descriptorError = null;
        if (descriptor != null && !descriptor.trim().isEmpty()) {
            try {
                inputManager.removeUniqueIdAssociationByDescriptor(descriptor);
                inputManager.addUniqueIdAssociationByDescriptor(descriptor, displayUniqueId);
                State.log("成功更新输入设备路由: " + inputDevice.getName() + ", " + descriptor);
                return;
            } catch (Throwable exception) {
                descriptorError = exception;
            }
        }

        String inputPort = inputDeviceDescriptorToPortMap.get(descriptor);
        if (inputPort == null || inputPort.trim().isEmpty()) {
            State.log("未能更新输入设备路由: " + inputDevice + ", "
                    + (descriptorError == null ? "设备 descriptor 为空" : descriptorError.getMessage()));
            return;
        }
        try {
            inputManager.removeUniqueIdAssociation(inputPort);
            inputManager.addUniqueIdAssociation(inputPort, displayUniqueId);
            State.log("成功更新输入设备路由: " + inputDevice.getName() + ", "
                    + inputPort + " => " + displayInfo.uniqueId);
            return;
        } catch (Throwable ignored) {
            // Older Android versions may only support physical-port associations.
        }

        if (!(displayInfo.address instanceof DisplayAddress.Physical)) {
            State.log("目标显示器没有物理端口地址，无法继续绑定输入设备: " + displayInfo.uniqueId);
            showTouchRoutingWarning();
            return;
        }
        try {
            inputManager.removePortAssociation(inputPort);
            int displayPort = ((DisplayAddress.Physical) displayInfo.address).getPort();
            inputManager.addPortAssociation(inputPort, displayPort);
            State.log("成功更新输入设备路由: " + inputDevice.getName() + ", "
                    + inputPort + " => " + displayPort);
        } catch (Throwable exception) {
            State.log("改用 input port 仍然未能更新输入设备路由: "
                    + inputDevice.getName() + ", " + exception.getMessage());
            showTouchRoutingWarning();
        }
    }

    public static InputDevice findInputDevice(InputManager inputManager, UsbDevice usbDevice) {
        if (inputManager == null || usbDevice == null) {
            return null;
        }
        try {
            int[] deviceIds = inputManager.getInputDeviceIds();
            if (deviceIds == null) {
                return null;
            }
            for (int inputDeviceId : deviceIds) {
                InputDevice inputDevice = inputManager.getInputDevice(inputDeviceId);
                if (inputDevice != null && com.connect_screen.mirror.InputDeviceCompat.isExternal(inputDevice)
                        && inputDevice.getVendorId() == usbDevice.getVendorId()
                        && inputDevice.getProductId() == usbDevice.getProductId()) {
                    return inputDevice;
                }
            }
        } catch (RuntimeException exception) {
            State.log("查找输入设备失败: " + exception.getMessage());
        }
        return null;
    }

    public static void bindAllExternalInputToDisplay(int displayId) {
        if (!shouldBind()) {
            State.log("跳过绑定外设到显示器: " + displayId);
            return;
        }
        IDisplayManager displayManager = ServiceUtils.getDisplayManager();
        IInputManager inputManager = ServiceUtils.getInputManager();
        if (displayManager == null || inputManager == null) {
            State.log("系统服务不可用，无法绑定外接输入设备");
            return;
        }
        DisplayInfo displayInfo;
        int[] deviceIds;
        try {
            displayInfo = displayManager.getDisplayInfo(displayId);
            deviceIds = inputManager.getInputDeviceIds();
        } catch (Throwable exception) {
            State.log("读取显示器或输入设备信息失败: " + exception.getMessage());
            return;
        }
        if (displayInfo == null) {
            State.log("目标显示器不存在，无法绑定输入设备: " + displayId);
            return;
        }
        if (deviceIds == null) {
            return;
        }
        Map<String, String> inputDeviceDescriptorToPortMap = InputRouting.getInputDeviceDescriptorToPortMap();
        for (int deviceId : deviceIds) {
            InputDevice inputDevice = inputManager.getInputDevice(deviceId);
            InputRouting.bindInputToDisplay(displayInfo, inputDevice, inputManager, inputDeviceDescriptorToPortMap);
        }
    }

    private static boolean shouldBind() {
        try {
            return Pref.getAutoBindInput();
        } catch(Exception e) {
            // ignore
        }
        return true;
    }

    private static Integer previousImePolicy;

    public static void moveImeToExternal(int displayId) {
        if(!shouldMoveIme()) {
            State.log("跳过移动输入法");
            return;
        }
        try {
            IWindowManager windowManager = ServiceUtils.getWindowManager();
            if (windowManager == null) {
                State.log("窗口服务不可用，无法移动输入法");
                return;
            }
            if (previousImePolicy == null) previousImePolicy = windowManager.getDisplayImePolicy(Display.DEFAULT_DISPLAY);
            windowManager.setDisplayImePolicy(Display.DEFAULT_DISPLAY, 1);
            try {
                windowManager.setDisplayImePolicy(displayId, 0);
            } catch (Throwable e) {
                moveImeToDefault();
                State.log("在此屏幕显示输入法，设置失败" + e);
            }
        } catch(Throwable e) {
            State.log("移动输入法失败: " + e);
        }
    }

    private static boolean shouldMoveIme() {
        try {
            return Pref.getAutoMoveIme();
        } catch(Exception e) {
            // ignore
        }
        return true;
    }

    public static void moveImeToDefault() {
        if (previousImePolicy == null || !ShizukuUtils.hasPermission()) {
            return;
        }
        try {
            IWindowManager windowManager = ServiceUtils.getWindowManager();
            if (windowManager == null) {
                State.log("窗口服务不可用，无法恢复默认输入法策略");
                return;
            }
            if (windowManager.getDisplayImePolicy(Display.DEFAULT_DISPLAY) == 1) {
                windowManager.setDisplayImePolicy(Display.DEFAULT_DISPLAY, previousImePolicy);
            }
            previousImePolicy = null;
        } catch (Throwable exception) {
            State.log("恢复默认输入法策略失败: " + exception.getMessage());
        }
    }

    private static void showTouchRoutingWarning() {
        try {
            Context context = State.getContext();
            if (ShizukuUtils.hasPermission() && context != null) {
                Toast.makeText(context, "由于操作系统版本的限制，需要点击'模拟熄屏'按钮才可以使用触摸屏", Toast.LENGTH_SHORT).show();
            }
        } catch (RuntimeException exception) {
            State.log("显示输入设备提示失败: " + exception.getMessage());
        }
    }
}
