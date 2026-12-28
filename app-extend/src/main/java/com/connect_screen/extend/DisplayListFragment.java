package com.connect_screen.extend;

import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Display;
import android.widget.TextView;
import android.widget.Button;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;

public class DisplayListFragment extends Fragment implements DisplayManager.DisplayListener {
    private DisplayManager manager;
    private final List<Display> displays = new ArrayList<>();
    private final DisplayAdapter adapter = new DisplayAdapter(displays, this::onDisplayItemClick);

    @Override public void onStart() {
        super.onStart();
        if (manager == null) return;
        manager.registerDisplayListener(this, new android.os.Handler(android.os.Looper.getMainLooper()));
        reload();
    }

    @Override public void onStop() {
        if (manager != null) manager.unregisterDisplayListener(this);
        super.onStop();
    }

    @Override public void onDestroyView() {
        View root = getView();
        if (root != null) ((RecyclerView) root.findViewById(R.id.recyclerView)).setAdapter(null);
        manager = null;
        displays.clear();
        super.onDestroyView();
    }

    @Override public void onDisplayAdded(int id) { reload(); }
    @Override public void onDisplayRemoved(int id) { reload(); }
    @Override public void onDisplayChanged(int id) { reload(); }

    private void reload() {
        if (manager == null || getView() == null) return;
        displays.clear();
        for (Display display : manager.getDisplays()) {
            if (display == null || !display.isValid()) continue;
            int id = display.getDisplayId();
            if (id != State.bridgeDisplayId && id != State.mirrorDisplayId) displays.add(display);
        }
        displays.sort((a, b) -> Boolean.compare(a.getDisplayId() == 0, b.getDisplayId() == 0));
        boolean hasOutput = !displays.isEmpty() && displays.get(0).getDisplayId() != Display.DEFAULT_DISPLAY;
        ((TextView) getView().findViewById(R.id.headerText)).setText(hasOutput
                ? "选择外接显示器，在详情页打开副屏应用。" : "暂未发现外屏，接入视频线后会自动显示。");
        adapter.notifyDataSetChanged();
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_display_list, container, false);

        Context context = requireContext();
        manager = context.getSystemService(DisplayManager.class);
        RecyclerView list = view.findViewById(R.id.recyclerView);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(adapter);

        // 添加按钮点击事件
        view.findViewById(R.id.btnOpenCast).setOnClickListener(v -> {
            Intent intent = new Intent();
            intent.setAction(android.provider.Settings.ACTION_CAST_SETTINGS);
            try {
                context.startActivity(intent);
            } catch (ActivityNotFoundException exception) {
                State.log("系统没有可用的投屏设置页面: " + exception.getMessage());
            }
        });

        return view;
    }

    private void onDisplayItemClick(Display display) {
        BreadcrumbManager manager = State.breadcrumbManager;
        if (manager != null && display != null && display.isValid()) {
            manager.pushBreadcrumb("屏幕 " + display.getDisplayId(),
                    () -> DisplayDetailFragment.newInstance(display.getDisplayId()));
        }
    }

    // 修改适配器类
    private static class DisplayAdapter extends RecyclerView.Adapter<DisplayAdapter.ViewHolder> {
        private final List<Display> displayList;
        private final OnDisplayClickListener clickListener;

        // 新增接口
        interface OnDisplayClickListener {
            void onDisplayClick(Display display);
        }

        // 修改构造函数
        public DisplayAdapter(List<Display> displayList, OnDisplayClickListener listener) {
            this.displayList = displayList;
            this.clickListener = listener;
        }

        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_display, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(ViewHolder holder, int position) {
            Display display = displayList.get(position);
            android.graphics.Point size = new android.graphics.Point();
            display.getRealSize(size);
            boolean internal = display.getDisplayId() == Display.DEFAULT_DISPLAY;
            holder.displayId.setText(display.getName());
            holder.displayName.setText(size.x + " × " + size.y + "   ·   " + Math.round(display.getRefreshRate())
                    + " Hz   ·   " + (internal ? "主屏" : "ID " + display.getDisplayId()));
            holder.btnViewDetail.setText(internal ? "参数" : "管理");

            // 设置整个项目的点击事件
            holder.itemView.setOnClickListener(v -> clickListener.onDisplayClick(display));
            // 设置按钮的点击事件
            holder.btnViewDetail.setOnClickListener(v -> clickListener.onDisplayClick(display));
        }

        @Override
        public int getItemCount() {
            return displayList.size();
        }

        public static class ViewHolder extends RecyclerView.ViewHolder {
            public final TextView displayId;
            public final TextView displayName;
            public final Button btnViewDetail;  // 添加按钮引用

            public ViewHolder(View view) {
                super(view);
                displayId = view.findViewById(R.id.display_id);
                displayName = view.findViewById(R.id.display_name);
                btnViewDetail = view.findViewById(R.id.btn_view_detail);  // 初始化按钮
            }
        }
    }
}
