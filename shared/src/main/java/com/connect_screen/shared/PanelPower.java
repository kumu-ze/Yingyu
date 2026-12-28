package com.connect_screen.shared;

import android.content.Context;
import android.hardware.display.IDisplayManager;
import android.os.Build;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;
import rikka.shizuku.SystemServiceHelper;

/** Runs in the authorized Shizuku user service. Only the default display is ever targeted. */
public final class PanelPower {
    private static final String TAG = "PanelPower";
    public interface LegacyPower { boolean apply(boolean blank); }

    interface Command { boolean apply(int route, boolean blank); }

    private final Command command;
    private final int sdk;
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private final Runnable onClientGone;
    private int route;
    static final int STATE = 1, BOOLEAN = 2, SURFACE = 3;

    public PanelPower(LegacyPower legacy, Runnable onClientGone) {
        this(Build.VERSION.SDK_INT, (method, blank) -> apply(method, blank, legacy), onClientGone);
    }

    PanelPower(int sdk, Command command, Runnable onClientGone) {
        this.sdk = sdk;
        this.command = command;
        this.onClientGone = onClientGone;
    }

    public synchronized boolean blank(IBinder client) throws RemoteException {
        if (client == null) return false;
        if (owner != null && !owner.isBinderAlive() && !restore()) return false;
        if (owner != null) return owner == client;
        IBinder.DeathRecipient listener = () -> onDeath(client);
        client.linkToDeath(listener, 0);
        death = listener;
        owner = client;
        // API 37 exposes (int, int). Older builds, including vendor backports,
        // can expose (int, boolean). Restore through the same working interface.
        if (sdk >= 35) {
            if (command.apply(STATE, true)) route = STATE;
            else if (command.apply(BOOLEAN, true)) route = BOOLEAN;
        }
        if (route == 0 && sdk < 37 && command.apply(SURFACE, true)) route = SURFACE;
        if (route == 0) detach();
        return route != 0;
    }

    public synchronized boolean restore() {
        if (route == 0) return true;
        if (!command.apply(route, false)) return false;
        route = 0;
        detach();
        return true;
    }

    private void detach() {
        IBinder client = owner;
        IBinder.DeathRecipient listener = death;
        owner = null;
        death = null;
        if (client != null && listener != null && client.isBinderAlive()) {
            try { client.unlinkToDeath(listener, 0); }
            catch (RuntimeException ignored) { /* Binder death raced with disconnect. */ }
        }
    }

    private synchronized void onDeath(IBinder client) {
        // An old callback can still be queued after unlinkToDeath.
        if (client != owner) return;
        if (restore()) onClientGone.run();
    }

    public synchronized boolean isBlank() { return route != 0; }

    private static boolean apply(int method, boolean blank, LegacyPower legacy) {
        try {
            if (method == SURFACE) return legacy.apply(blank);
            IDisplayManager dm = IDisplayManager.Stub.asInterface(
                    SystemServiceHelper.getSystemService(Context.DISPLAY_SERVICE));
            if (dm == null) return false;
            boolean result = method == STATE
                    ? dm.requestDisplayPower(Display.DEFAULT_DISPLAY, DisplayPolicy.requestedState(blank))
                    : dm.requestDisplayPower(Display.DEFAULT_DISPLAY, !blank);
            Log.i(TAG, "default display blank=" + blank + ", route=" + method + ", accepted=" + result);
            return result;
        } catch (Exception | LinkageError e) {
            Log.w(TAG, "Display power operation unavailable on route " + method, e);
            return false;
        }
    }
}
