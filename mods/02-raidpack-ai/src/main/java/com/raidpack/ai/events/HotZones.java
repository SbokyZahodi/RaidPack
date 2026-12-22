package com.raidpack.ai.events;

import com.raidpack.pda.QuestLocation;
import com.raidpack.simulation.api.Faction;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** Authored posts and existing raid crates on the rebuilt Svalka sites. */
final class HotZones {
    static final int MIN_GUARDS = 8;
    static final int MAX_GUARDS = 10;
    static final String STASH_BONUS = "project_y_hot_zone";
    private static final List<Faction> FACTIONS = List.of(Faction.MILITARY, Faction.MERCENARY, Faction.BANDIT);

    /** {@code title} holds the i18n key (g4.hotzone.*); resolve with Component.translatable at use site. */
    record Site(String title, BlockPos center, int radius, BlockPos stash, List<BlockPos> posts) {}

    /** Which map marker the active hot zone should currently display. */
    enum MarkerMode { PERIMETER, STASH, NONE }

    /**
     * Pure state transitions for a hot zone's garrison and internal stash:
     * perimeter stays visible until every guard falls; reading the last guard's
     * PDA reveals the stash marker inside the sector; looting or losing the
     * stash clears it permanently.
     */
    static final class Progress {
        private boolean cleared;
        private boolean stashRevealed;
        private boolean stashFound;

        boolean cleared() { return cleared; }
        boolean stashRevealed() { return stashRevealed; }
        boolean stashFound() { return stashFound; }

        MarkerMode marker() {
            if (!cleared) return MarkerMode.PERIMETER;
            return stashRevealed && !stashFound ? MarkerMode.STASH : MarkerMode.NONE;
        }

        /** Marks all guards eliminated; returns true only on the first transition. */
        boolean markCleared() {
            if (cleared) return false;
            cleared = true;
            return true;
        }

        /**
         * Reveals the internal stash after reading the hot-zone PDA.
         * Returns true only when this call newly switches the stash into the revealed state.
         */
        boolean revealStash() {
            if (stashFound || stashRevealed) return false;
            stashRevealed = true;
            return true;
        }

        /** Marks the stash opened/destroyed; returns true only on the first transition. */
        boolean markStashFound() {
            if (stashFound) return false;
            stashFound = true;
            return true;
        }
    }

    private static final List<Site> SVALKA = List.of(
            new Site("g4.hotzone.depot", new BlockPos(-4243, 73, 2233), 64, new BlockPos(-4247, 73, 2207),
                    posts(73,
                            -4298, 2223, -4290, 2223, -4278, 2223, -4266, 2223,
                            -4286, 2253, -4278, 2253, -4270, 2253, -4262, 2253, -4254, 2253, -4246, 2253,
                            -4258, 2207, -4246, 2207, -4234, 2207,
                            -4222, 2230, -4214, 2230, -4206, 2230, -4198, 2230,
                            -4222, 2246, -4214, 2246, -4206, 2246, -4198, 2246)),
            new Site("g4.hotzone.north_station", new BlockPos(-4038, 73, 1997), 48, new BlockPos(-4034, 75, 1987),
                    posts(73,
                            -4065, 1975, -4057, 1975, -4049, 1975, -4041, 1975, -4033, 1975,
                            -4069, 1987, -4061, 1987, -4053, 1987, -4045, 1987, -4037, 1987,
                            -4069, 1999, -4061, 1999, -4053, 1999, -4045, 1999, -4037, 1999,
                            -4049, 2007, -4041, 2007, -4013, 2007, -4005, 2007, -4001, 2007,
                            -4053, 2019, -4045, 2019, -4017, 2019)),
            new Site("g4.hotzone.south_depot", new BlockPos(-3882, 73, 2510), 48, new BlockPos(-3880, 73, 2492),
                    posts(73,
                            -3913, 2492, -3905, 2492, -3897, 2492, -3889, 2492,
                            -3913, 2504, -3905, 2504, -3897, 2504, -3889, 2504,
                            -3913, 2516, -3905, 2516, -3897, 2516, -3889, 2516,
                            -3882, 2526, -3874, 2526, -3866, 2526, -3858, 2526, -3850, 2526, -3842, 2526,
                            -3890, 2538, -3882, 2538, -3866, 2538, -3850, 2538)),
            new Site("g4.hotzone.workshop", new BlockPos(-3842, 74, 2640), 36, new BlockPos(-3840, 74, 2635),
                    posts(74,
                            -3862, 2623, -3854, 2623, -3846, 2623, -3838, 2623, -3830, 2623, -3822, 2623,
                            -3862, 2635, -3854, 2635, -3846, 2635, -3838, 2635, -3830, 2635, -3822, 2635,
                            -3862, 2647, -3854, 2647, -3846, 2647, -3838, 2647, -3830, 2647, -3822, 2647,
                            -3858, 2659, -3850, 2659, -3842, 2659, -3834, 2659)));

    private HotZones() {}

    static List<Site> sites(QuestLocation location) {
        return location == QuestLocation.SVALKA ? SVALKA : List.of();
    }

    static Faction faction(IntUnaryOperator nextInt) {
        return FACTIONS.get(nextInt.applyAsInt(FACTIONS.size()));
    }

    static int guards(IntUnaryOperator nextInt) {
        return MIN_GUARDS + nextInt.applyAsInt(MAX_GUARDS - MIN_GUARDS + 1);
    }

    private static List<BlockPos> posts(int y, int... coordinates) {
        List<BlockPos> posts = new ArrayList<>();
        for (int i = 0; i < coordinates.length; i += 2) {
            posts.add(new BlockPos(coordinates[i], y, coordinates[i + 1]));
        }
        return List.copyOf(posts);
    }
}
