package com.example.examplemod.client;

/** Offline regression checks for simultaneous, paused and interrupted HUD lifetimes. */
public final class NotificationTimelineTest {
    public static void main(String[] args) {
        var timeline = new NotificationTimeline<String>();
        String first = new String("short card"), second = new String("short card");
        timeline.add(first, false);
        for (int tick = 0; tick < 20; tick++) {
            timeline.showing(first, 100);
            timeline.tick(false);
        }
        timeline.add(second, false);
        require(timeline.entries().size() == 2 && timeline.entries().get(0) == second,
                "a new identical receipt appears immediately without replacing its predecessor");
        for (int tick = 0; tick < 79; tick++) {
            timeline.showing(first, 100);
            timeline.showing(second, 100);
            timeline.tick(false);
        }
        require(timeline.elapsed(first) == 99 && timeline.elapsed(second) == 79,
                "visible cards advance independently; an arrival never restarts the old timer");
        timeline.showing(first, 100);
        timeline.showing(second, 100);
        timeline.tick(false);
        require(timeline.entries().size() == 1 && timeline.entries().get(0) == second,
                "a short card expires at 100 ticks including the fade, never after tick 100");
        for (int tick = 0; tick < 20; tick++) {
            timeline.showing(second, 100);
            timeline.tick(false);
        }
        require(timeline.entries().isEmpty(), "the newer receipt gets its own full five seconds");

        timeline.add(first, false);
        timeline.showing(first, 240);
        timeline.tick(false);
        String warning = "warning";
        timeline.add(warning, true);
        timeline.add(second, false);
        require(timeline.entries().get(0) == warning && timeline.entries().get(1) == second,
                "urgent warnings retain precedence while ordinary arrivals remain visible");
        for (int tick = 0; tick < 300; tick++) {
            timeline.showing(warning, 240);
            timeline.showing(second, 100);
            timeline.tick(true);
        }
        require(timeline.elapsed(first) == 1 && timeline.elapsed(warning) == 0,
                "pause and hidden cards consume no reading time");
        timeline.tick(false);
        require(timeline.elapsed(second) == 0, "a stale visibility mark cannot advance a hidden card");
        timeline.showing(first, 240);
        timeline.tick(false);
        require(timeline.elapsed(first) == 2, "an obscured card resumes rather than resets");
        timeline.clear();
        require(timeline.entries().isEmpty() && timeline.elapsed(first) == 0, "logout clears all clocks");

        timeline.add("one", false);
        require(timeline.position() == 1 && timeline.total() == 1, "single entry batch reports 1/1");
        timeline.add("two", false);
        timeline.add("three", false);
        require(timeline.position() == 1 && timeline.total() == 3, "three-item queue begins at 1/3");
        require(timeline.dismissFirst() && timeline.position() == 2 && timeline.total() == 3,
                "dismissing advances the visible position to 2/3");
        require(timeline.dismissFirst() && timeline.position() == 3 && timeline.total() == 3,
                "dismissing again reaches 3/3");
        require(timeline.dismissFirst() && timeline.position() == 0 && timeline.total() == 0,
                "emptying the queue resets the batch counter");
        System.out.println("Notification timeline: concurrent receipts, exact five-second expiry, priority, hidden/pause and resume passed; no game started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
