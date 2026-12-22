package com.raidpack.world;

import java.util.List;
import java.util.Optional;

/** Stable server-owned destinations; legacy Agroprom save identifiers remain unchanged. */
public final class RaidLocations {
    public static final String RAID_ID_KEY = "project_y_raid_id";
    public static final Location AGROPROM = new Location("agroprom", "agroprom_demo", "raid_boundary",
            List.of("raid_spawn_north", "raid_spawn_south", "raid_spawn_west", "raid_spawn_east"),
            List.of("north", "west", "northwest", "east", "northeast", "central", "south"), "");
    public static final Location SVALKA = new Location("svalka", "svalka", "svalka_boundary",
            List.of("svalka_spawn_west", "svalka_spawn_south", "svalka_spawn_north", "svalka_spawn_east"),
            List.of("north", "west", "east", "south", "northwest", "southeast"), "svalka_");
    public static final Location KISHKA = new Location("kishka", "kishka", "kishka_boundary",
            List.of("kishka_spawn_west", "kishka_spawn_south"),
            List.of("west", "south"), "kishka_");
    public static final Location CORDON = new Location("cordon", "cordon", "cordon_boundary",
            List.of("cordon_spawn_west", "cordon_spawn_east", "cordon_spawn_south"),
            List.of("north", "south"), "cordon_");
    public static final Location DARK_VALLEY = new Location("dark_valley", "dark_valley", "dark_valley_boundary",
            List.of("dark_valley_spawn_west", "dark_valley_spawn_east", "dark_valley_spawn_south"),
            List.of("north", "south"), "dark_valley_");
    public static final List<Location> ALL = List.of(AGROPROM, SVALKA, KISHKA, CORDON, DARK_VALLEY);

    private RaidLocations() { }

    /** Requests must match a known location; arbitrary client ids never select a fallback. */
    public static Optional<Location> find(String id) {
        return ALL.stream().filter(location -> location.id().equals(id)).findFirst();
    }

    /** Empty old saves and the original prototype id both retain Agroprom semantics. */
    public static Location saved(String raidType) {
        return ALL.stream().filter(location -> location.raidType().equals(raidType))
                .findFirst().orElse(AGROPROM);
    }

    public record Location(String id, String raidType, String boundaryId, List<String> entries,
                           List<String> exits, String zonePrefix) {
        public Location {
            entries = List.copyOf(entries);
            exits = List.copyOf(exits);
        }

        public String exitRegion(String direction) { return zonePrefix + "exfil_" + direction; }
        public String titleKey() { return "pda.raidpack.raid." + id + ".name"; }
        public String subtitleKey() { return "pda.raidpack.raid." + id + ".subtitle"; }
    }
}
