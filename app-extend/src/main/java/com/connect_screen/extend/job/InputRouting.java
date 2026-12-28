package com.connect_screen.extend.job;

import com.connect_screen.extend.State;
import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;

import android.hardware.input.IInputManager;
import android.hardware.input.InputManager;
import android.hardware.display.IDisplayManager;
import android.hardware.usb.UsbDevice;
import android.os.RemoteException;
import android.view.DisplayAddress;
import android.view.DisplayInfo;
import android.view.InputDevice;
import android.widget.Toast;
import android.app.Activity;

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
        if (inputDevice == null || !com.connect_screen.extend.InputDeviceCompat.isExternal(inputDevice)) {
            return;
        }
        if (displayInfo == null || inputManager == null) {
            State.log("显示器或输入服务不可用，无法绑定输入设备");
            return;
        }
        if (inputDeviceDescriptorToPortMap == null) {
            inputDeviceDescriptorToPortMap = new HashMap<>();
        }
        State.log("尝试绑定设备 " + inputDevice.getId());
        try {
            inputManager.removeUniqueIdAssociationByDescriptor(inputDevice.getDescriptor());
            inputManager.addUniqueIdAssociationByDescriptor(inputDevice.getDescriptor(), String.valueOf(displayInfo.uniqueId));
            State.log("成功更新输入设备路由: " + inputDevice.getName() + ", " + inputDevice.getDescriptor());
        } catch(Throwable e) {
            String inputPort = inputDeviceDescriptorToPortMap.get(inputDevice.getDescriptor());
            if (inputPort == null) {
                State.log("未能更新输入设备路由: " + inputDevice + ", " + e.getMessage());
            } else {
                try {
                    inputManager.removeUniqueIdAssociation(inputPort);
                    inputManager.addUniqueIdAssociation(inputPort, String.valueOf(displayInfo.uniqueId));
                    State.log("成功更新输入设备路由: " + inputDevice.getName() + ", " + inputPort + " => " + displayInfo.uniqueId);
                } catch(Throwable e2) {
                    try {
                        inputManager.removePortAssociation(inputPort);
                        int displayPort = ((DisplayAddress.Physical) displayInfo.address).getPort();
                        inputManager.addPortAssociation(inputPort, displayPort);
                        State.log("成功更新输入设备路由: " + inputDevice.getName() + ", " + inputPort + " => " + displayPort);
                    } catch(Throwable e3) {
                        State.log("改用 input port 仍然未能更新输入设备路由: " + inputDevice.getName() + ", " + e3.getMessage());
                        Activity activity = State.getCurrentActivity();
                        if (ShizukuUtils.hasPermission() && activity != null) {
                            Toast.makeText(activity, "由于操作系统版本的限制，需要点击'模拟熄屏'按钮才可以使用触摸屏", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            }
        }
    }

    public static InputDevice findInputDevice(InputManager inputManager, UsbDevice usbDevice) {
        if (inputManager == null || usbDevice == null) {
            return null;
        }
        int[] deviceIds = inputManager.getInputDeviceIds();
        if (deviceIds == null) {
            return null;
        }
        for(int inputDeviceId : deviceIds) {
            InputDevice inputDevice = inputManager.getInputDevice(inputDeviceId);
            if (inputDevice != null && com.connect_screen.extend.InputDeviceCompat.isExternal(inputDevice)
                    && inputDevice.getVendorId() == usbDevice.getVendorId()
                    && inputDevice.getProductId() == usbDevice.getProductId()) {
                return inputDevice;
            }
        }
        return null;
    }

    public static void bindAllExternalInputToDisplay(int displayId) {
        IDisplayManager displayManager = ServiceUtils.getDisplayManager();
        IInputManager inputManager = ServiceUtils.getInputManager();
        if (displayManager == null || inputManager == null) {
            State.log("系统服务不可用，无法绑定外接输入设备");
            return;
        }
        DisplayInfo displayInfo;
        try {
            displayInfo = displayManager.getDisplayInfo(displayId);
        } catch (Throwable exception) {
            State.log("读取目标显示器信息失败: " + exception.getMessage());
            return;
        }
        if (displayInfo == null) {
            State.log("目标显示器不存在，无法绑定输入设备: " + displayId);
            return;
        }
        Map<String, String> inputDeviceDescriptorToPortMap = InputRouting.getInputDeviceDescriptorToPortMap();
        int[] deviceIds;
        try {
            deviceIds = inputManager.getInputDeviceIds();
        } catch (RuntimeException exception) {
            State.log("读取输入设备列表失败: " + exception.getMessage());
            return;
        }
        if (deviceIds == null) {
            return;
        }
        for (int deviceId : deviceIds) {
            try {
                InputDevice inputDevice = inputManager.getInputDevice(deviceId);
                InputRouting.bindInputToDisplay(displayInfo, inputDevice, inputManager, inputDeviceDescriptorToPortMap);
            } catch (RuntimeException exception) {
                State.log("绑定输入设备失败: " + exception.getMessage());
            }
        }
    }
}
