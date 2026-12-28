package com.connect_screen.mirror;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.app.AlertDialog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.connect_screen.shared.GitHubLink;
import com.connect_screen.mirror.job.AcquireShizuku;
import com.connect_screen.mirror.shizuku.PermissionManager;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import java.util.ArrayList;
import java.util.List;

public class MirrorSettingsActivity extends AppCompatActivity {
    private SharedPreferences preferences;
    public static final String PREF_NAME = "mirror_settings";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mirror_settings);
        preferences = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        
        // 初始化视图和设置监听器
        CompoundButton singleAppModeCheckbox = findViewById(R.id.singleAppModeCheckbox);
        Button selectAppButton = findViewById(R.id.selectAppButton);
        View singleAppContainer = findViewById(R.id.singleAppContainer);
        CompoundButton autoRotateCheckbox = findViewById(R.id.autoRotateCheckbox);
        CompoundButton autoScaleCheckbox = findViewById(R.id.autoScaleCheckbox);
        EditText dpiEditText = findViewById(R.id.dpiEditText);
        LinearLayout dpiLayout = findViewById(R.id.dpiLayout);
        CompoundButton autoHideFloatingCheckbox = findViewById(R.id.autoHideFloatingCheckbox);
        CompoundButton autoScreenOffCheckbox = findViewById(R.id.autoScreenOffCheckbox);
        CompoundButton autoBindInputCheckbox = findViewById(R.id.autoBindInputCheckbox);
        CompoundButton autoMoveImeCheckbox = findViewById(R.id.autoMoveImeCheckbox);
        CompoundButton disableUsbAudioCheckbox = findViewById(R.id.disableUsbAudioCheckbox);
        CompoundButton useTouchscreenCheckbox = findViewById(R.id.useTouchscreenCheckbox);
        CompoundButton autoMatchAspectRatioCheckbox = findViewById(R.id.autoMatchAspectRatioCheckbox);
        CompoundButton showFloatingInMirrorModeCheckbox = findViewById(R.id.showFloatingInMirrorModeCheckbox);
        CompoundButton useBlackImageCheckbox = findViewById(R.id.useBlackImageCheckbox);
        CompoundButton preventAutoLockCheckbox = findViewById(R.id.preventAutoLockCheckbox);
        
        // 加载保存的设置
        boolean singleAppMode = Pref.getSingleAppMode();
        boolean autoRotate = Pref.getAutoRotate();
        boolean autoScale = Pref.getAutoScale();
        int singleAppDpi = Pref.getSingleAppDpi();
        boolean floatingBackButton = Pref.getAutoHideFloatingBackButton();
        boolean autoScreenOff = Pref.getAutoScreenOff();
        boolean autoBindInput = Pref.getAutoBindInput();
        boolean autoMoveIme = Pref.getAutoMoveIme();
        boolean disableUsbAudio = Pref.getDisableUsbAudio();
        boolean useTouchscreen = Pref.getUseTouchscreen();
        boolean autoMatchAspectRatio = Pref.getAutoMatchAspectRatio();
        boolean showFloatingInMirrorMode = Pref.getShowFloatingInMirrorMode();
        boolean useBlackImage = Pref.getUseBlackImage();
        boolean preventAutoLock = Pref.getPreventAutoLock();
        
        singleAppModeCheckbox.setChecked(singleAppMode);
        autoRotateCheckbox.setChecked(autoRotate);
        autoScaleCheckbox.setChecked(autoScale);
        dpiEditText.setText(String.valueOf(singleAppDpi));
        findViewById(R.id.displaylinkSection).setVisibility(BuildConfig.DISPLAYLINK ? View.VISIBLE : View.GONE);
        android.widget.SeekBar slider = findViewById(R.id.dpiSlider);
        slider.setProgress(singleAppDpi);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar control, int dpi, boolean user) {
                if (user) dpiEditText.setText(String.valueOf(dpi));
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar control) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar control) {
                saveDpiSetting(dpiEditText);
            }
        });
        autoHideFloatingCheckbox.setChecked(floatingBackButton);
        autoScreenOffCheckbox.setChecked(autoScreenOff);
        autoBindInputCheckbox.setChecked(autoBindInput);
        autoMoveImeCheckbox.setChecked(autoMoveIme);
        disableUsbAudioCheckbox.setChecked(disableUsbAudio);
        useTouchscreenCheckbox.setChecked(useTouchscreen);
        autoMatchAspectRatioCheckbox.setChecked(autoMatchAspectRatio);
        showFloatingInMirrorModeCheckbox.setChecked(showFloatingInMirrorMode);
        useBlackImageCheckbox.setChecked(useBlackImage);
        preventAutoLockCheckbox.setChecked(preventAutoLock);
        // 显示已选择的应用名称（如果有）
        String selectedAppName = preferences.getString(Pref.KEY_SELECTED_APP_NAME, "");
        if (!selectedAppName.isEmpty() && singleAppMode) {
            singleAppModeCheckbox.setText("独立异屏 · " + selectedAppName);
        } else {
            singleAppModeCheckbox.setText("独立异屏");
        }
        
        // 监听复选框变化
        singleAppModeCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_SINGLE_APP_MODE, isChecked).apply();
            autoScaleCheckbox.setEnabled(!isChecked);
            autoMatchAspectRatioCheckbox.setEnabled(!isChecked && ShizukuUtils.hasPermission());
            showFloatingInMirrorModeCheckbox.setEnabled(!isChecked);
            singleAppContainer.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            
            String selected = preferences.getString(Pref.KEY_SELECTED_APP_NAME, "");
            singleAppModeCheckbox.setText(isChecked && !selected.isEmpty() ? "独立异屏 · " + selected : "独立异屏");
            if (isChecked && Pref.getSelectedAppPackage().isEmpty()) showAppSelectionDialog();
        });
        autoScaleCheckbox.setEnabled(!singleAppMode);
        autoMatchAspectRatioCheckbox.setEnabled(!singleAppMode);
        showFloatingInMirrorModeCheckbox.setEnabled(!singleAppMode);
        
        autoRotateCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_ROTATE, isChecked).apply();
        });

        autoScaleCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_SCALE, isChecked).apply();
        });
        autoScaleCheckbox.setEnabled(!singleAppMode);

        // 将分辨率相关控件替换为单个按钮和显示当前分辨率的文本视图
        Button resolutionButton = findViewById(R.id.resolutionButton);
        TextView currentResolutionText = findViewById(R.id.currentResolutionText);
        
        // 显示当前分辨率
        updateResolutionText(currentResolutionText);
        
        resolutionButton.setOnClickListener(v -> {
            showResolutionDialog(currentResolutionText);
        });

        findViewById(R.id.githubButton).setOnClickListener(GitHubLink::open);

        // 添加授权按钮
        Button shizukuPermissionBtn = findViewById(R.id.shizukuPermissionBtn);
        shizukuPermissionBtn.setOnClickListener(v -> {
            if (!ShizukuUtils.hasShizukuStarted()) ShizukuUtils.showStartGuide(this);
            else State.startNewJob(new AcquireShizuku());
        });

        // 更新Shizuku状态
        TextView shizukuStatus = findViewById(R.id.shizukuStatus);
        TextView accessibilityStatus = findViewById(R.id.accessibilityStatus);
        TextView overlayStatus = findViewById(R.id.overlayStatus);
        updateShizukuStatus(shizukuStatus, shizukuPermissionBtn);
        updateAccessibilityStatus(accessibilityStatus);
        updateOverlayStatus(overlayStatus);

        // 添加选择应用按钮点击事件
        selectAppButton.setOnClickListener(v -> {
            showAppSelectionDialog();
        });

        // 监听DPI输入变化
        dpiEditText.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                saveDpiSetting(dpiEditText);
            }
        });

        // 添加DPI确认按钮
        Button dpiConfirmButton = findViewById(R.id.dpiConfirmButton);
        dpiConfirmButton.setOnClickListener(v -> {
            saveDpiSetting(dpiEditText);
            android.widget.Toast.makeText(this, "已保存，重新连接时生效", android.widget.Toast.LENGTH_SHORT).show();
        });

        // 添加悬浮返回键复选框监听器
        autoHideFloatingCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_HIDE_FLOATING_BACK_BUTTON, isChecked).apply();
        });

        // 设置单应用模式容器的可见性
        singleAppContainer.setVisibility(singleAppMode ? View.VISIBLE : View.GONE);

        // 添加自动熄屏复选框监听器
        autoScreenOffCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_SCREEN_OFF, isChecked).apply();
        });

        // 添加自动绑定输入复选框监听器
        autoBindInputCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_BIND_INPUT, isChecked).apply();
        });
        
        // 如果没有 Shizuku 权限
        if (!ShizukuUtils.hasPermission()) {
            autoBindInputCheckbox.setEnabled(false);
        }

        // 添加自动移动输入法复选框监听器
        autoMoveImeCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_MOVE_IME, isChecked).apply();
        });
        
        // 如果没有 Shizuku 权限，禁用该选项
        if (!ShizukuUtils.hasPermission()) {
            autoMoveImeCheckbox.setEnabled(false);
        }

        // 添加停用USB音频复选框监听器
        disableUsbAudioCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_DISABLE_USB_AUDIO, isChecked).apply();
            
            // 如果有Shizuku权限，则更新系统设置
            if (ShizukuUtils.hasPermission()) {
                if (PermissionManager.grant("android.permission.WRITE_SECURE_SETTINGS")) {
                    try {
                        Settings.Secure.putInt(getContentResolver(),
                                "usb_audio_automatic_routing_disabled", isChecked ? 1 : 0);
                    } catch (SecurityException e) {
                        State.log("failed to set usb_audio_automatic_routing_disabled: " + e);
                    }
                }
            }
        });
        
        // 如果没有Shizuku权限，禁用该选项
        if (!ShizukuUtils.hasPermission()) {
            disableUsbAudioCheckbox.setEnabled(false);
        }

        // 添加触摸屏控制复选框监听器
        useTouchscreenCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_USE_TOUCHSCREEN, isChecked).apply();
        });
        
        // 如果没有 Shizuku 权限，禁用该选项
        if (!ShizukuUtils.hasPermission()) {
            useTouchscreenCheckbox.setEnabled(false);
        }

        // 添加自动匹配宽高比复选框监听器
        autoMatchAspectRatioCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_AUTO_MATCH_ASPECT_RATIO, isChecked).apply();
        });
        
        // 如果没有 Shizuku 权限，禁用该选项
        if (!ShizukuUtils.hasPermission()) {
            autoMatchAspectRatioCheckbox.setEnabled(false);
        }

        // 添加镜像模式下显示悬浮返回键复选框监听器
        showFloatingInMirrorModeCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_SHOW_FLOATING_IN_MIRROR_MODE, isChecked).apply();
        });

        // 初始化无障碍禁用复选框
        CompoundButton disableAccessibilityCheckbox = findViewById(R.id.disableAccessibilityCheckbox);
        boolean disableAccessibility = preferences.getBoolean(Pref.KEY_DISABLE_ACCESSIBILITY, false);
        disableAccessibilityCheckbox.setChecked(disableAccessibility);
        
        // 添加无障碍禁用复选框监听器
        disableAccessibilityCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_DISABLE_ACCESSIBILITY, isChecked).apply();
            updateAccessibilityStatus(accessibilityStatus);
            if (isChecked) {
                TouchpadAccessibilityService service = TouchpadAccessibilityService.getInstance();
                if (service != null) service.disableSelf();
            }
        });

        // 添加使用黑色图片复选框监听器
        useBlackImageCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_USE_BLACK_IMAGE, isChecked).apply();
        });

        // 添加阻止自动锁屏复选框监听器
        preventAutoLockCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean(Pref.KEY_PREVENT_AUTO_LOCK, isChecked).apply();
            if (WiredDisplayService.instance != null) WiredDisplayService.instance.updateWakeLock();
        });

    }

    @Override
    protected void onResume() {
        super.onResume();
        
        boolean granted = ShizukuUtils.hasPermission();
        for (int id : new int[]{R.id.autoBindInputCheckbox, R.id.autoMoveImeCheckbox,
                R.id.disableUsbAudioCheckbox, R.id.useTouchscreenCheckbox}) {
            findViewById(id).setEnabled(granted);
        }
        findViewById(R.id.autoMatchAspectRatioCheckbox).setEnabled(granted && !Pref.getSingleAppMode());
        // 更新权限状态
        TextView shizukuStatus = findViewById(R.id.shizukuStatus);
        Button shizukuPermissionBtn = findViewById(R.id.shizukuPermissionBtn);
        TextView accessibilityStatus = findViewById(R.id.accessibilityStatus);
        TextView overlayStatus = findViewById(R.id.overlayStatus);
        
        updateShizukuStatus(shizukuStatus, shizukuPermissionBtn);
        updateAccessibilityStatus(accessibilityStatus);
        updateOverlayStatus(overlayStatus);

        // 更新无障碍状态显示
        CompoundButton disableAccessibilityCheckbox = findViewById(R.id.disableAccessibilityCheckbox);
        boolean disableAccessibility = preferences.getBoolean(Pref.KEY_DISABLE_ACCESSIBILITY, false);
        disableAccessibilityCheckbox.setChecked(disableAccessibility);
    }

    private void updateShizukuStatus(TextView statusView, Button permissionBtn) {
        boolean started = ShizukuUtils.hasShizukuStarted();
        boolean hasPermission = ShizukuUtils.hasPermission();
        
        String status;
        if (!started) {
            status = "未启动";
            permissionBtn.setText(R.string.shizuku_guide);
            permissionBtn.setVisibility(View.VISIBLE);
        } else if (!hasPermission) {
            permissionBtn.setText(R.string.cs_authorize);
            status = "已启动未授权";
            permissionBtn.setVisibility(View.VISIBLE);
        } else {
            status = "已授权";
            permissionBtn.setVisibility(View.GONE);
        }
        
        statusView.setText(status);
    }

    private void updateAccessibilityStatus(TextView statusView) {
        boolean isEnabled = TouchpadAccessibilityService.isAccessibilityServiceEnabled(this);
        boolean isDisabled = preferences.getBoolean(Pref.KEY_DISABLE_ACCESSIBILITY, false);
        
        if (isDisabled) {
            statusView.setText("已禁用");
        } else {
            statusView.setText(isEnabled ? "已授权" : "未授权");
        }
        
        // 获取或创建授权按钮
        View parent = (View) statusView.getParent();
        Button accessibilityPermissionBtn = parent.findViewById(R.id.accessibilityPermissionBtn);
        
        // 根据授权状态显示或隐藏按钮
        if (accessibilityPermissionBtn != null) {
            accessibilityPermissionBtn.setVisibility((isEnabled || isDisabled) ? View.GONE : View.VISIBLE);
            accessibilityPermissionBtn.setOnClickListener(v -> {
                // 跳转到系统无障碍设置页面
                Intent intent = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
                startActivity(intent);
            });
        }
    }

    private void updateOverlayStatus(TextView statusView) {
        boolean hasPermission = Settings.canDrawOverlays(this);
        statusView.setText(hasPermission ? "已授权" : "未授权");
        
        // 获取或创建授权按钮
        View parent = (View) statusView.getParent();
        Button overlayPermissionBtn = parent.findViewById(R.id.overlayPermissionBtn);
        
        // 根据授权状态显示或隐藏按钮
        if (overlayPermissionBtn != null) {
            overlayPermissionBtn.setVisibility(hasPermission ? View.GONE : View.VISIBLE);
            overlayPermissionBtn.setOnClickListener(v -> {
                // 跳转到悬浮窗权限设置页面
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            });
        }
    }

    @Override public void finish() {
        if (preferences != null && getIntent().hasExtra("modeBefore")) {
            boolean mode = preferences.getBoolean(Pref.KEY_SINGLE_APP_MODE, false);
            String pkg = preferences.getString(Pref.KEY_SELECTED_APP_PACKAGE, "");
            if (mode && pkg.isEmpty()) {
                mode = false;
                preferences.edit().putBoolean(Pref.KEY_SINGLE_APP_MODE, false).apply();
            }
            if (mode != getIntent().getBooleanExtra("modeBefore", false)
                    || (mode && !pkg.equals(getIntent().getStringExtra("appBefore")))) {
                setResult(RESULT_OK);
            }
        }
        super.finish();
    }

    private void showAppSelectionDialog() {
        AppPicker.show(this, (pkg, label) -> {
            preferences.edit().putString(Pref.KEY_SELECTED_APP_PACKAGE, pkg)
                    .putString(Pref.KEY_SELECTED_APP_NAME, label).apply();
            ((CompoundButton) findViewById(R.id.singleAppModeCheckbox)).setText("独立异屏 · " + label);
        });
    }

    private void saveDpiSetting(EditText dpiEditText) {
        try {
            int dpi = Integer.parseInt(dpiEditText.getText().toString());
            // 限制DPI的合理范围，例如60-600
            if (dpi < 60) dpi = 60;
            if (dpi > 600) dpi = 600;
            dpiEditText.setText(String.valueOf(dpi)); // 更新显示值
            ((android.widget.SeekBar) findViewById(R.id.dpiSlider)).setProgress(dpi);
            preferences.edit().putInt(Pref.KEY_SINGLE_APP_DPI, dpi).apply(); // 保存DPI设置
        } catch (NumberFormatException e) {
            // 如果输入无效，恢复为默认值或上次保存的值
            dpiEditText.setText(String.valueOf(Pref.getSingleAppDpi()));
        }
    }

    private void updateResolutionText(TextView textView) {
        String resolutionText = String.format("%d × %d  ·  %d Hz",
                Pref.getDisplaylinkWidth(), 
                Pref.getDisplaylinkHeight(),
                Pref.getDisplaylinkRefreshRate());
        textView.setText(resolutionText);
    }

    private void showResolutionDialog(TextView currentResolutionText) {
        // 创建对话框布局
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_resolution_settings, null);
        
        // 获取对话框中的控件
        EditText widthEditText = dialogView.findViewById(R.id.widthEditText);
        EditText heightEditText = dialogView.findViewById(R.id.heightEditText);
        EditText refreshRateEditText = dialogView.findViewById(R.id.refreshRateEditText);
        Spinner resolutionPresetSpinner = dialogView.findViewById(R.id.resolutionPresetSpinner);
        
        // 设置当前值
        widthEditText.setText(String.valueOf(Pref.getDisplaylinkWidth()));
        heightEditText.setText(String.valueOf(Pref.getDisplaylinkHeight()));
        refreshRateEditText.setText(String.valueOf(Pref.getDisplaylinkRefreshRate()));
        
        // 添加分辨率预设选项
        String[] resolutionPresets = new String[]{"快捷设置", "1080p", "1440p", "2160p", "ipad4"};
        ArrayAdapter<String> resolutionAdapter = new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_item,
            resolutionPresets
        );
        resolutionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        resolutionPresetSpinner.setAdapter(resolutionAdapter);
        
        // 设置预设选项的监听器
        resolutionPresetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                try {
                    switch (position) {
                        case 1: // 1080p
                            widthEditText.setText("1920");
                            heightEditText.setText("1080");
                            refreshRateEditText.setText("60");
                            break;
                        case 2: // 1440p
                            widthEditText.setText("2560");
                            heightEditText.setText("1440");
                            refreshRateEditText.setText("60");
                            break;
                        case 3: // 2160p
                            widthEditText.setText("3840");
                            heightEditText.setText("2160");
                            refreshRateEditText.setText("60");
                            break;
                        case 4: // ipad4
                            widthEditText.setText("2048");
                            heightEditText.setText("1536");
                            refreshRateEditText.setText("60");
                            break;
                    }
                } catch (NumberFormatException e) {
                    // ignore
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                // 不做任何操作
            }
        });
        
        // 创建并显示对话框
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("DisplayLink 输出分辨率");
        builder.setView(dialogView);
        builder.setPositiveButton("保存", null);
        builder.setNegativeButton("取消", null);
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int width = readNumber(widthEditText, 320, 7680);
            int height = readNumber(heightEditText, 240, 4320);
            int refreshRate = readNumber(refreshRateEditText, 24, 240);
            if (width < 0 || height < 0 || refreshRate < 0) return;
            preferences.edit()
                    .putInt(Pref.KEY_DISPLAYLINK_WIDTH, width)
                    .putInt(Pref.KEY_DISPLAYLINK_HEIGHT, height)
                    .putInt(Pref.KEY_DISPLAYLINK_REFRESH_RATE, refreshRate).apply();
            updateResolutionText(currentResolutionText);
            dialog.dismiss();
        });
    }

    private int readNumber(EditText field, int min, int max) {
        try {
            int value = Integer.parseInt(field.getText().toString());
            if (value >= min && value <= max) return value;
        } catch (NumberFormatException ignored) { }
        field.setError("请输入 " + min + " 到 " + max + " 之间的整数");
        return -1;
    }

}
