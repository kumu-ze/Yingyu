package com.connect_screen.mirror;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.connect_screen.mirror.job.AcquireShizuku;
import com.connect_screen.mirror.job.AutoRotateAndScaleForDisplaylink;
import com.connect_screen.mirror.job.CreateVirtualDisplay;
import com.connect_screen.mirror.job.ExitAll;
import com.connect_screen.mirror.job.InputRouting;
import com.connect_screen.mirror.shizuku.ShizukuUtils;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import rikka.shizuku.Shizuku;

import com.connect_screen.mirror.job.MirrorDisplayMonitor;
import android.view.Display;
import androidx.appcompat.widget.SwitchCompat;

/** Entry activity for mirror mode. UI rendering is driven by MirrorUiState. */
public class MirrorMainActivity extends AppCompatActivity implements IMainActivity {
    public static final int REQUEST_CODE_MEDIA_PROJECTION = 1001;
    private static final String TAG = "MirrorMainActivity";
    private static final int SETTINGS = 1002;

    private RecyclerView logRecyclerView;
    private LogAdapter logAdapter;
    private Button settingsButton;
    private Button screenOffButton;
    private Button touchScreenButton;
    private Button switchModeButton;
    private TextView mirrorStatus;
    private TextView statusLabel;
    private View statusIndicator;
    private long pendingProjection;
    private void onShizukuPermissionResult(int requestCode, int grantResult) {
        if (requestCode == AcquireShizuku.SHIZUKU_PERMISSION_REQUEST_CODE) {
            State.log("Shizuku 权限请求结果: "
                    + (grantResult == PackageManager.PERMISSION_GRANTED ? "已授权" : "被拒绝"));
            State.resumeJob();
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                State.bindUserService();
                MirrorDisplayMonitor.retryIndependent();
            }
        }
    }

    private final Shizuku.OnRequestPermissionResultListener permissionResultListener =
            this::onShizukuPermissionResult;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("");
            } catch (Exception | LinkageError exception) {
                android.util.Log.e(TAG, "添加隐藏 API 豁免失败", exception);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        State.setCurrentActivity(this);

        pendingProjection = savedInstanceState == null ? 0 : savedInstanceState.getLong("projectionJob");
        bindViews();
        setupLogs();
        setupControls();
        setDiagnosticsExpanded(savedInstanceState != null && savedInstanceState.getBoolean("diagnosticsExpanded"));
        State.uiState.observe(this, this::renderUi);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);

        prepareRuntime();
        refresh();
    }

    private void bindViews() {
        logRecyclerView = findViewById(R.id.logRecyclerView);
        settingsButton = findViewById(R.id.settingsBtn);
        screenOffButton = findViewById(R.id.screenOffBtn);
        touchScreenButton = findViewById(R.id.touchScreenBtn);
        switchModeButton = findViewById(R.id.switchModeBtn);
        mirrorStatus = findViewById(R.id.mirrorStatus);
        statusLabel = findViewById(R.id.statusLabel);
        statusIndicator = findViewById(R.id.statusIndicator);
    }

    private void setupLogs() {
        logAdapter = new LogAdapter(State.logs);
        logRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        logRecyclerView.setHasFixedSize(true);
        logRecyclerView.setAdapter(logAdapter);
    }

    private void openSettings() {
        startActivityForResult(new Intent(this, MirrorSettingsActivity.class)
                .putExtra("modeBefore", Pref.getSingleAppMode())
                .putExtra("appBefore", Pref.getSelectedAppPackage()), SETTINGS);
    }

    private void setupControls() {
        settingsButton.setOnClickListener(v -> {
            State.clearErrorStatus();
            openSettings();
        });
        screenOffButton.setOnClickListener(v -> CreateVirtualDisplay.doPowerOffScreen(this));
        touchScreenButton.setOnClickListener(v -> openTouchControls());
        switchModeButton.setOnClickListener(v -> selectMode(false));
        findViewById(R.id.singleModeBtn).setOnClickListener(v -> selectMode(true));
        findViewById(R.id.pickAppBtn).setOnClickListener(v -> pickApp());
        findViewById(R.id.shizukuPermissionBtn).setOnClickListener(v -> {
            if (!ShizukuUtils.hasShizukuStarted()) {
                ShizukuUtils.showStartGuide(this);
            } else if (!ShizukuUtils.hasPermission()) {
                State.startNewJob(new AcquireShizuku());
            } else {
                State.bindUserService();
            }
        });
        ((SwitchCompat) findViewById(R.id.autoSleepSwitch)).setOnCheckedChangeListener((v, checked) -> {
            if (checked != Pref.getAutoScreenOff()) preferences().edit()
                    .putBoolean(Pref.KEY_AUTO_SCREEN_OFF, checked).apply();
        });
        findViewById(R.id.exitBtn).setOnClickListener(v -> exitMirrorMode());
        findViewById(R.id.permissionBtn).setOnClickListener(v -> {
            State.clearErrorStatus();
            if (WiredDisplayService.instance == null) prepareRuntime();
            else {
                MirrorDisplayMonitor.rescan();
                if (MirrorDisplayMonitor.output() == null) android.widget.Toast.makeText(this,
                        "未检测到外屏，请检查视频线和输入源", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.diagnosticsBtn).setOnClickListener(v ->
                setDiagnosticsExpanded(findViewById(R.id.diagnosticsPanel).getVisibility() != View.VISIBLE));
        findViewById(R.id.shareLogsBtn).setOnClickListener(v -> {
            String content;
            synchronized (State.logs) { content = android.text.TextUtils.join("\n", State.logs); }
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, content).putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name) + "诊断日志"), getString(R.string.cs_share_logs)));
        });
    }

    private void setDiagnosticsExpanded(boolean expanded) {
        findViewById(R.id.diagnosticsPanel).setVisibility(expanded ? View.VISIBLE : View.GONE);
        ((Button) findViewById(R.id.diagnosticsBtn)).setText(expanded ? "运行诊断  −" : getString(R.string.cs_diagnostics_expand));
        if (expanded) updateLogs();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("diagnosticsExpanded", findViewById(R.id.diagnosticsPanel).getVisibility() == View.VISIBLE);
        outState.putLong("projectionJob", pendingProjection);
        super.onSaveInstanceState(outState);
    }

    private void prepareRuntime() {
        enforceFullScreen();
        // Android binds enabled accessibility services itself.

        if (WiredDisplayService.instance == null) {
            try {
                startForegroundService(new Intent(this, WiredDisplayService.class));
            } catch (RuntimeException failure) {
                State.showErrorStatus("无法启动有线服务，" + failure.getMessage());
            }
        }
    }

    /** Keep the existing full-screen behavior required by some vendor launchers. */
    private void enforceFullScreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ActivityManager activityManager =
                        (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                if (activityManager != null) {
                    activityManager.moveTaskToFront(getTaskId(), 0);
                }
            }
        } catch (RuntimeException exception) {
            android.util.Log.w(TAG, "enforceFullScreen failed", exception);
        }
    }

    @Override public boolean onKeyDown(int key, android.view.KeyEvent event) {
        if (CreateVirtualDisplay.wakeOnVolumeKey(key)) return true;
        return super.onKeyDown(key, event);
    }

    private void openTouchControls() {
        if (ShizukuUtils.hasPermission() && Pref.getUseTouchscreen() && (State.mirrorVirtualDisplay != null || State.displaylinkState.getVirtualDisplay() != null)) {
            VirtualDisplay virtualDisplay = State.displaylinkState.getVirtualDisplay();
            if (virtualDisplay == null) {
                virtualDisplay = State.mirrorVirtualDisplay;
            }
            if (virtualDisplay == null) {
                State.log("没有可用的虚拟显示器，无法打开触摸屏");
                return;
            }
            if (virtualDisplay.getSurface() == null || virtualDisplay.getDisplay() == null) {
                State.log("虚拟显示器尚未准备完成，无法打开触摸屏");
                return;
            }
            Intent intent = new Intent(this, TouchscreenActivity.class)
                    .putExtra("surface", virtualDisplay.getSurface())
                    .putExtra("display", virtualDisplay.getDisplay().getDisplayId());
            startActivity(intent);
            return;
        }

        if (State.lastSingleAppDisplay <= 0) {
            State.log("没有可用的单应用显示器，无法打开触控板");
            return;
        }
        TouchpadActivity.startTouchpad(this, State.lastSingleAppDisplay, false);
    }

    private void exitMirrorMode() {
        ExitAll.execute(this, false);
    }

    private SharedPreferences preferences() {
        return getSharedPreferences(MirrorSettingsActivity.PREF_NAME, MODE_PRIVATE);
    }

    private void pickApp() {
        AppPicker.show(this, (pkg, label) -> {
            preferences().edit().putString(Pref.KEY_SELECTED_APP_PACKAGE, pkg)
                    .putString(Pref.KEY_SELECTED_APP_NAME, label).apply();
            applyMode(true);
        });
    }

    private void selectMode(boolean single) {
        if (single && (Pref.getSelectedAppPackage().isEmpty() ||
                getPackageManager().getLaunchIntentForPackage(Pref.getSelectedAppPackage()) == null)) {
            pickApp();
            return;
        }
        if (single != Pref.getSingleAppMode() || State.hasErrorStatus()) applyMode(single);
    }

    private void applyMode(boolean single) {
        State.clearErrorStatus();
        preferences().edit().putBoolean(Pref.KEY_SINGLE_APP_MODE, single).apply();
        if (State.displaylinkState.getVirtualDisplay() != null) {
            ExitAll.execute(this, true);
            return;
        }
        if (MirrorDisplayMonitor.output() != null) {
            MirrorDisplayMonitor.endSession();
            getWindow().getDecorView().post(MirrorDisplayMonitor::rescan);
        }
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        State.setCurrentActivity(this);
        if (ShizukuUtils.hasPermission() && State.userService == null) State.bindUserService();
        refresh();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        if (State.getCurrentActivity() == this) {
            State.setCurrentActivity(null);
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SETTINGS) {
            if (resultCode == RESULT_OK) applyMode(Pref.getSingleAppMode());
            return;
        }
        if (requestCode != REQUEST_CODE_MEDIA_PROJECTION) {
            return;
        }
        long request = pendingProjection;
        pendingProjection = 0;
        if (request == 0 || request != State.projectionJobId()) {
            State.log("连接已更改，放弃过期的录屏请求");
            refresh();
            return;
        }

        if (resultCode == RESULT_OK && data != null) {
            State.clearErrorStatus();
            State.log("用户授予了投屏权限");
            try {
                startForegroundService(new Intent(this, WiredDisplayService.class).putExtra("data", data)
                        .putExtra("projectionJob", request));
            } catch (RuntimeException failure) {
                State.showErrorStatus("录屏授权未生效，" + failure.getMessage());
                State.resumeJob();
            }
        } else {
            State.showErrorStatus("未授权录屏，可重试或使用独立异屏");
            State.resumeJob();
        }
    }

    public void updateLogs() {
        if (logRecyclerView == null || logAdapter == null) {
            return;
        }
        Runnable update = () -> {
            logAdapter.notifyDataSetChanged();
            int lastPosition = logAdapter.getItemCount() - 1;
            if (lastPosition >= 0) {
                logRecyclerView.scrollToPosition(lastPosition);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            update.run();
        } else {
            logRecyclerView.post(update);
        }
    }

    public boolean requestScreenCapture() {
        long request = State.projectionJobId();
        if (request == 0 || pendingProjection != 0) {
            State.showErrorStatus("上一次录屏授权尚未结束，请关闭授权窗口后重新连接");
            return false;
        }
        try {
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            if (manager == null) throw new IllegalStateException("没有屏幕捕获服务");
            Intent captureIntent = Build.VERSION.SDK_INT >= 34
                    ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    : manager.createScreenCaptureIntent();
            pendingProjection = request;
            startActivityForResult(captureIntent, REQUEST_CODE_MEDIA_PROJECTION);
            return true;
        } catch (RuntimeException exception) {
            pendingProjection = 0;
            State.showErrorStatus("无法打开投屏授权页面，" + exception.getMessage());
            return false;
        }
    }

    private void renderUi(MirrorUiState state) {
        if (state == null || mirrorStatus == null) {
            return;
        }
        Display display = MirrorDisplayMonitor.output();
        boolean active = state.getStatus() == MirrorUiState.Status.ACTIVE;
        boolean single = Pref.getSingleAppMode();
        boolean granted = ShizukuUtils.hasPermission();
        boolean ready = State.userService != null;
        boolean started = ShizukuUtils.hasShizukuStarted();
        boolean bridge = State.mirrorVirtualDisplay != null || State.getDisplaylinkVirtualDisplayId() > 0;
        statusLabel.setText(state.getStatusLabel());
        String description = state.getMessage();
        if (active && display != null) {
            android.graphics.Point size = new android.graphics.Point();
            display.getRealSize(size);
            description = display.getName() + "  ·  " + size.x + " × " + size.y + "  ·  "
                    + Math.round(display.getRefreshRate()) + " Hz";
        }
        mirrorStatus.setText(description);
        ((TextView) findViewById(R.id.connectionType)).setText(
                State.getDisplaylinkVirtualDisplayId() > 0 ? "DISPLAYLINK" : getString(R.string.cs_wired_outputs));
        Button retry = findViewById(R.id.permissionBtn);
        retry.setVisibility(active ? View.GONE : View.VISIBLE);
        retry.setText(display == null ? "重新检测" : "重新连接");
        boolean canBlank = active && (ready || State.lastSingleAppDisplay > 0);
        screenOffButton.setEnabled(canBlank);
        screenOffButton.setAlpha(canBlank ? 1f : .5f);
        screenOffButton.setText(active && single && (!ready || Pref.getUseBlackImage()) ? "低亮度黑屏" : getString(R.string.cs_sleep_panel));
        touchScreenButton.setText(single && Pref.getUseTouchscreen() && bridge ? "触摸屏" : getString(R.string.cs_touchpad));
        boolean canTouch = state.isTouchScreenVisible() && State.lastSingleAppDisplay > 0;
        touchScreenButton.setEnabled(canTouch);
        touchScreenButton.setAlpha(canTouch ? 1f : .5f);
        ((TextView) findViewById(R.id.controlHint)).setText(!active ? "连接外屏后可用，异屏模式支持触控。"
                : canBlank ? (single && (!ready || Pref.getUseBlackImage()) ? "轻触主屏退出黑屏。" : "按音量键唤醒主屏，断开连接后自动恢复。")
                : "主屏息屏需要 Shizuku 授权。");
        markMode(switchModeButton, !single);
        markMode(findViewById(R.id.singleModeBtn), single);
        ((TextView) findViewById(R.id.modeHint)).setText(single ? "外屏单独运行应用，主屏可自由操作。" : MirrorDisplayMonitor.nativeMirror ? "系统正在同步主屏画面。" : "外屏同步主屏画面，需要时会请求录屏授权。");
        Button pick = findViewById(R.id.pickAppBtn);
        pick.setText("副屏应用    " + preferences().getString(Pref.KEY_SELECTED_APP_NAME, "选择应用"));
        pick.setVisibility(single ? View.VISIBLE : View.GONE);
        ((SwitchCompat) findViewById(R.id.autoSleepSwitch)).setChecked(Pref.getAutoScreenOff());
        ((TextView) findViewById(R.id.shizukuStatus)).setText(ready ? "已连接 · 支持硬件息屏"
                : granted ? "已授权 · 等待服务连接" : started ? "等待授权" : "未启动 · 部分控制不可用");
        findViewById(R.id.shizukuStatusDot).setVisibility(ready ? View.VISIBLE : View.GONE);
        findViewById(R.id.shizukuStatusDot).setBackgroundResource(R.drawable.status_pill_connected);
        Button authorize = findViewById(R.id.shizukuPermissionBtn);
        authorize.setVisibility(ready ? View.GONE : View.VISIBLE);
        authorize.setText(granted ? "重连" : started ? "授权" : getString(R.string.shizuku_guide));
        statusIndicator.setBackgroundResource(active ? R.drawable.status_pill_connected :
                state.getStatus() == MirrorUiState.Status.ERROR ? R.drawable.status_pill_warning : R.drawable.status_pill_idle);
    }

    private void markMode(Button button, boolean selected) {
        button.setSelected(selected);
        button.setBackgroundResource(selected ? R.drawable.tile_active : R.drawable.tile_idle);
        button.setTextColor(getColor(selected ? R.color.primary : R.color.text_primary));
    }

    public void refresh() {
        if (State.hasErrorStatus()) {
            renderUi(State.uiState.getValue());
            return;
        }
        boolean active = State.isProjecting();
        if (active) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (active) {
            State.publishUiState(MirrorUiState.active(State.lastSingleAppDisplay > 0,
                    ShizukuUtils.hasPermission(), Pref.getUseTouchscreen()));
        } else if (pendingProjection != 0 && pendingProjection == State.projectionJobId()) {
            State.publishUiState(MirrorUiState.waitingForPermission());
        } else if (MirrorDisplayMonitor.output() != null) {
            State.publishUiState(MirrorUiState.idle("已检测到外屏，可重新连接。"));
        } else {
            State.publishUiState(MirrorUiState.idle("接入 Type-C 视频线或 HDMI 转接器后自动连接。"));
        }
    }
}
