package com.connect_screen.extend;

import android.content.Intent;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h800dp-port-mdpi")
public class NavigationUiTest {
    @Test public void displayNavigationAndBack() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
            MainActivity activity = controller.setup().get();
            activity.getSupportFragmentManager().executePendingTransactions();
            assertEquals(View.GONE, activity.findViewById(R.id.breadcrumbContainer).getVisibility());
            activity.findViewById(R.id.displayDeviceBtn).performClick();
            activity.getSupportFragmentManager().executePendingTransactions();
            assertNotNull(activity.findViewById(R.id.recyclerView));
            assertEquals(View.VISIBLE, activity.findViewById(R.id.breadcrumbContainer).getVisibility());
            activity.onBackPressed();
            activity.getSupportFragmentManager().executePendingTransactions();
            assertNotNull(activity.findViewById(R.id.displayDeviceBtn));
            assertFalse(activity.isFinishing());
        }
    }

    @Test public void opensMaintainerProfile() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
            MainActivity host = controller.setup().get();
            host.getSupportFragmentManager().executePendingTransactions();
            host.findViewById(R.id.githubButton).performClick();
            Intent opened = org.robolectric.Shadows.shadowOf(host).getNextStartedActivity();
            assertNotNull(opened);
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertEquals("https://github.com/kumu-ze", opened.getDataString());
            assertFalse(host.isFinishing());
        }
    }
}
