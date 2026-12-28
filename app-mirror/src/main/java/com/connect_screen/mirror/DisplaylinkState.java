package com.connect_screen.mirror;

import android.hardware.display.VirtualDisplay;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import com.displaylink.manager.NativeDriver;
import com.displaylink.manager.NativeDriverListener;
import com.displaylink.manager.display.MonitorInfo;
import com.connect_screen.mirror.job.VirtualDisplayArgs;

public class DisplaylinkState {
    public UsbDevice device;
    public UsbDeviceConnection usbConnection;
    public UsbDevice displaylinkDevice2;
    public UsbDeviceConnection displaylinkConnection2;
    public volatile NativeDriver nativeDriver;
    public NativeDriverListener nativeDriverListener;
    public volatile long encoderId = 0;
    public MonitorInfo monitorInfo;
    public ImageReader imageReader;
    public VirtualDisplayArgs virtualDisplayArgs = new VirtualDisplayArgs();
    private VirtualDisplay virtualDisplay;
    public HandlerThread handlerThread;
    public Handler handler;
    public float frameDuration = -1;
    private ImageReader fallbackImageReader;

    public void stopHandlerThread() {
        HandlerThread thread;
        synchronized (this) {
            thread = handlerThread;
            handler = null;
            handlerThread = null;
        }
        if (thread != null) {
            thread.quitSafely();
            if (Thread.currentThread() != thread) {
                try {
                    thread.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    public void stopImageReader() {
        ImageReader reader;
        synchronized (this) {
            reader = imageReader;
            imageReader = null;
        }
        if (reader != null) {
            try {
                reader.setOnImageAvailableListener(null, null);
            } catch (RuntimeException ignored) {
                // The reader may already be closing.
            }
            try {
                reader.close();
            } catch (RuntimeException exception) {
                State.log("关闭 Displaylink ImageReader 失败: " + exception.getMessage());
            }
        }
    }

    public void createdVirtualDisplay(VirtualDisplay virtualDisplay) {
        if (virtualDisplay == null) {
            State.log("创建 Displaylink 虚拟显示器失败：对象为空");
            return;
        }
        try {
            if (virtualDisplay.getDisplay() == null) {
                State.log("创建 Displaylink 虚拟显示器失败：显示器对象为空");
                virtualDisplay.release();
                return;
            }
        } catch (RuntimeException exception) {
            State.log("检查 Displaylink 虚拟显示器失败: " + exception.getMessage());
            try {
                virtualDisplay.release();
            } catch (RuntimeException ignored) {
                // The display may already be invalid.
            }
            return;
        }

        VirtualDisplay previousDisplay;
        ImageReader previousFallback;
        synchronized (this) {
            previousDisplay = this.virtualDisplay;
            previousFallback = this.fallbackImageReader;
            this.virtualDisplay = virtualDisplay;
            this.fallbackImageReader = null;
        }
        closeImageReader(previousFallback);
        if (previousDisplay != null && previousDisplay != virtualDisplay) {
            try {
                previousDisplay.release();
            } catch (RuntimeException exception) {
                State.log("释放旧 Displaylink 虚拟显示器失败: " + exception.getMessage());
            }
        }
    }

    public synchronized VirtualDisplay getVirtualDisplay() {
        return virtualDisplay;
    }

    public synchronized void setVirtualDisplaySurface(Surface surface) {
        if (virtualDisplay == null || surface == null) {
            return;
        }
        try {
            if (!surface.isValid()) {
                return;
            }
            virtualDisplay.setSurface(surface);
            closeFallbackImageReader();
        } catch (RuntimeException exception) {
            State.log("更新 Displaylink 虚拟显示器 Surface 失败: " + exception.getMessage());
        }
    }

    public void stopVirtualDisplay() {
        VirtualDisplay display;
        ImageReader fallback;
        synchronized (this) {
            display = virtualDisplay;
            virtualDisplay = null;
            fallback = fallbackImageReader;
            fallbackImageReader = null;
        }
        if (display != null) {
            try {
                display.release();
            } catch (RuntimeException ignored) {
                // The system may have released the display already.
            }
        }
        closeImageReader(fallback);
    }

    public void destroy() {
        VirtualDisplay currentDisplay;
        ImageReader previousFallback;
        synchronized (this) {
            currentDisplay = virtualDisplay;
            previousFallback = fallbackImageReader;
            fallbackImageReader = null;
        }

        ImageReader replacement = null;
        if (currentDisplay != null) {
            try {
                replacement = ImageReader.newInstance(1920, 1080, android.graphics.PixelFormat.RGBA_8888, 2);
                currentDisplay.setSurface(replacement.getSurface());
                synchronized (this) {
                    if (virtualDisplay == currentDisplay) {
                        fallbackImageReader = replacement;
                        replacement = null;
                    }
                }
            } catch (RuntimeException exception) {
                State.log("切换 Displaylink 备用画面失败: " + exception.getMessage());
            } finally {
                closeImageReader(replacement);
            }
        }
        closeImageReader(previousFallback);

        NativeDriver currentNativeDriver;
        UsbDevice currentDevice;
        UsbDevice currentDevice2;
        UsbDeviceConnection currentUsbConnection;
        UsbDeviceConnection currentConnection2;
        synchronized (this) {
            monitorInfo = null;
            encoderId = 0;
            currentNativeDriver = nativeDriver;
            nativeDriver = null;
            currentDevice = device;
            currentDevice2 = displaylinkDevice2;
            displaylinkDevice2 = null;
            currentUsbConnection = usbConnection;
            usbConnection = null;
            currentConnection2 = displaylinkConnection2;
            displaylinkConnection2 = null;
            nativeDriverListener = null;
            frameDuration = -1;
        }
        stopHandlerThread();
        stopImageReader();
        if (currentNativeDriver != null) {
            State.log("停止 nativeDriver");
            try {
                if (currentDevice != null) {
                    currentNativeDriver.usbDeviceDetached(currentDevice.getDeviceName());
                }
                if (currentDevice2 != null) {
                    currentNativeDriver.usbDeviceDetached(currentDevice2.getDeviceName());
                }
            } catch (RuntimeException exception) {
                State.log("停止 nativeDriver 设备连接失败: " + exception.getMessage());
            }
            try {
                currentNativeDriver.destroy();
            } catch (RuntimeException exception) {
                State.log("销毁 nativeDriver 失败: " + exception.getMessage());
            }
        }
        if (currentUsbConnection != null) {
            try {
                currentUsbConnection.close();
            } catch (RuntimeException exception) {
                State.log("关闭 Displaylink USB 连接失败: " + exception.getMessage());
            }
        }
        if (currentConnection2 != null) {
            try {
                currentConnection2.close();
            } catch (RuntimeException exception) {
                State.log("关闭第二个 Displaylink USB 连接失败: " + exception.getMessage());
            }
        }
    }

    private synchronized void closeFallbackImageReader() {
        ImageReader reader = fallbackImageReader;
        fallbackImageReader = null;
        closeImageReader(reader);
    }

    private void closeImageReader(ImageReader reader) {
        if (reader != null) {
            try {
                reader.close();
            } catch (RuntimeException exception) {
                State.log("关闭 Displaylink 备用 ImageReader 失败: " + exception.getMessage());
            }
        }
    }
}
