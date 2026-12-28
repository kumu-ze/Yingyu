package com.connect_screen.extend;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;
import android.view.View;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import java.util.List;

import android.widget.Toast;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.view.Menu;

import com.connect_screen.extend.shizuku.ShizukuUtils;

import java.util.stream.Collectors;
import java.util.ArrayList;

public class LauncherActivity extends AppCompatActivity {
    // 添加常量定义
    public static final String EXTRA_TARGET_DISPLAY_ID = "target_display_id";
    
    private AppListAdapter adapter;
    private com.connect_screen.shared.ControlTarget target;
    private int querySequence;
    private Button floatingButtonToggle;
    private EditText searchBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // 获取目标显示器ID
        int displayId = getIntent().getIntExtra(EXTRA_TARGET_DISPLAY_ID, Display.DEFAULT_DISPLAY);
        
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        setContentView(R.layout.activity_launcher);
        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        target = new com.connect_screen.shared.ControlTarget(this, displayId);

        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null) {
            Toast.makeText(this, "无法获取显示器服务", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Display display = displayManager.getDisplay(displayId);
        if (display == null) {
            finish();
            return;
        }
        floatingButtonToggle = findViewById(R.id.floating_button_toggle);
        if (displayId != Display.DEFAULT_DISPLAY) {
            floatingButtonToggle.setVisibility(View.VISIBLE);
            SharedPreferences appPreferences = this.getSharedPreferences("app_preferences", MODE_PRIVATE);
            updateFloatingBackButtonText(appPreferences.getBoolean("FLOATING_BUTTON_" + display.getName(), false));
            floatingButtonToggle.setOnClickListener(v -> {
                boolean isEnabled = appPreferences.getBoolean("FLOATING_BUTTON_" + display.getName(), false);
                if (isEnabled) {
                    Intent serviceIntent = new Intent(this, FloatingButtonService.class);
                    this.stopService(serviceIntent);
                    isEnabled = false;
                } else {
                    if (FloatingButtonService.startFloating(this, displayId, false)) {
                        isEnabled = true;
                    }
                }
                appPreferences.edit().putBoolean("FLOATING_BUTTON_" + display.getName(), isEnabled).apply();
                updateFloatingBackButtonText(isEnabled);
            });
        }
        Button touchpadButton = findViewById(R.id.btn_touchpad);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R || ShizukuUtils.hasPermission()) {
            touchpadButton.setVisibility(View.VISIBLE);
        }
        touchpadButton.setOnClickListener(v -> {
            int actualId = State.bridgeDisplayId == displayId && State.getBridgeVirtualDisplayId() > 0
                    ? State.getBridgeVirtualDisplayId() : displayId;
            TouchpadActivity.startTouchpad(this, actualId, false);
        });
        
        RecyclerView recyclerView = findViewById(R.id.app_list);
        recyclerView.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this,
                getResources().getConfiguration().screenWidthDp >= 720 ? 2 : 1));
        PackageManager pm = getPackageManager();
        ImageButton menuButton = findViewById(R.id.menu_button);
        menuButton.setOnClickListener(v -> showMenu(v));
        
        // 修改获取应用列表的代码
        boolean showAllApps = getSharedPreferences("app_preferences", MODE_PRIVATE)
            .getBoolean("show_all_apps", false);
            
        List<ApplicationInfo> userApps = new ArrayList<>();
        
        // 先准备适配器，再连接搜索监听，避免监听回调早于适配器初始化。
        adapter = new AppListAdapter(
            userApps,
            pm,
            displayId,
            getSharedPreferences("app_preferences", MODE_PRIVATE)
        );
        recyclerView.setAdapter(adapter);

        searchBox = findViewById(R.id.search_box);
        reload(showAllApps);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                adapter.filter(s.toString());
                showEmpty();
            }
        });

        Button sleep = findViewById(R.id.btn_screen_off);
        sleep.setText(getSharedPreferences("settings", MODE_PRIVATE).getBoolean("use_real_screen_off", false)
                ? "主屏息屏" : "低亮度黑屏");
        sleep.setOnClickListener(v -> {
            if (State.lastSingleAppDisplay <= 0) {
                Toast.makeText(this, "请先在外屏打开应用", Toast.LENGTH_SHORT).show();
                return;
            }
            startActivity(new Intent(this, PureBlackActivity.class), ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
        });
    }

    private void reload(boolean includeSystem) {
        final int request = ++querySequence;
        new Thread(() -> {
            List<ApplicationInfo> apps = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            try {
                for (android.content.pm.ResolveInfo result : getPackageManager().queryIntentActivities(intent, 0)) {
                    ApplicationInfo app = result.activityInfo.applicationInfo;
                    if (app == null || getPackageName().equals(app.packageName) || !seen.add(app.packageName)) continue;
                    if (includeSystem || (app.flags & ApplicationInfo.FLAG_SYSTEM) == 0) apps.add(app);
                }
            } catch (RuntimeException failure) {
                State.log("无法读取可启动应用，" + failure.getMessage());
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || request != querySequence) return;
                adapter.updateAppList(apps);
                adapter.filter(searchBox.getText().toString());
                showEmpty();
            });
        }, "ExternalAppList").start();
    }

    private void showEmpty() {
        findViewById(R.id.emptyApps).setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    @Override protected void onDestroy() {
        if (target != null) target.close();
        super.onDestroy();
    }

    private void updateFloatingBackButtonText(boolean isEnabled) {
        if (floatingButtonToggle != null) {
            floatingButtonToggle.setText(isEnabled ? "关闭悬浮键" : "开启悬浮键");
        }
    }
    
    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(Menu.NONE, 1, Menu.NONE, "显示所有应用")
            .setCheckable(true)
            .setChecked(getSharedPreferences("app_preferences", MODE_PRIVATE)
                .getBoolean("show_all_apps", false));
                
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                boolean showAllApps = !item.isChecked();
                item.setChecked(showAllApps);
                getSharedPreferences("app_preferences", MODE_PRIVATE)
                    .edit()
                    .putBoolean("show_all_apps", showAllApps)
                    .apply();
                    
                reload(showAllApps);
                return true;
            }
            return false;
        });
        
        popup.show();
    }

    public static void start(Context context, int displayId) {
        if (context == null) {
            return;
        }
        Intent intent = new Intent(context, LauncherActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(EXTRA_TARGET_DISPLAY_ID, displayId);
        context.startActivity(intent);
    }
}
