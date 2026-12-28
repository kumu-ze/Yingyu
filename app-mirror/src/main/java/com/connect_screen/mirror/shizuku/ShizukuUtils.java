package com.connect_screen.mirror.shizuku;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.connect_screen.mirror.R;

import rikka.shizuku.Shizuku;

public class ShizukuUtils {
    public static void showStartGuide(Activity activity) {
        Intent manager = activity.getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        AlertDialog.Builder help = new AlertDialog.Builder(activity)
                .setTitle(R.string.shizuku_guide_title)
                .setMessage(R.string.shizuku_guide_body)
                .setNegativeButton(R.string.shizuku_close, null);
        if (manager != null) {
            help.setPositiveButton(R.string.shizuku_open, (dialog, which) -> {
                try {
                    activity.startActivity(manager);
                } catch (RuntimeException unavailable) {
                    Toast.makeText(activity, R.string.shizuku_open_manually, Toast.LENGTH_SHORT).show();
                }
            });
        }
        help.show();
    }

    public static boolean hasPermission() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch(Exception e) {
            return false;
        }
    }
    public static boolean hasShizukuStarted() {
        try {
            Shizuku.checkSelfPermission();
            return true;
        } catch(Exception e) {
            return false;
        }
    }
}
