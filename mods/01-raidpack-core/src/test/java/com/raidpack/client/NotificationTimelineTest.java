package com.raidpack.client;

/** Offline regression checks for the sequential notification queue. */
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
        require(timeline.entries().size() == 2 && timeline.entries().get(0) == first
                        && timeline.entries().get(1) == second,
                "a new arrival waits behind the showing card instead of replacing it");
        require(timeline.position() == 1 && timeline.total() == 2,
                "two queued cards report 1/2 while the first is showing");
        for (int tick = 0; tick < 79; tick++) {
            timeline.showing(first, 100);
            timeline.tick(false);
        }
        require(timeline.elapsed(first) == 99 && timeline.elapsed(second) == 0,
                "a waiting card consumes no reading time and an arrival never restarts the shown timer");
        timeline.showing(first, 100);
        timeline.tick(false);
        require(timeline.entries().size() == 1 && timeline.entries().get(0) == second
                        && timeline.elapsed(second) == 0
                        && timeline.position() == 2 && timeline.total() == 2,
                "the first card expires at 100 ticks and the waiting card becomes current at 2/2");
        for (int tick = 0; tick < 100; tick++) {
            timeline.showing(second, 100);
            timeline.tick(false);
        }
        require(timeline.entries().isEmpty(), "the waiting receipt gets its own full five seconds");

        timeline.add(first, false);
        timeline.showing(first, 240);
        timeline.tick(false);
        String warning = "warning";
        timeline.add(warning, true);
        timeline.add(second, false);
        require(timeline.entries().get(0) == first && timeline.entries().get(1) == warning
                        && timeline.entries().get(2) == second,
                "an urgent card waits behind the showing card, then goes ahead of ordinary waiting cards");
        for (int tick = 0; tick < 300; tick++) {
            timeline.showing(first, 240);
            timeline.tick(true);
        }
        require(timeline.elapsed(first) == 1 && timeline.elapsed(warning) == 0
                        && timeline.elapsed(second) == 0,
                "pause and hidden cards consume no reading time");
        timeline.tick(false);
        require(timeline.elapsed(first) == 1, "a stale visibility mark cannot advance a hidden card");
        timeline.showing(first, 240);
        timeline.tick(false);
        require(timeline.elapsed(first) == 2, "an obscured card resumes rather than resets");
        require(timeline.dismissFirst() && timeline.entries().get(0) == warning
                        && timeline.elapsed(warning) == 0,
                "dismissing the showing card (Alt skip) promotes the urgent card with a fresh clock");
        timeline.clear();
        require(timeline.entries().isEmpty() && timeline.elapsed(first) == 0, "logout clears all clocks");

        timeline.add("one", false);
        require(timeline.position() == 1 && timeline.total() == 1, "single entry batch reports 1/1");
        timeline.add("two", false);
        timeline.add("three", false);
        require(timeline.entries().get(0).equals("one") && timeline.entries().get(1).equals("two")
                        && timeline.entries().get(2).equals("three"),
                "ordinary arrivals keep arrival order");
        require(timeline.position() == 1 && timeline.total() == 3, "three-item queue begins at 1/3");
        require(timeline.dismissFirst() && timeline.position() == 2 && timeline.total() == 3,
                "dismissing advances the visible position to 2/3");
        require(timeline.dismissFirst() && timeline.position() == 3 && timeline.total() == 3,
                "dismissing again reaches 3/3");
        require(timeline.dismissFirst() && timeline.position() == 0 && timeline.total() == 0,
                "emptying the queue resets the batch counter");

        String n1 = new String("first"), n2 = new String("second"), n3 = new String("achievement");
        timeline.add(n1, false);
        timeline.add(n2, false);
        timeline.add(n3, false);
        require(timeline.showing(n1, 100), "first card triggers presentation sound on its first visible frame");
        require(!timeline.showing(n1, 100), "subsequent frames of the same card must not replay the sound");
        timeline.tick(false);
        timeline.tick(false); // hidden briefly, then shown again
        require(!timeline.showing(n1, 100), "re-appearing after hiding must not replay the sound");
        require(timeline.dismissFirst(), "skip first card");
        require(timeline.showing(n2, 100) && !timeline.showing(n2, 100),
                "second card triggers sound only once it becomes visible");
        require(timeline.dismissFirst(), "skip second card");
        require(timeline.showing(n3, 100) && !timeline.showing(n3, 100),
                "third queued card (e.g. achievement) triggers sound right when it appears on screen");
        System.out.println("Notification timeline: sequential queue, waiting cards keep full reading time, "
                + "urgent next-after-current, pause/resume, first-show sound trigger and batch counter passed; no game started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
