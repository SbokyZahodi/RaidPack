package com.raidpack.ai.events;

import com.raidpack.content.ArtefactCatalog;

import java.util.HashSet;
import java.util.Set;

/** Standalone checks for Scientist Arch-Anomaly Scan rules. No Minecraft runtime required. */
public final class ScientistScanRulesTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // Channel & schedule independence
        check(RaidEventRules.Kind.SCIENTISTS.channel == RaidEventRules.Channel.SCIENTISTS,
                "scientists uses its own independent channel");
        int sciHits = 0;
        for (int i = 0; i < 10_000; i++) {
            if (RaidEventRules.roll(RaidEventRules.Channel.SCIENTISTS, i).isPresent()) sciHits++;
        }
        check(sciHits == ScientistScanRules.SPAWN_CHANCE_BPS,
                "scientist channel rolls at 5% per eligible minute");
        check(RaidEventRules.roll(RaidEventRules.Channel.SCIENTISTS, ScientistScanRules.SPAWN_CHANCE_BPS - 1)
                        .orElseThrow() == RaidEventRules.Kind.SCIENTISTS
                && RaidEventRules.roll(RaidEventRules.Channel.SCIENTISTS, ScientistScanRules.SPAWN_CHANCE_BPS).isEmpty(),
                "scientist chance boundary");

        var schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.SCIENTISTS, 100, () -> 0);
        long graceEnd = 100 + RaidEventRules.GRACE;
        check(schedule.check(graceEnd - 1, 0, false, () -> 0).isEmpty(),
                "no scientist spawn during grace window");
        check(schedule.check(graceEnd, 0, true, () -> 0).isEmpty(),
                "blowout blocks scientist event");
        check(schedule.check(graceEnd + RaidEventRules.MINUTE, 0, false, () -> 0)
                        .orElseThrow() == RaidEventRules.Kind.SCIENTISTS,
                "eligible minute rolls scientist event");
        schedule.spawned();
        check(schedule.check(graceEnd + 20 * RaidEventRules.MINUTE, 0, false, () -> 0).isEmpty(),
                "spawned scientist event consumes the raid's single slot");
        schedule.completed(graceEnd + 20 * RaidEventRules.MINUTE, () -> 0);
        check(schedule.used(), "completed scientist event does not respawn in same raid");

        // Branches & parsing
        check(ScientistScanRules.rollBranch(0) == ScientistScanRules.Branch.LOST_SCANNER
                && ScientistScanRules.rollBranch(1) == ScientistScanRules.Branch.BROKEN_EQUIPMENT
                && ScientistScanRules.rollBranch(2) == ScientistScanRules.Branch.FIELD_SCAN,
                "three distinct branches are rolled");
        check(ScientistScanRules.parseBranch("1") == ScientistScanRules.Branch.LOST_SCANNER
                && ScientistScanRules.parseBranch("lost") == ScientistScanRules.Branch.LOST_SCANNER
                && ScientistScanRules.parseBranch("2") == ScientistScanRules.Branch.BROKEN_EQUIPMENT
                && ScientistScanRules.parseBranch("repair") == ScientistScanRules.Branch.BROKEN_EQUIPMENT
                && ScientistScanRules.parseBranch("3") == ScientistScanRules.Branch.FIELD_SCAN
                && ScientistScanRules.parseBranch("scan") == ScientistScanRules.Branch.FIELD_SCAN
                && ScientistScanRules.parseBranch("unknown") == null,
                "branch CLI tokens parse cleanly");

        // Branch 2: repair requirements and Otklik/Radar weighting (Radar is rarer)
        check(ScientistScanRules.REQUIRED_COPPER_WIRE == 2 && ScientistScanRules.REQUIRED_SCREWDRIVERS == 1,
                "repair branch needs 2 copper wire coils and 1 precision screwdriver set");
        int radarCount = 0;
        for (int r = 0; r < 100; r++) {
            if (ScientistScanRules.rollDetectorIsRadar(r)) radarCount++;
        }
        check(radarCount == ScientistScanRules.RADAR_CHANCE_PERCENT && radarCount > 0 && radarCount < 50,
                "radar drops with a smaller chance than otklik");

        // Branch 3: scan progress curve
        check(ScientistScanRules.scanPercent(0) == 0, "scan starts at 0%");
        check(ScientistScanRules.scanPercent(ScientistScanRules.SCAN_TICKS_TOTAL / 2) == 50,
                "half duration reads 50%");
        check(ScientistScanRules.scanPercent(ScientistScanRules.SCAN_TICKS_TOTAL - 1) == 99,
                "scan does not prematurely reach 100%");
        check(ScientistScanRules.scanPercent(ScientistScanRules.SCAN_TICKS_TOTAL) == 100,
                "full duration reaches 100%");

        // Branch 3: high brightness (3 or 4) and tier 1-2 artefact pool
        int bright3 = 0, bright4 = 0;
        for (int r = 0; r < 100; r++) {
            int b = ScientistScanRules.rollHighBrightness(r);
            check(b == 3 || b == 4, "branch 3 always rolls high brightness (3 or 4)");
            if (b == 3) bright3++; else bright4++;
        }
        check(bright3 == 75 && bright4 == 25, "high brightness splits 75/25 between grade 3 and grade 4");

        var pool = ScientistScanRules.tierOneTwoArtefactPool();
        check(!pool.isEmpty(), "tier 1-2 artefact pool is populated");
        Set<Integer> tiersSeen = new HashSet<>();
        for (ArtefactCatalog.Entry entry : pool) {
            int tier = entry.profile().tier();
            check(tier == 1 || tier == 2, "pool only includes tier 1 and tier 2 artefacts: " + entry.id());
            check(entry.tier() != ArtefactCatalog.Tier.EPIC, "epics stay excluded from tier 1-2 pool");
            check(ArtefactCatalog.availableAsLoot(entry.id()), "retired ornaments stay excluded");
            tiersSeen.add(tier);
        }
        check(tiersSeen.equals(Set.of(1, 2)), "both tier 1 and tier 2 artefacts are present in the pool");

        for (int r = 0; r < 100; r++) {
            var picked = ScientistScanRules.pickRewardArtefact(r, r * 7 + 3);
            check(picked.profile().tier() == 1 || picked.profile().tier() == 2,
                    "picked reward artefact stays in tier 1-2");
        }

        System.out.println("Scientist scan rules: " + checks + " checks passed (no game started).");
    }
}
