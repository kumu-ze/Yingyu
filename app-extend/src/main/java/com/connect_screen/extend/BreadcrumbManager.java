package com.connect_screen.extend;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the small navigation stack used by the single-activity UI.
 * FragmentManager's back stack is deliberately not mixed with this stack;
 * one source of truth keeps breadcrumb clicks and system back consistent.
 */
public class BreadcrumbManager {
    private static final String TAG = "BreadcrumbManager";

    private final LinearLayout breadcrumb;
    private final FragmentManager fragmentManager;
    private final List<Destination> destinations = new ArrayList<>();
    private boolean renderPending;

    public BreadcrumbManager(Context context, FragmentManager fragmentManager,
                             LinearLayout breadcrumb) {
        this.breadcrumb = breadcrumb;
        this.fragmentManager = fragmentManager;
    }

    public void pushBreadcrumb(String label, FragmentFactory fragmentFactory) {
        if (fragmentFactory == null) {
            return;
        }

        String safeLabel = label == null ? "" : label.trim();
        if (safeLabel.isEmpty()) {
            return;
        }

        if (!destinations.isEmpty()
                && safeLabel.equals(destinations.get(destinations.size() - 1).label)) {
            refreshCurrentFragment();
            return;
        }

        destinations.add(new Destination(safeLabel, fragmentFactory));
        renderCurrent();
    }

    public void showExternalDisplay(int id) {
        // Automatic reconnect can run while the user is still on the home page.
        if (destinations.size() > 1 && fragmentManager.findFragmentById(R.id.fragmentContainer) instanceof DisplayDetailFragment) {
            destinations.remove(destinations.size() - 1);
        }
        pushBreadcrumb("独立副屏 " + id, () -> DisplayDetailFragment.newInstance(id));
    }

    public void popBreadcrumb() {
        if (destinations.size() <= 1) {
            Activity activity = State.getCurrentActivity();
            if (activity != null) {
                activity.finish();
            }
            return;
        }

        destinations.remove(destinations.size() - 1);
        renderCurrent();
    }

    public void refreshCurrentFragment() {
        if (!destinations.isEmpty()) {
            renderCurrent();
        }
    }

    /** Retry a navigation change deferred while FragmentManager had saved its state. */
    public void onHostResumed() {
        if (renderPending && !fragmentManager.isStateSaved() && !destinations.isEmpty()) {
            renderCurrent();
        }
    }

    public LinearLayout getBreadcrumbView() {
        return breadcrumb;
    }

    private void renderCurrent() {
        updateBreadcrumbView();
        if (fragmentManager.isStateSaved()) {
            renderPending = true;
            return;
        }
        renderPending = false;

        Destination destination = destinations.get(destinations.size() - 1);
        try {
            Fragment fragment = destination.factory.createFragment();
            if (fragment == null) {
                throw new IllegalStateException("FragmentFactory returned null");
            }
            fragmentManager.beginTransaction()
                    .setReorderingAllowed(true)
                    .replace(R.id.fragmentContainer, fragment)
                    .commit();
        } catch (RuntimeException exception) {
            Log.e(TAG, "Unable to open destination: " + destination.label, exception);
        }
    }

    private void updateBreadcrumbView() {
        if (breadcrumb.getParent() instanceof View) {
            ((View) breadcrumb.getParent()).setVisibility(destinations.size() > 1 ? View.VISIBLE : View.GONE);
        }
        breadcrumb.removeAllViews();
        for (int index = 0; index < destinations.size(); index++) {
            if (index > 0) {
                TextView separator = createTextView("›");
                separator.setTextColor(color(R.color.text_hint));
                separator.setTextSize(18);
                separator.setPadding(dp(3), 0, dp(3), 0);
                breadcrumb.addView(separator);
            }

            final int destinationIndex = index;
            TextView pathView = createTextView(destinations.get(index).label);
            pathView.setTextSize(13);
            pathView.setMinHeight(dp(40));
            pathView.setGravity(Gravity.CENTER_VERTICAL);
            pathView.setPadding(dp(7), 0, dp(7), 0);

            boolean isCurrent = index == destinations.size() - 1;
            pathView.setTextColor(color(isCurrent ? R.color.text_primary : R.color.primary));
            pathView.setTypeface(null, isCurrent ? Typeface.BOLD : Typeface.NORMAL);
            pathView.setClickable(!isCurrent);
            pathView.setFocusable(!isCurrent);
            if (!isCurrent) {
                pathView.setOnClickListener(v -> navigateTo(destinationIndex));
            }
            breadcrumb.addView(pathView);
        }

        breadcrumb.post(() -> {
            ViewParent parent = breadcrumb.getParent();
            if (parent instanceof HorizontalScrollView) {
                ((HorizontalScrollView) parent).fullScroll(View.FOCUS_RIGHT);
            }
        });
    }

    private void navigateTo(int index) {
        if (index < 0 || index >= destinations.size() - 1) {
            return;
        }
        destinations.subList(index + 1, destinations.size()).clear();
        renderCurrent();
    }

    private TextView createTextView(String text) {
        TextView view = new TextView(breadcrumb.getContext());
        view.setText(text);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private int color(int resourceId) {
        return breadcrumb.getResources().getColor(resourceId);
    }

    private int dp(int value) {
        return Math.round(value * breadcrumb.getResources().getDisplayMetrics().density);
    }

    private static class Destination {
        final String label;
        final FragmentFactory factory;

        Destination(String label, FragmentFactory factory) {
            this.label = label;
            this.factory = factory;
        }
    }

    public interface FragmentFactory {
        Fragment createFragment();
    }
}
