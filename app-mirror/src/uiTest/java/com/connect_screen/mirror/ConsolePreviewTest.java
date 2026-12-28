package com.connect_screen.mirror;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

/** Draw the production view tree with Android fonts, with no device or user data. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35)
public class ConsolePreviewTest {
    @Test @Config(qualifiers = "zh-rCN-w1105dp-h692dp-land-notnight-mdpi")
    public void tablet() throws Exception {
        try (ActivityController<MirrorMainActivity> main = Robolectric.buildActivity(MirrorMainActivity.class)) {
            MirrorMainActivity activity = main.get();
            activity.getSharedPreferences(MirrorSettingsActivity.PREF_NAME, 0).edit()
                    .putBoolean(Pref.KEY_SINGLE_APP_MODE, true)
                    .putString(Pref.KEY_SELECTED_APP_NAME, "微软桌面")
                    .putInt(Pref.KEY_SINGLE_APP_DPI, 480).commit();
            main.setup();
            render(activity, "tablet-home", 1105, 692);
            try (ActivityController<MirrorSettingsActivity> settings = Robolectric.buildActivity(MirrorSettingsActivity.class)) {
                render(settings.setup().get(), "tablet-settings", 1105, 692);
            }
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w390dp-h850dp-port-night-xhdpi")
    public void phone() throws Exception {
        try (ActivityController<MirrorMainActivity> main = Robolectric.buildActivity(MirrorMainActivity.class)) {
            render(main.setup().get(), "phone-night", 780, 1700);
        }
    }

    private void render(Activity activity, String file, int width, int height) throws Exception {
        View root = activity.findViewById(android.R.id.content);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        root.jumpDrawablesToCurrentState();
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        File dir = new File(System.getProperty("console.preview.dir"));
        assertTrue(dir.mkdirs() || dir.isDirectory());
        try (FileOutputStream fileOut = new FileOutputStream(new File(dir, file + ".png"))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, fileOut));
        }
        assertNotEquals(image.getPixel(0, 0), image.getPixel(width / 4, height / 4));
    }
}
