package com.connect_screen.extend;

import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.connect_screen.extend.job.AcquireShizuku;
import com.connect_screen.extend.job.DisplayMonitor;
import com.connect_screen.extend.job.ExitAll;
import com.connect_screen.extend.job.InputDeviceMonitor;
import com.connect_screen.extend.shizuku.ShizukuUtils;

import rikka.shizuku.Shizuku;

/** Hosts navigation and process-wide actions for the extended-display app. */
public class MainActivity extends AppCompatActivity implements IMainActivity {
    public static final int REQUEST_CODE_MEDIA_PROJECTION = 1001;

    private RecyclerView logRecyclerView;
    private LogAdapter logAdapter;
    private BreadcrumbManager breadcrumbManager;

    private void onShizukuPermissionResult(int requestCode, int grantResult) {
        if (requestCode == AcquireShizuku.SHIZUKU_PERMISSION_REQUEST_CODE) {
            State.log("Shizuku 权限请求结果: "
                    + (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
                    ? "已授权" : "被拒绝"));
            State.resumeJob();
            if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) State.bindUserService();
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
            } catch (Exception | LinkageError e) {
                android.util.Log.e("MainActivity", "添加隐藏 API 豁免失败", e);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        State.setCurrentActivity(this);
        setupNavigation();
        setupLogs();
        setupGlobalActions();
        setDiagnosticsExpanded(savedInstanceState != null && savedInstanceState.getBoolean("diagnosticsExpanded"));

        Shizuku.addRequestPermissionResultListener(permissionResultListener);
        if (ShizukuUtils.hasPermission() && State.userService == null) {
            State.bindUserService();
        }

        initializeMonitors();
        State.log("扩展投屏主界面已启动");
    }

    private void setupNavigation() {
        breadcrumbManager = new BreadcrumbManager(
                this,
                getSupportFragmentManager(),
                findViewById(R.id.breadcrumb));
        State.breadcrumbManager = breadcrumbManager;
        breadcrumbManager.pushBreadcrumb("首页", HomeFragment::new);
    }

    private void setupLogs() {
        logRecyclerView = findViewById(R.id.logRecyclerView);
        logAdapter = new LogAdapter(State.logs);
        logRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        logRecyclerView.setHasFixedSize(true);
        logRecyclerView.setAdapter(logAdapter);
    }

    private void setupGlobalActions() {
        findViewById(R.id.exitBtn).setOnClickListener(v -> ExitAll.execute(this));
        findViewById(R.id.logTitle).setOnClickListener(v -> setDiagnosticsExpanded(
                findViewById(R.id.diagnosticsPanel).getVisibility() != android.view.View.VISIBLE));
        findViewById(R.id.shareLogsBtn).setOnClickListener(v -> {
            String content;
            synchronized (State.logs) { content = android.text.TextUtils.join("\n", State.logs); }
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, content), getString(R.string.cs_share_logs)));
        });
    }

    private void setDiagnosticsExpanded(boolean expanded) {
        findViewById(R.id.diagnosticsPanel).setVisibility(expanded ? android.view.View.VISIBLE : android.view.View.GONE);
        ((android.widget.Button) findViewById(R.id.logTitle)).setText(expanded ? "运行诊断  −" : getString(R.string.cs_diagnostics_expand));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("diagnosticsExpanded", findViewById(R.id.diagnosticsPanel).getVisibility() == android.view.View.VISIBLE);
        super.onSaveInstanceState(state);
    }

    private void initializeMonitors() {
        DisplayManager displayManager =
                (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager != null) {
            DisplayMonitor.init(displayManager);
        }

        InputManager inputManager =
                (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (inputManager != null) {
            InputDeviceMonitor.init(inputManager);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        State.setCurrentActivity(this);
        if (ShizukuUtils.hasPermission() && State.userService == null) State.bindUserService();
        State.resumeJob();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (breadcrumbManager != null) {
            breadcrumbManager.onHostResumed();
        }
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        if (State.getCurrentActivity() == this) {
            State.setCurrentActivity(null);
        }
        State.breadcrumbManager = null;
        State.unbindUserService();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CODE_MEDIA_PROJECTION) {
            return;
        }

        if (resultCode == RESULT_OK && data != null) {
            State.log("用户授予了投屏权限");
            MediaProjectionService.isStarting = false;
            MediaProjectionManager manager =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (manager != null && MediaProjectionService.instance != null) {
                MediaProjection projection = null;
                try {
                    projection = manager.getMediaProjection(RESULT_OK, data);
                    State.setMediaProjection(projection);
                    if (projection == null) {
                        State.log("无法获取 MediaProjection 授权");
                        State.resumeJob();
                        return;
                    }
                    final MediaProjection registeredProjection = projection;
                    registeredProjection.registerCallback(new MediaProjection.Callback() {
                        @Override
                        public void onStop() {
                            State.log("MediaProjection 已停止");
                            State.clearMediaProjectionIfSame(registeredProjection);
                        }
                    }, null);
                } catch (RuntimeException exception) {
                    State.log("初始化 MediaProjection 失败: " + exception.getMessage());
                    State.clearMediaProjectionIfSame(projection);
                    if (projection != null) {
                        try {
                            projection.stop();
                        } catch (RuntimeException ignored) {
                            // The projection may already have been stopped by the system.
                        }
                    }
                }
                State.resumeJob();
            } else {
                try {
                    Intent serviceIntent = new Intent(this, MediaProjectionService.class)
                            .putExtra("data", data);
                    startService(serviceIntent);
                } catch (RuntimeException exception) {
                    State.log("启动 MediaProjectionService 失败: " + exception.getMessage());
                    State.resumeJob();
                }
            }
        } else {
            MediaProjectionService.isStarting = false;
            State.log("用户拒绝了投屏权限");
            State.resumeJob();
        }
    }

    @Override
    public void onBackPressed() {
        if (breadcrumbManager != null) {
            breadcrumbManager.popBreadcrumb();
        } else {
            super.onBackPressed();
        }
    }

    @Override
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
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            update.run();
        } else {
            logRecyclerView.post(update);
        }
    }
}
