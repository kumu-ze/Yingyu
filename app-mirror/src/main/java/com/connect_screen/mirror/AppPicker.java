package com.connect_screen.mirror;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class AppPicker {
    interface Selected { void select(String pkg, String name); }

    private static final class Entry {
        String pkg, label;
        ResolveInfo app;
    }

    static void show(Activity activity, Selected selection) {
        PackageManager pm = activity.getPackageManager();
        int unit = Math.round(activity.getResources().getDisplayMetrics().density * 4);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(5 * unit, 3 * unit, 5 * unit, 0);
        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setHint("搜索应用或包名");
        search.setBackgroundResource(R.drawable.field_bg);
        search.setPadding(4 * unit, 3 * unit, 4 * unit, 3 * unit);
        panel.addView(search, -1, -2);
        ListView list = new ListView(activity);
        list.setDivider(null);
        panel.addView(list, -1, Math.min(90 * unit, activity.getResources().getDisplayMetrics().heightPixels / 2));
        TextView empty = new TextView(activity);
        empty.setPadding(unit, unit * 4, unit, unit * 4);
        empty.setText("正在读取应用…");
        panel.addView(empty);
        list.setEmptyView(empty);
        ArrayAdapter<Entry> adapter = new ArrayAdapter<Entry>(activity, android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView row = recycled == null ? new TextView(activity) : (TextView) recycled;
                Entry entry = getItem(position);
                row.setText(entry.label);
                row.setTextSize(16);
                row.setPadding(unit, 3 * unit, unit, 3 * unit);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                Drawable icon = entry.app.loadIcon(pm);
                icon.setBounds(0, 0, unit * 9, unit * 9);
                row.setCompoundDrawablesRelative(icon, null, null, null);
                row.setCompoundDrawablePadding(3 * unit);
                return row;
            }
        };
        list.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("选择副屏应用")
                .setView(panel).setNegativeButton("取消", null).show();
        list.setOnItemClickListener((parent, view, position, id) -> {
            Entry item = adapter.getItem(position);
            dialog.dismiss();
            selection.select(item.pkg, item.label);
        });
        List<Entry> all = new ArrayList<>();
        Runnable filter = () -> {
            String keyword = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            adapter.setNotifyOnChange(false);
            adapter.clear();
            for (Entry entry : all) {
                if ((entry.label + " " + entry.pkg).toLowerCase(Locale.ROOT).contains(keyword)) adapter.add(entry);
            }
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) { filter.run(); }
        });
        new Thread(() -> {
            List<Entry> results = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(activity.getPackageName()) || !seen.add(pkg)) continue;
                Entry item = new Entry();
                item.pkg = pkg;
                item.label = info.loadLabel(pm).toString();
                item.app = info;
                results.add(item);
            }
            Collator order = Collator.getInstance();
            results.sort((a, b) -> order.compare(a.label, b.label));
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || activity.isDestroyed()) return;
                all.addAll(results);
                empty.setText("未找到匹配的应用");
                filter.run();
            });
        }, "AppPicker").start();
    }
}
