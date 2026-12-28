package com.connect_screen.extend;

import android.app.ActivityOptions;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;


import com.connect_screen.extend.shizuku.ServiceUtils;
import com.connect_screen.extend.shizuku.ShizukuUtils;

import java.util.List;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Locale;

public class AppListAdapter extends RecyclerView.Adapter<AppListAdapter.ViewHolder> {
    private static final String LAUNCH_TIME_PREFIX = "launch_time_";
    private List<ApplicationInfo> appList;
    private List<ApplicationInfo> filteredList;
    private int targetDisplayId;
    private SharedPreferences sharedPreferences;
    private final PackageManager packageManager;
    private final java.util.Map<String, String> labels = new java.util.HashMap<>();

    private String label(ApplicationInfo app) {
        return labels.computeIfAbsent(app.packageName, ignored -> app.loadLabel(packageManager).toString());
    }

    public AppListAdapter(List<ApplicationInfo> appList, PackageManager packageManager, int targetDisplayId, SharedPreferences sharedPreferences) {
        this.packageManager = packageManager;
        this.targetDisplayId = targetDisplayId;
        this.sharedPreferences = sharedPreferences;
        this.appList = appList == null
                ? new ArrayList<>()
                : new ArrayList<>(appList);
        sortAppList(this.appList);
        this.filteredList = new ArrayList<>(this.appList);
    }

    private void sortAppList(List<ApplicationInfo> appList) {
        Collections.sort(appList, (app1, app2) -> {
            Long time1 = sharedPreferences.getLong(LAUNCH_TIME_PREFIX + app1.packageName, 0L);
            Long time2 = sharedPreferences.getLong(LAUNCH_TIME_PREFIX + app2.packageName, 0L);
            
            if (time1.equals(time2)) {
                return label(app1).compareToIgnoreCase(label(app2));
            }
            return time2.compareTo(time1);
        });
    }

    public void filter(String query) {
        String normalizedQuery = query == null
                ? ""
                : query.trim().toLowerCase(Locale.ROOT);
        filteredList.clear();
        if (normalizedQuery.isEmpty()) {
            filteredList.addAll(appList);
        } else {
            for (ApplicationInfo app : appList) {
                String appName = label(app).toLowerCase(Locale.ROOT);
                String packageName = app.packageName.toLowerCase(Locale.ROOT);
                if (appName.contains(normalizedQuery) || packageName.contains(normalizedQuery)) {
                    filteredList.add(app);
                }
            }
        }
        notifyDataSetChanged();
    }

    public void updateAppList(List<ApplicationInfo> newAppList) {
        this.appList = newAppList == null
                ? new ArrayList<>()
                : new ArrayList<>(newAppList);
        sortAppList(this.appList);
        this.filteredList = new ArrayList<>(this.appList);
        notifyDataSetChanged();
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_app, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        ApplicationInfo app = filteredList.get(position);
        holder.text1.setText(label(app));
        holder.text2.setText(app.packageName);
        
        try {
            holder.appIcon.setImageDrawable(packageManager.getApplicationIcon(app.packageName));
        } catch (PackageManager.NameNotFoundException e) {
            holder.appIcon.setImageResource(android.R.drawable.sym_def_app_icon);
        }

        holder.btnLaunch.setOnClickListener(v -> {
            if (!ShizukuUtils.hasPermission() && sharedPreferences.getLong(LAUNCH_TIME_PREFIX + app.packageName, 0) == 0) {
                Toast.makeText(v.getContext(), "请先在主屏打开一次此应用，或授权 Shizuku 后再投屏。", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ServiceUtils.launchPackage(v.getContext(), app.packageName, targetDisplayId)) {
                Toast.makeText(v.getContext(), "投屏未启动，请检查外屏和 Shizuku 授权", Toast.LENGTH_SHORT).show();
                return;
            }
            sharedPreferences.edit()
                    .putString("LAST_PACKAGE_NAME", app.packageName)
                    .putLong(LAUNCH_TIME_PREFIX + app.packageName, System.currentTimeMillis())
                    .apply();
            if (State.floatingButtonService != null) {
                State.floatingButtonService.onSingleAppLaunched();
            }
        });
        holder.btnLaunchToDefaultDisplay.setOnClickListener(v -> {
            Intent launchIntent = packageManager.getLaunchIntentForPackage(app.packageName);
            if (launchIntent != null) {
                sharedPreferences.edit()
                        .putLong(LAUNCH_TIME_PREFIX + app.packageName, System.currentTimeMillis())
                        .apply();
                ActivityOptions options = ActivityOptions.makeBasic();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    options.setLaunchDisplayId(Display.DEFAULT_DISPLAY);
                }
                try {
                    v.getContext().startActivity(launchIntent, options.toBundle());
                } catch (ActivityNotFoundException exception) {
                    Toast.makeText(v.getContext(), "无法打开该应用", Toast.LENGTH_SHORT).show();
                }
            } else {
                Toast.makeText(v.getContext(), "该应用没有可启动的入口", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public int getItemCount() {
        return filteredList.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView appIcon;
        TextView text1;
        TextView text2;
        Button btnLaunch;
        Button btnLaunchToDefaultDisplay;

        ViewHolder(View view) {
            super(view);
            appIcon = view.findViewById(R.id.app_icon);
            text1 = view.findViewById(R.id.text1);
            text2 = view.findViewById(R.id.text2);
            btnLaunch = view.findViewById(R.id.btn_launch);
            btnLaunchToDefaultDisplay = view.findViewById(R.id.btn_launch_to_default_display);
        }
    }
}
