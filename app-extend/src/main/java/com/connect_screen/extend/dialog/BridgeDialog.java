package com.connect_screen.extend.dialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.view.IWindowManager;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CompoundButton;

import androidx.appcompat.app.AlertDialog;

import com.connect_screen.extend.BridgePref;

import com.connect_screen.extend.R;
import com.connect_screen.extend.State;
import com.connect_screen.extend.job.ProjectViaBridge;
import com.connect_screen.extend.job.VirtualDisplayArgs;
import com.connect_screen.extend.shizuku.ServiceUtils;

import static android.content.Context.MODE_PRIVATE;

public class BridgeDialog {
    public static void show(Context context, Display display, int displayId) {
        if (context == null || display == null || displayId < 0) {
            State.log("无法打开独立副屏设置：显示器信息无效");
            return;
        }
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_bridge, null);
        
        CompoundButton rotatesWithContentCheckbox = dialogView.findViewById(R.id.rotatesWithContentCheckbox);
        CompoundButton autoBridgeCheckbox = dialogView.findViewById(R.id.autoBridgeCheckbox);
        
        BridgePref.load(context);
        rotatesWithContentCheckbox.setChecked(BridgePref.rotatesWithContent);
        SharedPreferences appPreferences = context.getSharedPreferences("app_preferences", MODE_PRIVATE);
        autoBridgeCheckbox.setChecked(appPreferences.getBoolean("AUTO_BRIDGE_" + display.getName(), false));

        Point initialSize = new Point();
        IWindowManager windowManager = ServiceUtils.getWindowManager();
        try {
            if (windowManager != null) {
                windowManager.getInitialDisplaySize(displayId, initialSize);
            } else {
                display.getRealSize(initialSize);
            }
        } catch (RuntimeException exception) {
            State.log("读取显示器尺寸失败: " + exception.getMessage());
            display.getRealSize(initialSize);
        }
        if (initialSize.x <= 0 || initialSize.y <= 0) {
            State.log("无法打开独立副屏设置：显示器尺寸无效");
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle("独立副屏设置")
                .setView(dialogView)
                .setPositiveButton("确定", (dialog, which) -> {
                    BridgePref.rotatesWithContent = rotatesWithContentCheckbox.isChecked();
                    BridgePref.save(context);
                    boolean autoBridge = autoBridgeCheckbox.isChecked();
                    appPreferences.edit().putBoolean("AUTO_BRIDGE_" + display.getName(), autoBridge).apply();
                    if (autoBridge) {
                        appPreferences.edit().putBoolean("AUTO_OPEN_LAST_APP_" + display.getName(), false).apply();
                    }

                    DisplayMetrics metrics = new DisplayMetrics();
                    display.getMetrics(metrics);
                    int densityDpi = metrics.densityDpi > 0 ? metrics.densityDpi : 160;
                    State.startNewJob(new ProjectViaBridge(display, new VirtualDisplayArgs(
                            "桥接屏幕",
                            initialSize.x,
                            initialSize.y,
                            (int) display.getRefreshRate(),
                            densityDpi,
                            BridgePref.rotatesWithContent)));
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
