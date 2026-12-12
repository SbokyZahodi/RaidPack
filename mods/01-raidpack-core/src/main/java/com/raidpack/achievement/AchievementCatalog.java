package com.raidpack.achievement;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Authoritative catalog of the 21 character achievements.
 *
 * <p>Every id maps 1:1 to a duotone outline icon under
 * {@code textures/gui/pda/achievements/<id>.png} and localization keys
 * {@code achievement.raidpack.<id>.title} / {@code .desc}.</p>
 */
public final class AchievementCatalog {
    public enum Category {
        SURVIVAL("survival", "achievement.raidpack.category.survival"),
        EVENTS("events", "achievement.raidpack.category.events"),
        GEAR("gear", "achievement.raidpack.category.gear"),
        CONTRACTS("contracts", "achievement.raidpack.category.contracts");

        private final String id;
        private final String titleKey;

        Category(String id, String titleKey) {
            this.id = id;
            this.titleKey = titleKey;
        }

        public String id() { return id; }
        public String titleKey() { return titleKey; }
    }

    public record Definition(String id, Category category, int[] thresholds, boolean trackStreak) {
        public Definition(String id, Category category, int... thresholds) {
            this(id, category, thresholds, false);
        }

        public Definition {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Blank achievement id");
            if (category == null) throw new IllegalArgumentException("Missing category for " + id);
            if (thresholds == null || thresholds.length == 0) {
                throw new IllegalArgumentException("Missing thresholds for " + id);
            }
            int prev = 0;
            int[] copy = new int[thresholds.length];
            for (int i = 0; i < thresholds.length; i++) {
                if (thresholds[i] <= prev) {
                    throw new IllegalArgumentException("Non-increasing thresholds for " + id);
                }
                copy[i] = thresholds[i];
                prev = thresholds[i];
            }
            thresholds = copy;
        }

        public String titleKey() { return "achievement.raidpack." + id + ".title"; }
        public String descriptionKey() { return "achievement.raidpack." + id + ".desc"; }
        public int maxTier() { return thresholds.length; }
        public boolean tiered() { return thresholds.length > 1; }
        public boolean showsProgressBar() { return thresholds.length > 1 || thresholds[0] > 1; }
        public int maxTarget() { return thresholds[thresholds.length - 1]; }

        public int thresholdForTier(int tier) {
            if (tier <= 0) return thresholds[0];
            return thresholds[Math.min(tier, thresholds.length) - 1];
        }

        public int nextTarget(int currentTier) {
            int index = Math.max(0, Math.min(currentTier, thresholds.length - 1));
            return thresholds[index];
        }

        public int tierForProgress(int progress) {
            int tier = 0;
            for (int threshold : thresholds) {
                if (progress >= threshold) tier++;
                else break;
            }
            return tier;
        }
    }

    public static final String FIRST_EXTRACTION = "first_extraction";
    public static final String LUCKY_STREAK = "lucky_streak";
    public static final String BLOWOUT_SURVIVOR = "blowout_survivor";
    public static final String WONT_DIE_HERE = "wont_die_here";
    public static final String ON_A_PRAYER = "on_a_prayer";

    public static final String RETIRED_COLONEL = "retired_colonel";
    public static final String IS_THAT_FOR_ME = "is_that_for_me";
    public static final String MATTER_GENERATOR = "matter_generator";
    public static final String BITES_HARD = "bites_hard";
    public static final String LAST_RECORD = "last_record";
    public static final String CHANCE_ENCOUNTER = "chance_encounter";

    public static final String MY_EYES = "my_eyes";
    public static final String LEGENDARY_FIND = "legendary_find";
    public static final String FULL_LOADOUT = "full_loadout";
    public static final String BLUE_TAPE = "blue_tape";

    public static final String CLEAN_WORK = "clean_work";
    public static final String BY_A_TIP = "by_a_tip";
    public static final String BIG_SCORE = "big_score";
    public static final String MONEY_BAG = "money_bag";
    public static final String MERCENARY = "mercenary";
    public static final String ZONE_VETERAN = "zone_veteran";

    public static final long BIG_SCORE_THRESHOLD = 250_000L;
    public static final int MONEY_BAG_THRESHOLD = 1_000_000;
    public static final float CRITICAL_HEALTH_FRACTION = 0.25F;
    public static final int ACTIVE_INFECTION_THRESHOLD = 200;

    private static final List<Definition> ALL = List.of(
            // 1. Выживание и рейды (5)
            new Definition(FIRST_EXTRACTION, Category.SURVIVAL, 1),
            new Definition(LUCKY_STREAK, Category.SURVIVAL, new int[]{5}, true),
            new Definition(BLOWOUT_SURVIVOR, Category.SURVIVAL, 1),
            new Definition(WONT_DIE_HERE, Category.SURVIVAL, 10, 35, 100),
            new Definition(ON_A_PRAYER, Category.SURVIVAL, 1),
            // 2. События и угрозы Зоны (6)
            new Definition(RETIRED_COLONEL, Category.EVENTS, 1),
            new Definition(IS_THAT_FOR_ME, Category.EVENTS, 1),
            new Definition(MATTER_GENERATOR, Category.EVENTS, 1),
            new Definition(BITES_HARD, Category.EVENTS, 1),
            new Definition(LAST_RECORD, Category.EVENTS, 1),
            new Definition(CHANCE_ENCOUNTER, Category.EVENTS, 1),
            // 3. Артефакты и снаряжение (4)
            new Definition(MY_EYES, Category.GEAR, 1),
            new Definition(LEGENDARY_FIND, Category.GEAR, 1),
            new Definition(FULL_LOADOUT, Category.GEAR, 1),
            new Definition(BLUE_TAPE, Category.GEAR, 1),
            // 4. Контракты, добыча и ранг (6)
            new Definition(CLEAN_WORK, Category.CONTRACTS, 1),
            new Definition(BY_A_TIP, Category.CONTRACTS, 1),
            new Definition(BIG_SCORE, Category.CONTRACTS, 1),
            new Definition(MONEY_BAG, Category.CONTRACTS, MONEY_BAG_THRESHOLD),
            new Definition(MERCENARY, Category.CONTRACTS, 10, 35, 75),
            new Definition(ZONE_VETERAN, Category.CONTRACTS, 1)
    );

    private static final Map<String, Definition> BY_ID;

    static {
        Map<String, Definition> map = new LinkedHashMap<>();
        for (Definition def : ALL) {
            if (map.put(def.id(), def) != null) {
                throw new IllegalStateException("Duplicate achievement id: " + def.id());
            }
        }
        BY_ID = Map.copyOf(map);
    }

    private AchievementCatalog() {}

    public static List<Definition> all() { return ALL; }

    public static Definition find(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static String romanTier(int tier) {
        return switch (tier) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> "";
        };
    }
}
