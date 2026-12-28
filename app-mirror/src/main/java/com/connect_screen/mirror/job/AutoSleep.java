package com.connect_screen.mirror.job;

/** One request per connection. A late service callback must never blank a new session. */
final class AutoSleep {
    private int target = -1;
    private long generation;

    long schedule(int displayId) {
        target = displayId;
        return ++generation;
    }

    void cancel() {
        target = -1;
        ++generation;
    }

    boolean consume(long ticket, int displayId, boolean enabled) {
        if (ticket != generation) return false;
        boolean fire = enabled && target > 0 && target == displayId;
        cancel();
        return fire;
    }

    long ticket() { return generation; }
    boolean pending() { return target > 0; }
}
