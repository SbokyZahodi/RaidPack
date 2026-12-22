package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.pda.RatingProgression.Rank;
import java.util.List;

/**
 * Rank budgets of the rare encounters. The missing stalkers are a seasoned
 * squad; the opposing patrol follows the raid
 * location's level, so the first location does not field veteran soldiers
 * against an early-raid player. Drop and rift guards use the same location
 * tiers.
 */
public final class RaidEventBalance {
    private RaidEventBalance() {}

    /** Leader and member ranks of the missing stalker squad. */
    public static Squad missingStalkers() {
        return new Squad(SquadRank.VETERAN, SquadRank.SKILLED);
    }

    /** Leader and member ranks of the opposing patrol. */
    public static Squad assistEnemies(int locationLevel) {
        return locationLevel >= 2
                ? new Squad(SquadRank.VETERAN, SquadRank.SKILLED)
                : new Squad(SquadRank.SKILLED, SquadRank.NOVICE);
    }

    /** Number of military squads guarding the drop: two squads at every location tier. */
    public static int airdropSquads(int locationLevel) {
        return 2;
    }

    /** Leader and member ranks of one drop squad: all experienced on level one, veteran-led on level two. */
    public static Squad airdropGuards(int locationLevel) {
        return locationLevel >= 2
                ? new Squad(SquadRank.VETERAN, SquadRank.SKILLED)
                : new Squad(SquadRank.SKILLED, SquadRank.SKILLED);
    }

    /** Weapon and armor offered by the drop: experienced gear on level one, veteran gear on level two. */
    public static Rank airdropGearRank(int locationLevel) {
        return locationLevel >= 2 ? Rank.VETERAN : Rank.EXPERIENCED;
    }

    /**
     * Chance that the drop also carries a weapon: 35% on level one, 60% on
     * level two. Gear is no longer guaranteed; the stronger second-location
     * guard detail pays a richer crate.
     */
    public static double airdropWeaponChance(int locationLevel) {
        return locationLevel >= 2 ? 0.60 : 0.35;
    }

    /**
     * Chance that the drop also carries a suit of armor: 30% on level one,
     * 50% on level two. Armor stays rarer than a weapon at every location.
     */
    public static double airdropArmorChance(int locationLevel) {
        return locationLevel >= 2 ? 0.50 : 0.30;
    }

    /** Mutant ids for one rift stabilization wave (four mutants per wave). */
    public static List<String> riftWaveMutants(int locationLevel, int waveIndex) {
        if (locationLevel >= 2) {
            return waveIndex == 0
                    ? List.of("pseudodog", "pseudodog", "boar", "boar")
                    : List.of("snork", "snork", "pseudodog", "krovosos");
        }
        return waveIndex == 0
                ? List.of("dog", "dog", "dog", "dog")
                : List.of("pseudodog", "pseudodog", "pseudodog", "boar");
    }

    /** Artefact rarity tier for missing-stalker bodies on the given location level. */
    public static ArtefactCatalog.Tier assistanceArtefactTier(int locationLevel, int roll) {
        if (roll < 0 || roll >= 100) throw new IllegalArgumentException("Roll outside range: " + roll);
        if (locationLevel >= 2) {
            return roll < 35 ? ArtefactCatalog.Tier.COMMON
                    : roll < 75 ? ArtefactCatalog.Tier.UNCOMMON
                    : roll < 95 ? ArtefactCatalog.Tier.RARE : ArtefactCatalog.Tier.EPIC;
        }
        return roll < 65 ? ArtefactCatalog.Tier.COMMON
                : roll < 90 ? ArtefactCatalog.Tier.UNCOMMON
                : roll < 99 ? ArtefactCatalog.Tier.RARE : ArtefactCatalog.Tier.EPIC;
    }

    /** The rift installation is held by a five-mercenary squad at every location. */
    public static int riftGuards() {
        return 5;
    }

    /** Every rift guard has the same rank: experienced on level one, veterans on level two. */
    public static SquadRank riftGuardRank(int locationLevel) {
        return locationLevel >= 2 ? SquadRank.VETERAN : SquadRank.SKILLED;
    }

    /** One squad's leader and rank-and-file member ranks. */
    public record Squad(SquadRank leader, SquadRank member) {}
}
