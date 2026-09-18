package com.example.examplemod.blowout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Standalone blowout checks. Deliberately does not start Minecraft. */
public final class BlowoutLogicTest {
    private static int checks;

    private BlowoutLogicTest() {
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        // Phase contract: stable ids, unknown input degrades to IDLE.
        check(BlowoutPhase.fromId("warning") == BlowoutPhase.WARNING, "warning id resolves");
        check(BlowoutPhase.fromId("STRIKE") == BlowoutPhase.STRIKE, "phase ids are case-insensitive");
        check(BlowoutPhase.fromId("nope") == BlowoutPhase.IDLE, "unknown phase degrades to IDLE");
        check(BlowoutPhase.fromId(null) == BlowoutPhase.IDLE, "null phase degrades to IDLE");
        check(BlowoutPhase.STRIKE.active() && !BlowoutPhase.IDLE.active(), "active flags");

        // Calm interval: inside bounds, tolerant to swapped config.
        Random random = new Random(1234L);
        for (int index = 0; index < 50; index++) {
            long calm = BlowoutBalance.rollCalmTicks(random, 1080, 1800);
            check(calm >= 1080L * 20L && calm <= 1800L * 20L, "calm interval inside bounds");
        }
        long swapped = BlowoutBalance.rollCalmTicks(random, 1800, 1080);
        check(swapped >= 1080L * 20L && swapped <= 1800L * 20L, "swapped bounds still valid");

        // Strike damage escalates: the open ground becomes unsurvivable.
        check(BlowoutBalance.strikeDamage(0L) == 4.0F, "opening strike damage");
        check(BlowoutBalance.strikeDamage(199L) == 4.0F, "early strike damage");
        check(BlowoutBalance.strikeDamage(200L) == 8.0F, "mid strike damage");
        check(BlowoutBalance.strikeDamage(499L) == 8.0F, "late-mid strike damage");
        check(BlowoutBalance.strikeDamage(500L) == 14.0F, "peak strike damage");

        // Overlay intensity stays in readable bands.
        check(BlowoutBalance.intensity(BlowoutPhase.STRIKE, 100L, 1200L) == 1.0F, "strike holds full red");
        float warnStart = BlowoutBalance.intensity(BlowoutPhase.WARNING, 1800L, 1800L);
        float warnEnd = BlowoutBalance.intensity(BlowoutPhase.WARNING, 0L, 1800L);
        check(warnStart >= 0.01F && warnStart <= 0.03F, "warning starts almost clear");
        check(warnEnd >= 0.89F && warnEnd <= 0.91F, "warning nearly reaches strike red");
        check(BlowoutBalance.intensity(BlowoutPhase.FADING, 300L, 300L) <= 0.41F, "fading releases");
        check(BlowoutBalance.intensity(BlowoutPhase.IDLE, 0L, 0L) == 0.0F, "idle is invisible");
        check(BlowoutBalance.secondsLeft(100L, 140L) == 2L, "seconds round up");

        // Shelter column: any sturdy ceiling within reach counts, trees do not.
        check(!BlowoutShelter.columnSheltered(null), "null column is open sky");
        check(!BlowoutShelter.columnSheltered(List.of()), "empty column is open sky");
        check(!BlowoutShelter.columnSheltered(List.of(false, false, false)), "air column is open sky");
        check(BlowoutShelter.columnSheltered(List.of(false, true, false)), "slab roof counts");
        check(BlowoutShelter.columnSheltered(List.of(true)), "low ceiling counts");
        List<Boolean> deepRoof = new ArrayList<>();
        for (int index = 0; index < BlowoutShelter.SCAN_HEIGHT; index++) {
            deepRoof.add(index == BlowoutShelter.SCAN_HEIGHT - 1);
        }
        check(BlowoutShelter.columnSheltered(deepRoof), "highest scanned block counts");
        List<Boolean> tooHigh = new ArrayList<>();
        for (int index = 0; index <= BlowoutShelter.SCAN_HEIGHT + 4; index++) {
            tooHigh.add(index == BlowoutShelter.SCAN_HEIGHT + 2);
        }
        check(!BlowoutShelter.columnSheltered(tooHigh), "ceiling beyond reach does not count");
        check(BlowoutShelter.coverageSheltered(5, 5), "full roof coverage counts");
        check(BlowoutShelter.coverageSheltered(3, 5), "small roof edge gap is tolerated");
        check(!BlowoutShelter.coverageSheltered(2, 5), "open majority is not shelter");
        check(!BlowoutShelter.coverageSheltered(0, 0), "empty sample set is not shelter");

        System.out.println("Blowout protocol: " + checks + " checks passed (no Minecraft started).");
    }
}
