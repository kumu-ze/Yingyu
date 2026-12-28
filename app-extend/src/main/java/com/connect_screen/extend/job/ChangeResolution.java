package com.connect_screen.extend.job;

import android.app.Activity;
import android.graphics.Point;
import android.view.IWindowManager;

import androidx.appcompat.app.AlertDialog;

import com.connect_screen.extend.State;
import com.connect_screen.extend.shizuku.ServiceUtils;

public class ChangeResolution implements Job {
    private final AcquireShizuku acquireShizuku = new AcquireShizuku();
    private final int displayId;
    private final int width;
    private final int height;
    private int oldWidth;
    private int oldHeight;
    private volatile boolean confirmed = false;
    private boolean sleep1 = false;
    private boolean requestedConfirmation = false;
    private Thread timeoutThread;
    private AlertDialog dialog;

    public ChangeResolution(int displayId, int width, int height) {
        this.displayId = displayId;
        this.width = width;
        this.height = height;
    }
    @Override
    public void start() throws YieldException {
        acquireShizuku.start();
        if (!acquireShizuku.acquired) {
            return;
        }
        if (!sleep1) {
            sleep1 = true;
            IWindowManager wm = ServiceUtils.getWindowManager();
            if (wm == null) {
                State.log("无法连接窗口服务，无法修改分辨率");
                return;
            }
            Point baseSize = new Point();
            wm.getBaseDisplaySize(displayId, baseSize);
            oldWidth = baseSize.x;
            oldHeight = baseSize.y;
            wm.setForcedDisplaySize(displayId, width, height);
            State.resumeJobLater(2000);
            throw new YieldException("2000ms后弹窗确认");
        }
        if (!requestedConfirmation) {
            requestedConfirmation = true;
            Activity activity = State.getCurrentActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                restoreResolution();
                return;
            }
            dialog = new AlertDialog.Builder(activity)
            .setTitle("修改分辨率")
            .setMessage(String.format("是否将分辨率从 %dx%d 修改为 %dx%d?", oldWidth, oldHeight, width, height))
            .setPositiveButton("确定", (dialog, which) -> {
                ChangeResolution.this.confirmed = true;
                State.resumeJob();
            })
            .setNegativeButton("取消", (dialog, which) -> {
                State.resumeJob();
            })
            .show();
            timeoutThread = new Thread(() -> {
                try {
                    Thread.sleep(5000);
                    Activity currentActivity = State.getCurrentActivity();
                    if (currentActivity != null) {
                        currentActivity.runOnUiThread(() -> {
                            if (dialog != null && dialog.isShowing()) {
                                dialog.dismiss();
                            }
                            State.resumeJob();
                        });
                    } else {
                        State.resumeJob();
                    }
                } catch (InterruptedException e) {
                    // ignore
                }
            });
            timeoutThread.start();
            throw new YieldException("等待确认新的分辨率");
        }
        if (timeoutThread != null) {
            timeoutThread.interrupt();
        }
        if (!confirmed) {
            State.log("恢复分辨率");
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
            restoreResolution();
        }
    }

    private void restoreResolution() {
        IWindowManager wm = ServiceUtils.getWindowManager();
        if (wm == null) {
            State.log("无法连接窗口服务，无法恢复分辨率");
            return;
        }
        wm.setForcedDisplaySize(displayId, oldWidth, oldHeight);
    }

}
