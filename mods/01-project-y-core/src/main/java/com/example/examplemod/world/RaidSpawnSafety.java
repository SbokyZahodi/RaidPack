package com.example.examplemod.world;

import com.example.examplemod.region.ZoneAnnotationStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/** Shared exclusion for population and quest squads, including the deployment fade. */
public final class RaidSpawnSafety {
    public static final String ENTRY_POINT_ID = "raid_spawn_north";
    /**
     * Candidate deploy entries. Each raid picks one randomly among the points
     * that exist on the map; the others may be placed later in Zone Studio.
     */
    public static final List<String> ENTRY_POINT_IDS = RaidLocations.AGROPROM.entries();
    public static final double RADIUS = 64;

    private RaidSpawnSafety() {}

    public static boolean near(double x, double z, double originX, double originZ) {
        return Math.hypot(x - originX, z - originZ) < RADIUS;
    }

    public static boolean protectedEntry(ServerLevel level, BlockPos pos) {
        String dimensionId = level.dimension().location().toString();
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);
        for (String id : RaidLocations.ALL.stream().flatMap(location -> location.entries().stream()).toList()) {
            boolean nearPoint = annotations.findPoint(id)
                    .filter(point -> point.dimensionId().equals(dimensionId))
                    .map(point -> near(pos.getX() + .5, pos.getZ() + .5,
                            point.position().getX() + .5, point.position().getZ() + .5))
                    .orElse(false);
            if (nearPoint) return true;
        }
        return false;
    }

    public static boolean protectedSpawn(ServerLevel level, BlockPos pos) {
        if (protectedEntry(level, pos)) return true;
        return level.players().stream().anyMatch(player -> near(pos.getX() + .5, pos.getZ() + .5,
                player.getX(), player.getZ()));
    }
}
