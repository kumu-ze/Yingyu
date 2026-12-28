package com.connect_screen.shared;

import android.os.IBinder;
import org.junit.Test;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class PanelPowerTest {
    private static final class Client {
        IBinder.DeathRecipient death;
        boolean alive = true;
        final IBinder binder = (IBinder) Proxy.newProxyInstance(IBinder.class.getClassLoader(),
                new Class[] {IBinder.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "isBinderAlive": return alive;
                        case "linkToDeath": death = (IBinder.DeathRecipient) args[0]; return null;
                        case "unlinkToDeath": assertSame(death, args[0]); death = null; return true;
                        default: throw new AssertionError(method.getName());
                    }
                });
    }

    @Test public void clientDeathRestoresExactlyOnce() throws Exception {
        List<Integer> calls = new ArrayList<>();
        PanelPower power = new PanelPower(37, (route, blank) -> {
            assertEquals(PanelPower.STATE, route);
            calls.add(DisplayPolicy.requestedState(blank));
            return true;
        }, () -> calls.add(99));
        Client client = new Client();
        assertTrue(power.blank(client.binder));
        assertTrue(power.blank(client.binder));
        assertFalse(power.blank(new Client().binder));
        client.alive = false;
        client.death.binderDied();
        assertFalse(power.isBlank());
        assertTrue(power.restore());
        assertEquals(Arrays.asList(1, 0, 99), calls);
    }

    @Test public void staleDeathDoesNotWakeNewOwner() throws Exception {
        PanelPower power = new PanelPower(37, (route, blank) -> true, () -> fail("wrong client"));
        Client first = new Client();
        Client second = new Client();
        power.blank(first.binder);
        IBinder.DeathRecipient stale = first.death;
        assertTrue(power.restore());
        assertNull(first.death);
        assertTrue(power.blank(second.binder));
        stale.binderDied();
        assertTrue(power.isBlank());
        assertTrue(power.restore());
        assertNull(second.death);
    }

    @Test public void refusedAndroid17PowerNeverUsesRawSurface() throws Exception {
        List<Integer> routes = new ArrayList<>();
        PanelPower power = new PanelPower(37, (route, blank) -> { routes.add(route); return false; }, () -> {});
        Client client = new Client();
        assertFalse(power.blank(client.binder));
        assertFalse(power.isBlank());
        assertNull(client.death);
        assertEquals(Arrays.asList(PanelPower.STATE, PanelPower.BOOLEAN), routes);
    }

    @Test public void vendorAndLegacyRestoreUseSameRouteAndCanRetry() throws Exception {
        for (int sdk : new int[]{28, 34, 35, 36}) {
            int expected = sdk >= 35 ? PanelPower.BOOLEAN : PanelPower.SURFACE;
            List<Integer> restores = new ArrayList<>();
            PanelPower power = new PanelPower(sdk, (route, blank) -> {
                if (blank) return route == expected;
                restores.add(route);
                return restores.size() > 1;
            }, () -> {});
            assertTrue(power.blank(new Client().binder));
            assertFalse(power.restore());
            assertTrue(power.isBlank());
            assertTrue(power.restore());
            assertEquals(Arrays.asList(expected, expected), restores);
        }
    }
}
