package com.connect_screen.shared;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.appcompat.widget.SwitchCompat;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LayoutSmokeTest {
    @Test @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    public void phoneDay() { verify(360, 800, false); }

    @Test @Config(qualifiers = "w1105dp-h692dp-land-night-mdpi")
    public void tabletNight() { verify(1105, 692, true); }

    @Test @Config(qualifiers = "w320dp-h600dp-port-night-mdpi")
    public void smallWindow() { verify(320, 600, false); }

    private int resource(Context context, String type, String name) {
        int id = context.getResources().getIdentifier(name, type, context.getPackageName());
        assertTrue(type + "/" + name, id != 0);
        return id;
    }

    private View inflate(Context context, String layout, int width, int height) {
        View tree = LayoutInflater.from(context).inflate(resource(context, "layout", layout), null, false);
        tree.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        tree.layout(0, 0, width, height);
        return tree;
    }

    private Dashboard dashboard(View node) {
        if (node instanceof Dashboard) return (Dashboard) node;
        if (node instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) node;
            for (int i = 0; i < parent.getChildCount(); i++) {
                Dashboard result = dashboard(parent.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }

    private void verify(int width, int height, boolean wide) {
        Context app = RuntimeEnvironment.getApplication();
        Context context = new ContextThemeWrapper(app, resource(app, "style", "AppTheme"));
        boolean mirror = app.getPackageName().endsWith(".mirror");
        View home = inflate(context, mirror ? "activity_main" : "fragment_home", width, height);
        Dashboard grid = dashboard(home);
        assertNotNull(grid);
        assertEquals(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL, grid.getOrientation());
        View first = grid.getChildAt(0);
        View second = grid.getChildAt(1);
        if (wide) assertTrue(second.getLeft() - first.getRight() >= 16);
        else assertTrue(second.getTop() >= first.getBottom());
        assertTrue(first.getWidth() >= 260 && second.getWidth() >= 260);
        View sleep = home.findViewById(resource(context, "id", mirror ? "screenOffBtn" : "simulateScreenOffBtn"));
        assertTrue(sleep instanceof Button);
        assertTrue(sleep.getWidth() > 0 && sleep.getHeight() >= 48);
        View settings = inflate(context, mirror ? "activity_mirror_settings" : "fragment_settings", width, height);
        if (mirror) {
            assertTrue(settings.findViewById(resource(context, "id", "autoScreenOffCheckbox")) instanceof SwitchCompat);
            assertTrue(settings.findViewById(resource(context, "id", "dpiEditText")) instanceof android.widget.EditText);
        } else {
            inflate(context, "activity_main", width, height);
            inflate(context, "activity_launcher", width, height);
            inflate(context, "fragment_display_list", width, height);
            inflate(context, "fragment_display_detail", width, height);
        }
        View github = (mirror ? settings : home).findViewById(resource(context, "id", "githubButton"));
        assertTrue(github instanceof Button && github.getHeight() >= 48);
        inflate(context, "activity_touchpad", width, height);
    }
}
