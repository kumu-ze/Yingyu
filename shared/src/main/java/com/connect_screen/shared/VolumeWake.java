package com.connect_screen.shared;

import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** One volume-key listener per blanking session. Never log or store input events. */
public final class VolumeWake {
    private Thread worker;
    private Process process;

    public synchronized void start(Runnable wake) {
        if (worker != null) return;
        worker = new Thread(() -> {
            Process local = null;
            try {
                local = new ProcessBuilder("getevent").start();
                synchronized (this) {
                    if (worker != Thread.currentThread()) return;
                    process = local;
                }
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(local.getInputStream()))) {
                    String line;
                    while (!Thread.currentThread().isInterrupted() && (line = reader.readLine()) != null) {
                        if (line.endsWith("0001 0072 00000001") || line.endsWith("0001 0073 00000001")) {
                            wake.run();
                            return;
                        }
                    }
                }
            } catch (Exception failure) {
                if (!Thread.currentThread().isInterrupted()) Log.w("PanelPower", "音量键唤醒不可用", failure);
            } finally {
                if (local != null) local.destroyForcibly();
                synchronized (this) {
                    if (worker == Thread.currentThread()) {
                        worker = null;
                        process = null;
                    }
                }
            }
        }, "VolumeWake");
        worker.start();
    }

    public synchronized void stop() {
        if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        if (process != null) process.destroyForcibly();
        worker = null;
        process = null;
    }
}
