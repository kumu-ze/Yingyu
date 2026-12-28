package com.connect_screen.extend;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.connect_screen.shared.GitHubLink;
import com.connect_screen.extend.job.AcquireShizuku;
import com.connect_screen.extend.shizuku.ShizukuUtils;

/** The entry screen for the extended-display workflow. */
public class HomeFragment extends Fragment implements android.hardware.display.DisplayManager.DisplayListener {
    @Override public void onStart() {
        super.onStart();
        requireContext().getSystemService(android.hardware.display.DisplayManager.class)
                .registerDisplayListener(this, new android.os.Handler(android.os.Looper.getMainLooper()));
    }

    @Override public void onStop() {
        requireContext().getSystemService(android.hardware.display.DisplayManager.class).unregisterDisplayListener(this);
        super.onStop();
    }

    @Override public void onDisplayAdded(int id) { refreshUi(); }
    @Override public void onDisplayRemoved(int id) { refreshUi(); }
    @Override public void onDisplayChanged(int id) { refreshUi(); }

    private TextView shizukuStatus;
    private Button shizukuPermissionButton;
    private Button simulateScreenOffButton;
    private View shizukuStatusDot;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        bindViews(view);
        setupNavigation(view);
        setupActions(view);
        refreshUi();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshUi();
    }

    private void bindViews(View view) {
        shizukuStatus = view.findViewById(R.id.shizukuStatus);
        shizukuPermissionButton = view.findViewById(R.id.shizukuPermissionBtn);
        simulateScreenOffButton = view.findViewById(R.id.simulateScreenOffBtn);
        shizukuStatusDot = view.findViewById(R.id.shizukuStatusDot);
    }

    private void setupNavigation(View view) {
        TextView statusPrefix = view.findViewById(R.id.shizukuStatusPrefix);
        statusPrefix.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));

        statusPrefix.setOnClickListener(v -> navigate("什么是 Shizuku?", ShizukuFragment::new));

        view.findViewById(R.id.displayDeviceBtn)
                .setOnClickListener(v -> navigate("屏幕", DisplayListFragment::new));
        view.findViewById(R.id.shizukuBtn)
                .setOnClickListener(v -> navigate("Shizuku", ShizukuFragment::new));
        view.findViewById(R.id.githubButton).setOnClickListener(GitHubLink::open);
    }

    private void setupActions(View view) {
        shizukuPermissionButton.setOnClickListener(v -> State.startNewJob(new AcquireShizuku()));

        view.findViewById(R.id.inputDeviceBtn).setOnClickListener(v -> {
            if (ShizukuUtils.hasPermission()) {
                navigate("设置", SettingsFragment::new);
            } else {
                Toast.makeText(requireContext(), "需要先授权 Shizuku", Toast.LENGTH_SHORT).show();
            }
        });

        simulateScreenOffButton.setOnClickListener(v -> openPureBlackScreen());
        view.findViewById(R.id.touchpadBtn).setOnClickListener(v -> openTouchpad());
    }

    private void navigate(String label, BreadcrumbManager.FragmentFactory factory) {
        BreadcrumbManager manager = State.breadcrumbManager;
        if (manager != null) {
            manager.pushBreadcrumb(label, factory);
        }
    }

    private void openPureBlackScreen() {
        if (State.lastSingleAppDisplay <= 0) {
            showHelp();
            return;
        }
        Intent intent = new Intent(requireContext(), PureBlackActivity.class);
        startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY).toBundle());
    }

    private void openTouchpad() {
        if (State.lastSingleAppDisplay <= 0) {
            showHelp();
            return;
        }
        TouchpadActivity.startTouchpad(requireContext(), State.lastSingleAppDisplay, false);
    }

    private void refreshUi() {
        if (!isAdded() || shizukuStatus == null) {
            return;
        }
        updateShizukuStatus();
        View root = getView();
        if (root == null) return;
        android.hardware.display.DisplayManager manager =
                requireContext().getSystemService(android.hardware.display.DisplayManager.class);
        android.view.Display target = manager == null || State.lastSingleAppDisplay <= 0 ? null
                : manager.getDisplay(State.lastSingleAppDisplay);
        android.view.Display[] outputs = manager == null ? new android.view.Display[0]
                : manager.getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        android.view.Display output = target != null ? target : outputs.length > 0 ? outputs[0] : null;
        ((TextView) root.findViewById(R.id.statusLabel)).setText(target != null ? "异屏运行中"
                : output != null ? "已发现外屏" : "等待连接");
        ((TextView) root.findViewById(R.id.mirrorStatus)).setText(output == null
                ? "连接外屏后，选择要独立运行的应用。"
                : output.getName() + "  ·  " + Math.round(output.getRefreshRate()) + " Hz");
        root.findViewById(R.id.statusIndicator).setBackgroundResource(output == null
                ? R.drawable.status_pill_idle : R.drawable.status_pill_connected);
        ((TextView) root.findViewById(R.id.controlHint)).setText(target == null
                ? "从「管理显示器」选择应用后，即可使用快捷控制。" : "轻触退出黑屏，硬件息屏时按音量键恢复。");

        boolean useRealScreenOff = requireContext()
                .getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getBoolean("use_real_screen_off", false);
        simulateScreenOffButton.setText(useRealScreenOff ? "主屏息屏" : "低亮度黑屏");
    }

    private void updateShizukuStatus() {
        boolean started = ShizukuUtils.hasShizukuStarted();
        boolean hasPermission = started && ShizukuUtils.hasPermission();

        if (!started) {
            shizukuStatus.setText("未启动");
            applyStatusStyle(R.color.warning, R.drawable.status_pill_warning);
            shizukuPermissionButton.setVisibility(View.GONE);
        } else if (!hasPermission) {
            shizukuStatus.setText("已启动，等待授权");
            applyStatusStyle(R.color.warning, R.drawable.status_pill_warning);
            shizukuPermissionButton.setVisibility(View.VISIBLE);
        } else {
            shizukuStatus.setText("已授权，可使用完整功能");
            applyStatusStyle(R.color.success, R.drawable.status_pill_connected);
            shizukuPermissionButton.setVisibility(View.GONE);
        }
    }

    private void applyStatusStyle(int colorRes, int dotRes) {
        shizukuStatus.setTextColor(ContextCompat.getColor(requireContext(), colorRes));
        shizukuStatusDot.setBackgroundResource(dotRes);
    }

    private void showHelp() {
        new AlertDialog.Builder(requireContext())
                .setTitle("还没有可用的投屏应用")
                .setMessage("请先连接外部屏幕，再从显示器列表启动单应用投屏。\n\n"
                        + "USB3.0 手机可以直接连接；USB2.0 手机可使用 DisplayLink 扩展坞，"
                        + "也可以使用系统无线投屏。")
                .setPositiveButton("知道了", null)
                .show();
    }
}
