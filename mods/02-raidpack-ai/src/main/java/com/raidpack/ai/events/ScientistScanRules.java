package com.raidpack.ai.events;

import com.raidpack.content.ArtefactCatalog;

import java.util.List;
import java.util.Locale;

/** Pure-Java rules for the Scientist Arch-Anomaly Scan event, testable without Minecraft. */
public final class ScientistScanRules {
    /** Independent per-minute chance after the initial grace window (5% / min). */
    public static final int SPAWN_CHANCE_BPS = 500;
    /** Total duration of active scanning inside the target arch-anomaly (12 seconds). */
    public static final int SCAN_TICKS_TOTAL = 240;
    /** Repair materials required for branch 2 (broken equipment). */
    public static final int REQUIRED_COPPER_WIRE = 2;
    public static final int REQUIRED_SCREWDRIVERS = 1;
    /** Chance (percent) to receive a Radar detector instead of an Otklik ("Пискля") in branch 2. */
    public static final int RADAR_CHANCE_PERCENT = 25;
    /** Wounded colleague health fraction in branch 3. */
    public static final float WOUNDED_HEALTH_FRACTION = 0.30F;
    /** Initial encounter lifetime and extension once accepted. */
    public static final long INITIAL_LIFETIME_TICKS = 15 * RaidEventRules.MINUTE;
    public static final long ACCEPTED_EXTENSION_TICKS = 12 * RaidEventRules.MINUTE;
    /** Search area radius around the abandoned scanner in branch 1. */
    public static final int LOST_SCANNER_SEARCH_RADIUS = 20;

    public static final List<String> LEADER_NAMES = List.of(
            "Ст. н. с. Ковалёв",
            "Доцент Морозов",
            "Ст. н. с. Соколов",
            "К. ф.-м. н. Громов",
            "Доцент Белов"
    );

    public enum Branch {
        LOST_SCANNER("lost"),
        BROKEN_EQUIPMENT("repair"),
        FIELD_SCAN("scan");

        private final String token;

        Branch(String token) {
            this.token = token;
        }

        public String token() {
            return token;
        }
    }

    private ScientistScanRules() {}

    public static Branch rollBranch(int roll0to2) {
        if (roll0to2 < 0 || roll0to2 > 2) {
            throw new IllegalArgumentException("Branch roll out of range: " + roll0to2);
        }
        return Branch.values()[roll0to2];
    }

    public static Branch parseBranch(String input) {
        if (input == null || input.isBlank()) return null;
        return switch (input.trim().toLowerCase(Locale.ROOT)) {
            case "1", "lost", "scanner", "abandoned" -> Branch.LOST_SCANNER;
            case "2", "repair", "broken", "parts" -> Branch.BROKEN_EQUIPMENT;
            case "3", "scan", "field", "wounded" -> Branch.FIELD_SCAN;
            default -> null;
        };
    }

    /** High brightness reward for branch 3: grade 3 (75%) or grade 4 (25%). */
    public static int rollHighBrightness(int roll0to99) {
        if (roll0to99 < 0 || roll0to99 >= 100) {
            throw new IllegalArgumentException("Roll out of range: " + roll0to99);
        }
        return roll0to99 < 75 ? 3 : 4;
    }

    /** Branch 2 detector roll: Radar with smaller chance (25%), Otklik otherwise (75%). */
    public static boolean rollDetectorIsRadar(int roll0to99) {
        if (roll0to99 < 0 || roll0to99 >= 100) {
            throw new IllegalArgumentException("Roll out of range: " + roll0to99);
        }
        return roll0to99 < RADAR_CHANCE_PERCENT;
    }

    /** Progress percentage 0..100 from accumulated scanning ticks inside the arch-anomaly. */
    public static int scanPercent(int accumulatedTicks) {
        if (accumulatedTicks <= 0) return 0;
        if (accumulatedTicks >= SCAN_TICKS_TOTAL) return 100;
        return Math.min(99, accumulatedTicks * 100 / SCAN_TICKS_TOTAL);
    }

    /** Eligible tier 1-2 artefacts (excluding epics, which remain exclusive to blowouts/unstable cases). */
    public static List<ArtefactCatalog.Entry> tierOneTwoArtefactPool() {
        return ArtefactCatalog.lootEntries().stream()
                .filter(entry -> entry.profile().tier() == 1 || entry.profile().tier() == 2)
                .filter(entry -> entry.tier() != ArtefactCatalog.Tier.EPIC)
                .toList();
    }

    /** Picks a tier 1-2 artefact weighted across rarity buckets (40% common, 35% uncommon, 25% rare). */
    public static ArtefactCatalog.Entry pickRewardArtefact(int rarityRoll0to99, int itemIndexSeed) {
        if (rarityRoll0to99 < 0 || rarityRoll0to99 >= 100) {
            throw new IllegalArgumentException("Rarity roll out of range: " + rarityRoll0to99);
        }
        ArtefactCatalog.Tier preferred = rarityRoll0to99 < 40
                ? ArtefactCatalog.Tier.COMMON
                : rarityRoll0to99 < 75 ? ArtefactCatalog.Tier.UNCOMMON : ArtefactCatalog.Tier.RARE;
        List<ArtefactCatalog.Entry> all = tierOneTwoArtefactPool();
        List<ArtefactCatalog.Entry> bucket = all.stream()
                .filter(entry -> entry.tier() == preferred)
                .toList();
        List<ArtefactCatalog.Entry> source = bucket.isEmpty() ? all : bucket;
        if (source.isEmpty()) {
            throw new IllegalStateException("No eligible tier 1-2 artefacts");
        }
        int idx = Math.floorMod(itemIndexSeed, source.size());
        return source.get(idx);
    }
}
