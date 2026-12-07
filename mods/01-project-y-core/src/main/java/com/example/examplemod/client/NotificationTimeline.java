package com.example.examplemod.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Independent visible-time clocks; new arrivals do not wait for the previous card. */
final class NotificationTimeline<T> {
    private final List<T> entries = new ArrayList<>();
    private final IdentityHashMap<T, Clock> clocks = new IdentityHashMap<>();
    private int batchTotal;

    void add(T entry, boolean urgent) {
        int index = 0;
        if (!urgent) {
            while (index < entries.size() && clocks.get(entries.get(index)).urgent) index++;
        }
        batchTotal = entries.isEmpty() ? 1 : batchTotal + 1;
        entries.add(index, entry);
        clocks.put(entry, new Clock(urgent));
    }

    List<T> entries() { return List.copyOf(entries); }

    int total() {
        return entries.isEmpty() ? 0 : batchTotal;
    }

    int position() {
        return entries.isEmpty() ? 0 : Math.max(1, batchTotal - entries.size() + 1);
    }

    boolean dismissFirst() {
        if (entries.isEmpty()) {
            return false;
        }
        T removed = entries.remove(0);
        clocks.remove(removed);
        if (entries.isEmpty()) {
            batchTotal = 0;
        }
        return true;
    }

    int elapsed(T entry) {
        Clock clock = clocks.get(entry);
        return clock == null ? 0 : clock.elapsed;
    }

    void showing(T entry, int duration) {
        Clock clock = clocks.get(entry);
        if (clock != null) {
            clock.visible = true;
            clock.duration = Math.max(1, duration);
        }
    }

    void tick(boolean paused) {
        entries.removeIf(entry -> {
            Clock clock = clocks.get(entry);
            boolean expired = !paused && clock.visible && ++clock.elapsed >= clock.duration;
            clock.visible = false;
            if (expired) clocks.remove(entry);
            return expired;
        });
        if (entries.isEmpty()) {
            batchTotal = 0;
        }
    }

    void clear() {
        entries.clear();
        clocks.clear();
        batchTotal = 0;
    }

    private static final class Clock {
        final boolean urgent;
        int elapsed;
        int duration;
        boolean visible;

        Clock(boolean urgent) { this.urgent = urgent; }
    }
}
