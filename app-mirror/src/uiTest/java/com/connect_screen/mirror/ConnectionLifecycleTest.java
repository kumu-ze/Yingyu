package com.connect_screen.mirror;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import com.connect_screen.mirror.job.CreateVirtualDisplay;
import com.connect_screen.mirror.job.MirrorDisplayMonitor;
import com.connect_screen.mirror.shizuku.IUserService;
import com.connect_screen.shared.ControlTarget;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDisplayManager;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ConnectionLifecycleTest {
    @Test public void unplugOnlyClosesControlsBoundToThatDisplay() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity host = controller.setup().get();
            int output = ShadowDisplayManager.addDisplay("w1280dp-h720dp-land-mdpi");
            int other = ShadowDisplayManager.addDisplay("w800dp-h480dp-land-mdpi");
            ControlTarget target = new ControlTarget(host, output);
            try {
                ShadowDisplayManager.removeDisplay(other);
                shadowOf(Looper.getMainLooper()).idle();
                assertFalse(host.isFinishing());
                ShadowDisplayManager.removeDisplay(output);
                shadowOf(Looper.getMainLooper()).idle();
                assertTrue(host.isFinishing());
            } finally {
                target.close();
            }
        }
    }

    @Test public void controlsCloseIfDisplayDisappearedDuringLaunch() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity host = controller.setup().get();
            int output = ShadowDisplayManager.addDisplay("w1280dp-h720dp-land-mdpi");
            ShadowDisplayManager.removeDisplay(output);
            ControlTarget target = new ControlTarget(host, output);
            assertTrue(host.isFinishing());
            target.close();
        }
    }

    @Test public void autoSleepRequiresLiveOutputAndWakesOnVolumeOrDisconnect() {
        try (ActivityController<MirrorMainActivity> controller = Robolectric.buildActivity(MirrorMainActivity.class)) {
            MirrorMainActivity host = controller.setup().get();
            host.getSharedPreferences(MirrorSettingsActivity.PREF_NAME, 0).edit()
                    .putBoolean(Pref.KEY_AUTO_SCREEN_OFF, true).commit();
            int display = ShadowDisplayManager.addDisplay("w1920dp-h1080dp-land-mdpi");
            boolean[] blank = { false };
            State.userService = (IUserService) Proxy.newProxyInstance(IUserService.class.getClassLoader(),
                    new Class<?>[]{IUserService.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isPanelBlank": return blank[0];
                            case "blankInternalDisplay": blank[0] = true; return true;
                            case "setScreenPower": blank[0] = false; return true;
                            default: return null;
                        }
                    });
            try {
                CreateVirtualDisplay.powerOffScreen();
                assertFalse(blank[0]);
                State.lastSingleAppDisplay = display;
                CreateVirtualDisplay.powerOffScreen();
                assertTrue(blank[0]);
                assertFalse(CreateVirtualDisplay.wakeOnVolumeKey(KeyEvent.KEYCODE_BACK));
                assertTrue(CreateVirtualDisplay.wakeOnVolumeKey(KeyEvent.KEYCODE_VOLUME_DOWN));
                assertFalse(blank[0]);
                assertFalse(CreateVirtualDisplay.wakeOnVolumeKey(KeyEvent.KEYCODE_VOLUME_UP));
                CreateVirtualDisplay.powerOffScreen();
                assertTrue(blank[0]);
                MirrorDisplayMonitor.endSession();
                assertFalse(blank[0]);
                assertFalse(State.isProjecting());
                ShadowDisplayManager.removeDisplay(display);
                State.lastSingleAppDisplay = display;
                CreateVirtualDisplay.powerOffScreen();
                assertFalse(blank[0]);
            } finally {
                State.lastSingleAppDisplay = 0;
                State.userService = null;
            }
        }
    }
}
