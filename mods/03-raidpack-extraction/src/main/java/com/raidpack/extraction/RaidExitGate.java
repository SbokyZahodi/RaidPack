package com.raidpack.extraction;

import com.raidpack.world.RaidTier;

/**
 * Exit availability policy for a raid location. Tier 2 destinations keep their
 * extraction points dormant until at least two raid assignments are completed.
 */
public final class RaidExitGate {
    public static final int TIER_TWO_REQUIRED_ASSIGNMENTS = 2;

    private RaidExitGate() { }

    /** True when extraction points at this location depend on completed raid assignments. */
    public static boolean requiresAssignments(String locationId) {
        return RaidTier.ratingTier(locationId) >= 2;
    }

    /**
     * Whether active exits may be shown for the raid. Disabled task systems
     * must not leave the player without a way out of the location.
     */
    public static boolean isOpen(String locationId, int completedAssignments, boolean tasksDisabled) {
        if (tasksDisabled || !requiresAssignments(locationId)) {
            return true;
        }
        return completedAssignments >= TIER_TWO_REQUIRED_ASSIGNMENTS;
    }
}
