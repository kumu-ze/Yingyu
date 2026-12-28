package com.connect_screen.mirror;

import android.content.Intent;
import android.view.View;
import android.widget.EditText;
import android.widget.SeekBar;
import androidx.appcompat.widget.SwitchCompat;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w1105dp-h692dp-land-mdpi")
public class SettingsUiTest {
    @Test public void dashboardControlsWorkWithoutAnOutput() {
        try (ActivityController<MirrorMainActivity> controller = Robolectric.buildActivity(MirrorMainActivity.class)) {
            MirrorMainActivity host = controller.setup().get();
            assertFalse(host.findViewById(R.id.screenOffBtn).isEnabled());
            assertFalse(host.findViewById(R.id.touchScreenBtn).isEnabled());
            assertEquals(View.GONE, host.findViewById(R.id.diagnosticsPanel).getVisibility());
            host.findViewById(R.id.diagnosticsBtn).performClick();
            assertEquals(View.VISIBLE, host.findViewById(R.id.diagnosticsPanel).getVisibility());
            SwitchCompat autoSleep = host.findViewById(R.id.autoSleepSwitch);
            autoSleep.performClick();
            assertEquals(autoSleep.isChecked(), Pref.getAutoScreenOff());
            assertFalse(State.isProjecting());
        }
    }

    @Test public void dpiSwitchesAndDriverVisibility() {
        try (ActivityController<MirrorSettingsActivity> controller = Robolectric.buildActivity(MirrorSettingsActivity.class)) {
            MirrorSettingsActivity host = controller.setup().get();
            assertEquals(BuildConfig.DISPLAYLINK ? View.VISIBLE : View.GONE,
                    host.findViewById(R.id.displaylinkSection).getVisibility());
            SwitchCompat sleep = host.findViewById(R.id.autoScreenOffCheckbox);
            sleep.setChecked(true);
            assertTrue(host.getSharedPreferences(MirrorSettingsActivity.PREF_NAME, 0)
                    .getBoolean(Pref.KEY_AUTO_SCREEN_OFF, false));
            EditText dpi = host.findViewById(R.id.dpiEditText);
            SeekBar slider = host.findViewById(R.id.dpiSlider);
            dpi.setText("480");
            host.findViewById(R.id.dpiConfirmButton).performClick();
            assertEquals(480, slider.getProgress());
            assertEquals(480, host.getSharedPreferences(MirrorSettingsActivity.PREF_NAME, 0)
                    .getInt(Pref.KEY_SINGLE_APP_DPI, 0));
            dpi.setText("999");
            host.findViewById(R.id.dpiConfirmButton).performClick();
            assertEquals(600, slider.getProgress());
        }
    }

    @Test public void offlineShizukuButtonExplainsSetupWithoutStartingAnExternalApp() {
        try (ActivityController<MirrorMainActivity> controller = Robolectric.buildActivity(MirrorMainActivity.class)) {
            MirrorMainActivity host = controller.setup().get();
            android.widget.Button help = host.findViewById(R.id.shizukuPermissionBtn);
            assertEquals(host.getString(R.string.shizuku_guide), help.getText().toString());
            help.performClick();
            android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            android.widget.TextView guide = dialog.findViewById(android.R.id.message);
            assertTrue(guide.getText().toString().contains("回到映屿"));
            dialog.dismiss();
        }
    }

    @Test public void opensMaintainerProfile() {
        try (ActivityController<MirrorSettingsActivity> controller = Robolectric.buildActivity(MirrorSettingsActivity.class)) {
            MirrorSettingsActivity host = controller.setup().get();
            host.findViewById(R.id.githubButton).performClick();
            Intent opened = org.robolectric.Shadows.shadowOf(host).getNextStartedActivity();
            assertNotNull(opened);
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertEquals("https://github.com/kumu-ze", opened.getDataString());
            assertFalse(host.isFinishing());
        }
    }
}
