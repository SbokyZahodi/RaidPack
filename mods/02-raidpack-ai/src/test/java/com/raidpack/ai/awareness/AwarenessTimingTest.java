package com.raidpack.ai.awareness;

/**
 * Standalone checks for awareness timing and hop geometry. No Minecraft.
 */
public final class AwarenessTimingTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        ThreatSelectionRulesTest.main(args);
        SquadAlertRulesTest.main(args);
        ThreatMemoryTest.main(args);
        check(AwarenessTiming.movementDelayTicks(8, false, 0) == 0, "point-blank shot moves immediately");
        check(AwarenessTiming.movementDelayTicks(8, false, 3) <= 4, "point-blank jitter stays under a quarter-second");
        check(AwarenessTiming.movementDelayTicks(30, false, 0) >= 4, "mid-range shot still waits a beat");
        check(AwarenessTiming.movementDelayTicks(90, false, 0)
                > AwarenessTiming.movementDelayTicks(20, false, 0), "far shots wait longer than close ones");
        check(AwarenessTiming.movementDelayTicks(40, true, 7)
                <= AwarenessTiming.movementDelayTicks(40, false, 7), "squadmates move sooner than strangers");
        check(AwarenessTiming.movementDelayTicks(0, false, 0) == 0, "zero distance is a valid close shot");

        boolean rejected = false;
        try {
            AwarenessTiming.movementDelayTicks(Double.NaN, false, 0);
        } catch (IllegalArgumentException error) {
            rejected = true;
        }
        check(rejected, "non-finite distance is rejected");

        check(AwarenessTiming.flinchTicks(8) == 12, "close flinch lasts twelve ticks");
        check(AwarenessTiming.flinchTicks(24) == 8, "near-miss flinch is shorter");
        check(AwarenessTiming.flinchTicks(80) == 0, "distant gunfire does not crawl");
        check(AwarenessTiming.shouldCrawl(16), "crawl at the crawl range");
        check(!AwarenessTiming.shouldCrawl(16.01), "no crawl past the crawl range");

        double[] hop = AwarenessTiming.hop(0, 0, 10, 0, 8, 4);
        check(Math.abs(hop[0] - 8) < 1e-9, "forward hop is capped at maxHop");
        check(Math.abs(hop[1] - 4) < 1e-9, "sidestep is perpendicular to the approach");
        double[] shortHop = AwarenessTiming.hop(0, 0, 3, 0, 8, 0);
        check(Math.abs(shortHop[0] - 3) < 1e-9 && Math.abs(shortHop[1]) < 1e-9, "short hops do not overshoot");
        double[] stay = AwarenessTiming.hop(0, 0, 0.2, 0, 8, 4);
        check(stay[0] == 0 && stay[1] == 0, "already-there hops stay put");

        double[] first = AwarenessTiming.searchHop(10, 20, 0, 6);
        double[] second = AwarenessTiming.searchHop(10, 20, 1, 6);
        check(Math.abs(Math.hypot(first[0] - 10, first[1] - 20) - 6) < 1e-9, "search hop sits on the search radius");
        check(Math.hypot(first[0] - second[0], first[1] - second[1]) > 4, "successive search hops are distinct");
        double[] wrapped = AwarenessTiming.searchHop(10, 20, 3, 6);
        check(Math.abs(wrapped[0] - first[0]) < 1e-9 && Math.abs(wrapped[1] - first[1]) < 1e-9,
                "search hops wrap every three steps");

        check(AwarenessTiming.INVESTIGATE_TICKS > 200, "investigation outlasts the old ten-second give-up");
        check(AwarenessTiming.investigationTicks(160) > AwarenessTiming.investigationTicks(24),
                "distant gunfire leaves enough time to approach and search");
        check(AwarenessTiming.IMPACT_RADIUS < 96 && AwarenessTiming.IMPACT_RADIUS > 8,
                "impact radius is local, not a second gunshot");

        double[] personalA = AwarenessTiming.personalTarget(100, 200, 17L, AwarenessTiming.PERSONAL_SPREAD);
        double[] personalB = AwarenessTiming.personalTarget(100, 200, 197L, AwarenessTiming.PERSONAL_SPREAD);
        double[] personalARepeat = AwarenessTiming.personalTarget(100, 200, 17L, AwarenessTiming.PERSONAL_SPREAD);
        check(personalA[0] == personalARepeat[0] && personalA[1] == personalARepeat[1],
                "personal spread target is deterministic per NPC (no 1-second random ping-pong)");
        double distA = Math.hypot(personalA[0] - 100, personalA[1] - 200);
        check(distA > 1.0 && distA <= AwarenessTiming.PERSONAL_SPREAD + 1e-6,
                "personal spread stays near the noise within arrival radius");
        check(Math.hypot(personalA[0] - personalB[0], personalA[1] - personalB[1]) > 2.0,
                "distinct squadmates spread out instead of colliding on one exact coordinate");

        check(!AwarenessTiming.shouldAbandonInvestigation(40, 1),
                "healthy investigation does not give up early");
        check(AwarenessTiming.shouldAbandonInvestigation(20, AwarenessTiming.INVESTIGATION_MAX_FAILURES),
                "repeatedly blocked paths abandon unreachable investigations promptly");
        check(AwarenessTiming.shouldAbandonInvestigation(AwarenessTiming.INVESTIGATION_STALL_TICKS, 0),
                "sustained lack of closing progress abandons stuck boundary investigations");

        System.out.println("Awareness timing: " + checks + " checks passed (no Minecraft started).");
    }
}
