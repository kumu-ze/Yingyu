package com.connect_screen.extend.shizuku;

import android.content.Context;
import android.content.Intent;
import android.hardware.display.IDisplayManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import android.os.RemoteException;
import android.view.Display;

import androidx.annotation.Keep;

import rikka.shizuku.SystemServiceHelper;

public class UserService extends IUserService.Stub  {
    private Context context;
    private final com.connect_screen.shared.VolumeWake volumeWake = new com.connect_screen.shared.VolumeWake();

    public UserService() {
        Log.i("UserService", "constructor");
    }

    @Keep
    public UserService(Context context) {
        this.context = context;
        Log.i("UserService", "constructor with Context: context=" + context.toString());
    }
    
    /**
     * Reserved destroy method
     */
    @Override
    public void destroy() {
        Log.i("UserService", "destroy");
        setScreenPower(SurfaceControl.POWER_MODE_NORMAL);
        System.exit(0);
    }

    @Override
    public void exit() {
        destroy();
    }

    @Override
    public String fetchLogs() throws RemoteException {
        // Only collect projection diagnostics. Do not export the system-wide log or write Downloads.
        try {
            Process process = new ProcessBuilder("logcat", "-d", "-t", "600", "-s",
                    "ConnectScreen:I", "PanelPower:I", "WiredDisplayService:W", "BridgeActivity:W",
                    "MirrorActivity:W", "TouchscreenActivity:W").start();
            try (java.io.BufferedReader log = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream()))) {
                StringBuilder text = new StringBuilder();
                String line;
                while ((line = log.readLine()) != null) {
                    text.append(line).append("\n");
                    if (text.length() > 64000) text.delete(0, text.length() - 64000);
                }
                return text.toString();
            } finally {
                process.destroy();
            }
        } catch (java.io.IOException failure) {
            throw new RemoteException("无法读取投屏日志");
        }
    }

    @Override
    public String executeCommand(String command) throws RemoteException {
        try {
            Process process = Runtime.getRuntime().exec("dumpsys input");
            java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream()));
            
            StringBuilder output = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
            }
            
            reader.close();
            process.waitFor();
            
            return output.toString();
        } catch (Exception e) {
            Log.e("UserService", "execute command failed: " + command, e);
            throw new RemoteException("Failed to execute command: " + command + " " + e.getMessage());
        }
    }

    private final com.connect_screen.shared.PanelPower panel =
            new com.connect_screen.shared.PanelPower(blank -> {
                IBinder token = SurfaceControl.getBuiltInDisplay();
                return token != null && SurfaceControl.setDisplayPowerMode(token,
                        blank ? SurfaceControl.POWER_MODE_OFF : SurfaceControl.POWER_MODE_NORMAL);
            }, volumeWake::stop);

    @Override public synchronized boolean blankInternalDisplay(IBinder client) throws RemoteException {
        if (!panel.blank(client)) return false;
        startListenVolumeKey();
        return true;
    }

    @Override public synchronized boolean setScreenPower(int mode) {
        if (mode != SurfaceControl.POWER_MODE_NORMAL) return false;
        if (!panel.restore()) return false;
        stopListenVolumeKey();
        return true;
    }

    @Override public boolean isPanelBlank() {
        return panel.isBlank();
    }

    private void startListenVolumeKey() {
        volumeWake.start(() -> {
            if (!setScreenPower(SurfaceControl.POWER_MODE_NORMAL)) return;
            if (context != null) {
                Intent exit = new Intent("com.connect_screen.extend.EXIT_PURE_BLACK");
                exit.setPackage("com.connect_screen.extend");
                context.sendBroadcast(exit);
            }
        });
    }

    @Override public void stopListenVolumeKey() {
        volumeWake.stop();
    }
}
