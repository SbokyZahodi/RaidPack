package com.example.examplemod.world;

import java.util.List;

/**
 * Deployment tiers shown on the PDA. The server rolls one of the tier's
 * listed destinations. Admin-only destinations can have a progression tier
 * independently of their availability in the PDA.
 */
public enum RaidTier {
    SOUTH(1, "south", List.of(RaidLocations.AGROPROM)),
    MIDDLE(2, "middle", List.of(RaidLocations.SVALKA));

    private final int number;
    private final String key;
    private final List<RaidLocations.Location> locations;

    RaidTier(int number, String key, List<RaidLocations.Location> locations) {
        this.number = number;
        this.key = key;
        this.locations = List.copyOf(locations);
    }

    /** Player-facing tier number: T1, T2, T3. */
    public int number() {
        return number;
    }

    public List<RaidLocations.Location> locations() {
        return locations;
    }

    /** Resolves the progression tier, including destinations launched by admin command. */
    public static RaidTier forLocation(String locationId) {
        if (RaidLocations.DARK_VALLEY.id().equals(locationId)) {
            return MIDDLE;
        }
        for (RaidTier tier : values()) {
            if (tier.locations.stream().anyMatch(location -> location.id().equals(locationId))) {
                return tier;
            }
        }
        return SOUTH;
    }

    public static int ratingTier(String locationId) {
        return forLocation(locationId).number();
    }

    public String nameKey() {
        return "pda.examplemod.raid.tier." + key + ".name";
    }

    public String subtitleKey() {
        return "pda.examplemod.raid.tier." + key + ".subtitle";
    }

    public String threatKey() {
        return "pda.examplemod.raid.tier." + key + ".threat";
    }

    /** Invalid or missing tier numbers never select a fallback location. */
    public static RaidTier byNumber(int number) {
        for (RaidTier tier : values()) {
            if (tier.number == number) {
                return tier;
            }
        }
        return null;
    }
}
