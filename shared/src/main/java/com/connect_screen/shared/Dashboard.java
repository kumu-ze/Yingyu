package com.connect_screen.shared;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** A single view hierarchy preserves controls and listeners across freeform resizes. */
public final class Dashboard extends LinearLayout {
    public Dashboard(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBaselineAligned(false);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        float density = getResources().getDisplayMetrics().density;
        int width = MeasureSpec.getSize(widthSpec);
        boolean wide = width >= 700 * density;
        setOrientation(wide ? HORIZONTAL : VERTICAL);
        int gap = Math.round(20 * density);
        for (int i = 0; i < getChildCount(); i++) {
            LayoutParams p = (LayoutParams) getChildAt(i).getLayoutParams();
            p.width = wide ? 0 : LayoutParams.MATCH_PARENT;
            p.weight = wide ? (i == 0 ? 0.93f : 1.07f) : 0;
            p.leftMargin = 0;
            p.rightMargin = wide && i == 0 ? gap : 0;
            p.bottomMargin = !wide && i == 0 ? Math.round(4 * density) : 0;
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
