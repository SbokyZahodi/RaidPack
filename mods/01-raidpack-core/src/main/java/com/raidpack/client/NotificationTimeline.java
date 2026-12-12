package com.raidpack.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Sequential display queue: only the head card's reading clock runs, so a new
 * arrival waits behind the card already on screen instead of replacing it.
 * Urgent arrivals go directly behind the showing card (ahead of ordinary
 * waiting cards) without interrupting it.
 */
final class NotificationTimeline<T> {
    private final List<T> entries = new ArrayList<>();
    private final IdentityHashMap<T, Clock> clocks = new IdentityHashMap<>();
    private int batchTotal;

    void add(T entry, boolean urgent) {
        int index;
        if (entries.isEmpty()) {
            index = 0;
        } else if (urgent) {
            // Behind the showing head, but ahead of ordinary waiting cards;
            // already-waiting urgent cards keep their arrival order.
            index = 1;
            while (index < entries.size() && isUrgent(entries.get(index))) {
                index++;
            }
        } else {
            index = entries.size();
        }
        batchTotal = entries.isEmpty() ? 1 : batchTotal + 1;
        entries.add(index, entry);
        clocks.put(entry, new Clock(urgent));
    }

    private boolean isUrgent(T entry) {
        Clock clock = clocks.get(entry);
        return clock != null && clock.urgent;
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

    /** Marks the card visible on HUD; returns true only on the very first frame it is presented. */
    boolean showing(T entry, int duration) {
        Clock clock = clocks.get(entry);
        if (clock == null) {
            return false;
        }
        clock.visible = true;
        clock.duration = Math.max(1, duration);
        if (!clock.presented) {
            clock.presented = true;
            return true;
        }
        return false;
    }

    void tick(boolean paused) {
        if (entries.isEmpty()) {
            batchTotal = 0;
            return;
        }
        // Only the head card consumes reading time; waiting cards keep their
        // full duration until they become current.
        T head = entries.get(0);
        Clock clock = clocks.get(head);
        boolean expired = !paused && clock != null && clock.visible && ++clock.elapsed >= clock.duration;
        for (Clock c : clocks.values()) {
            c.visible = false;
        }
        if (expired) {
            entries.remove(0);
            clocks.remove(head);
            if (entries.isEmpty()) {
                batchTotal = 0;
            }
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
        boolean presented;

        Clock(boolean urgent) { this.urgent = urgent; }
    }
}
