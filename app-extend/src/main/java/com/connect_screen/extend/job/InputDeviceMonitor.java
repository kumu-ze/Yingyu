package com.connect_screen.extend.job;

import android.app.Activity;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.view.Display;
import android.view.InputDevice;

import com.connect_screen.extend.State;

public class InputDeviceMonitor {
    private static boolean registered;

    public static synchronized void init(InputManager inputManager) {
        if (inputManager == null || registered) {
            return;
        }
        try {
            int[] deviceIds = inputManager.getInputDeviceIds();
            if (deviceIds != null) {
                for (int deviceId : deviceIds) {
                    android.view.InputDevice device = inputManager.getInputDevice(deviceId);
                    if (device != null && com.connect_screen.extend.InputDeviceCompat.isExternal(device)) {
                        State.log("初始外接设备名称: " + device.getName());
                    }
                }
            }
        } catch (RuntimeException exception) {
            State.log("读取输入设备列表失败: " + exception.getMessage());
        }
        try {
            inputManager.registerInputDeviceListener(new InputManager.InputDeviceListener() {
                @Override
                public void onInputDeviceAdded(int deviceId) {
                    if (State.lastSingleAppDisplay > 0) {
                        Activity mainActivity = State.getCurrentActivity();
                        if (mainActivity != null) {
                            InputManager currentInputManager = (InputManager) mainActivity.getSystemService(Context.INPUT_SERVICE);
                            DisplayManager displayManager = (DisplayManager) mainActivity.getSystemService(Context.DISPLAY_SERVICE);
                            if (currentInputManager == null || displayManager == null) {
                                return;
                            }
                            Display display = displayManager.getDisplay(State.lastSingleAppDisplay);
                            InputDevice inputDevice = currentInputManager.getInputDevice(deviceId);
                            if (display != null && inputDevice != null) {
                                State.log("onInputDeviceAdded: " + inputDevice.getName());
                                State.startNewJob(new BindInputToDisplay(inputDevice, display));
                            }
                        }
                    }
                }

                @Override
                public void onInputDeviceRemoved(int deviceId) {

                }

                @Override
                public void onInputDeviceChanged(int deviceId) {

                }
            }, null);
            registered = true;
        } catch (RuntimeException exception) {
            State.log("注册输入设备监听失败: " + exception.getMessage());
        }
    }
}
