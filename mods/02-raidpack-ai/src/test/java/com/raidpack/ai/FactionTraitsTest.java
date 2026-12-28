package com.raidpack.ai;

import com.raidpack.simulation.api.Faction;

/**
 * Offline checks for the differences that make the infected a distinct enemy:
 * bad aim, slow legs, short perception and no cover or looting instincts.
 */
public final class FactionTraitsTest {
    private static int checks;

    public static void main(String[] args) {
        check(FactionTraits.shambles(Faction.ZOMBIFIED), "infected use the shambling stance");
        check(!FactionTraits.shambles(Faction.MERCENARY)
                        && !FactionTraits.shambles(Faction.STALKER)
                        && !FactionTraits.shambles(Faction.BANDIT)
                        && !FactionTraits.shambles(Faction.MILITARY),
                "other factions keep the normal gait");

        check(Math.abs(FactionTraits.aimDeviationDegrees(Faction.ZOMBIFIED, 0.9)
                        - 0.9 * FactionTraits.ZOMBIFIED_AIM_MULTIPLIER) < 1.0e-9,
                "infected aim error is multiplied by the faction penalty");
        check(FactionTraits.aimDeviationDegrees(Faction.MERCENARY, 0.9) == 0.9,
                "mercenaries keep their rank accuracy");
        check(FactionTraits.aimDeviationDegrees(Faction.ZOMBIFIED, 0.9) > 4,
                "an experienced infected misses by several degrees");

        check(FactionTraits.movementSpeedMultiplier(Faction.ZOMBIFIED) < 0.6,
                "infected movement is visibly slower");
        check(FactionTraits.movementSpeedMultiplier(Faction.MERCENARY) == 1.0,
                "mercenaries move at normal speed");
        check(Math.abs(FactionTraits.walkingPace(Faction.ZOMBIFIED, 0.8) - 0.44) < 1.0e-9,
                "the scheduled walking pace is reduced too");
        check(FactionTraits.damageMultiplier(Faction.ZOMBIFIED) < 1,
                "infected fire is weaker in virtual fights too");
        check(FactionTraits.damageMultiplier(Faction.MERCENARY) == 1,
                "mercenaries deal their full rank damage");

        check(FactionTraits.followRange(Faction.ZOMBIFIED, 48) == FactionTraits.ZOMBIFIED_FOLLOW_RANGE,
                "infected perception is clamped to the short range");
        check(FactionTraits.followRange(Faction.ZOMBIFIED, 16) == 16,
                "the clamp never increases an already short range");
        check(FactionTraits.followRange(Faction.MERCENARY, 48) == 48,
                "mercenaries keep their full perception");

        check(FactionTraits.threatScanInterval(Faction.ZOMBIFIED)
                        == FactionTraits.ZOMBIFIED_SCAN_INTERVAL,
                "infected scan for threats rarely");
        check(FactionTraits.threatScanInterval(Faction.MERCENARY) == 4,
                "mercenaries scan as often as the other crews");

        check(!FactionTraits.hearsDistantNoise(Faction.ZOMBIFIED),
                "infected ignore distant gunfire");
        check(FactionTraits.hearsCloseNoise(Faction.ZOMBIFIED, 12 * 12, 1.0),
                "infected react to close gunfire and buddy deaths in the same room");
        check(!FactionTraits.hearsCloseNoise(Faction.ZOMBIFIED, 30 * 30, 1.0),
                "infected ignore noise beyond close room hearing radius");
        check(!FactionTraits.hearsCloseNoise(Faction.ZOMBIFIED, 5 * 5, 10.0),
                "infected ignore noise on another bunker floor");
        check(FactionTraits.hearsDistantNoise(Faction.MERCENARY)
                        && FactionTraits.hearsDistantNoise(Faction.STALKER),
                "other factions still react to noise");
        check(!FactionTraits.takesCover(Faction.ZOMBIFIED),
                "infected do not use cover");
        check(FactionTraits.takesCover(Faction.MERCENARY), "mercenaries use cover");
        check(!FactionTraits.scavenges(Faction.ZOMBIFIED),
                "infected never loot bodies");
        check(FactionTraits.scavenges(Faction.MERCENARY), "mercenaries loot bodies");

        for (Faction faction : Faction.values()) {
            double speed = FactionTraits.movementSpeedMultiplier(faction);
            double range = FactionTraits.followRange(faction, 48);
            check(speed > 0 && speed <= 1, "movement multiplier stays usable: " + faction);
            check(range > 0 && range <= 48, "perception range stays usable: " + faction);
            check(FactionTraits.threatScanInterval(faction) > 0, "scan interval is positive: " + faction);
        }

        System.out.println("Faction traits: " + checks + " checks passed (no Minecraft started).");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
