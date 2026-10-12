package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.AnomalyFieldSyncPacket;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Randomized anomaly population for authored anomaly zones.
 *
 * <p>A zone is a region whose type is {@code anomaly_zone_<id>} (for example
 * {@code anomaly_zone_kissel}). The spawner keeps a rolling set of small
 * anomaly fields inside the zone footprint: fields spawn at random positions
 * snapped to the ground heightmap, live for a few minutes and then migrate
 * elsewhere. This keeps the zone reading as a dense anomaly cluster without
 * hand-placing (or persisting) dozens of fields.</p>
 *
 * <p>Spawned fields exist only in memory: they are never written to the
 * region store, so they do not clutter the saved zone map. The active set is
 * mirrored to clients through {@link AnomalyFieldSyncPacket} for rendering.
 * Spawn points are rejected inside safe/extraction regions, outside the raid
 * boundary, close to players or other fields.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyZoneSpawner {
    /** Spawn logic runs this often per zone; staggered by zone id hash. */
    private static final int TICK_PERIOD = 20;
    /** Raid population top-up runs this often (lazy reseed between raids). */
    private static final int RAID_RECHECK_PERIOD = 100;
    private static final int MIN_FIELDS = 8;
    private static final int MAX_FIELDS = 22;
    /** Zone bbox area (blocks squared) consumed by one active anomaly. */
    private static final int AREA_PER_FIELD = 180;
    /** Minimal distance between a new field and existing fields of the zone. */
    private static final int MIN_SEPARATION = 7;
    /** Keeps spawned fields away from the zone edge. */
    private static final int BORDER_MARGIN = 4;
    /** Do not pop fields in near players. */
    private static final int PLAYER_CLEARANCE_SQR = 16 * 16;
    private static final int SPAWN_ATTEMPTS_PER_TICK = 24;
    private static final int MIN_LIFETIME_TICKS = 20 * 180;
    private static final int MAX_LIFETIME_TICKS = 20 * 480;
    /** Spawned field height above the ground surface, in blocks. */
    private static final int FIELD_HEIGHT = 1;

    private static final Map<String, ZoneRuntime> RUNTIMES = new HashMap<>();
    private static long spawnCounter;

    private AnomalyZoneSpawner() {
    }

    /** Resolves the zone type token {@code anomaly_zone_<id>} to its anomaly. */
    public static AnomalyType zoneAnomalyType(String regionType) {
        if (regionType == null) {
            return null;
        }
        String normalized = regionType.toLowerCase(Locale.ROOT);
        if (!normalized.startsWith("anomaly_zone_")) {
            return null;
        }
        return AnomalyType.fromId(normalized.substring("anomaly_zone_".length()));
    }

    private static final class ActiveField {
        final ZoneRegion region;
        final AnomalyType type;
        final long expireGameTime;

        ActiveField(ZoneRegion region, AnomalyType type, long expireGameTime) {
            this.region = region;
            this.type = type;
            this.expireGameTime = expireGameTime;
        }
    }

    private static final class ZoneRuntime {
        final ZoneRegion zone;
        final AnomalyType type;
        final String dimensionId;
        final List<ActiveField> fields = new ArrayList<>();
        long nextCheckGameTime = Long.MIN_VALUE;

        /** @param type fixed anomaly for anomaly zones, null for the raid boundary (random per field). */
        ZoneRuntime(ZoneRegion zone, AnomalyType type) {
            this.zone = zone;
            this.type = type;
            this.dimensionId = zone.dimensionId();
        }
    }

    /**
     * Blowout aftermath for the raid area: tears up every temporary field in
     * the raid boundary and immediately re-seeds the area with a fresh random
     * population — random spots, random anomaly types.
     */
    public static void regenerateRaid(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        ZoneRegion boundary = boundaryRegion(level, dimensionId);
        if (boundary == null) {
            return;
        }
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, null));

        boolean changed = false;
        for (ActiveField removed : runtime.fields) {
            announceGone(level, removed);
            changed = true;
        }
        runtime.fields.clear();
        runtime.nextCheckGameTime = level.getGameTime();

        List<ZoneRegion> protectedRegions = protectedRegions(level);
        int target = targetCount(boundary);
        int attempts = SPAWN_ATTEMPTS_PER_TICK * 8;
        while (runtime.fields.size() < target && attempts-- > 0) {
            ActiveField created = trySpawn(level, runtime, protectedRegions);
            if (created != null) {
                runtime.fields.add(created);
                changed = true;
                AnomalyManager.announceFieldAppearance(level,
                        new AnomalyInstance(created.region, created.type));
            }
        }
        if (changed) {
            broadcast(level.getServer());
        }
    }

    /**
     * Keeps the random raid population alive between blowouts: seeds the raid
     * boundary runtime lazily (raid start, server restart, runtime wipe) and
     * tops it up if iт ever fell below the target outside a blowout. Runs only
     * while somebody is inside the raid boundary. Returns the current raid
     * field set of the dimension, so the caller can feed it to the simulation
     * loop — spawned raid fields are not in the region store.
     */
    public static List<AnomalyInstance> ensureRaidPopulation(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        ZoneRegion boundary = boundaryRegion(level, dimensionId);
        if (boundary == null
                || !playerInsideBoundary(level, boundary, dimensionId)) {
            return raidInstances(dimensionId);
        }
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, null));
        long now = level.getGameTime();
        int target = targetCount(boundary);
        if (runtime.fields.size() < target && now >= runtime.nextCheckGameTime) {
            runtime.nextCheckGameTime = now + RAID_RECHECK_PERIOD;
            List<ZoneRegion> protectedRegions = protectedRegions(level);
            boolean changed = false;
            int attempts = SPAWN_ATTEMPTS_PER_TICK * 4;
            while (runtime.fields.size() < target && attempts-- > 0) {
                ActiveField created = trySpawn(level, runtime, protectedRegions);
                if (created != null) {
                    runtime.fields.add(created);
                    changed = true;
                    AnomalyManager.announceFieldAppearance(level,
                            new AnomalyInstance(created.region, created.type));
                }
            }
            if (changed) {
                broadcast(level.getServer());
            }
        }
        return snapshot(runtime);
    }

    /** Currently active raid-boundary fields of one dimension. */
    public static List<AnomalyInstance> raidInstances(String dimensionId) {
        List<AnomalyInstance> instances = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (entry.getKey().contains("\nraid:")
                    && entry.getValue().dimensionId.equals(dimensionId)) {
                instances.addAll(snapshot(entry.getValue()));
            }
        }
        return instances;
    }

    private static boolean playerInsideBoundary(ServerLevel level, ZoneRegion boundary,
                                                String dimensionId) {
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()
                    && boundary.containsHorizontal(dimensionId, player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes expired fields of the raid-boundary runtime (no per-tick zone
     * driver). Returns true when anything was dropped, so the caller can
     * broadcast a fresh snapshot.
     */
    public static boolean pruneExpiredRaid(ServerLevel level) {
        long now = level.getGameTime();
        boolean changed = false;
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            ZoneRuntime runtime = entry.getValue();
            if (!entry.getKey().contains("\nraid:")) {
                continue;
            }
            var iterator = runtime.fields.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().expireGameTime <= now) {
                    iterator.remove();
                    runtime.nextCheckGameTime = now;
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * Advances one zone: expires old fields, spawns replacements and returns
     * the currently active instances for the manager scan loop.
     */
    public static List<AnomalyInstance> tickZone(ServerLevel level, ZoneRegion zone, AnomalyType type) {
        String key = level.dimension().location().toString() + "\n" + zone.id();
        ZoneRuntime runtime = RUNTIMES.get(key);
        if (runtime == null || runtime.type != type) {
            runtime = new ZoneRuntime(zone, type);
            RUNTIMES.put(key, runtime);
        }
        long now = level.getGameTime();
        boolean changed = false;

        var iterator = runtime.fields.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().expireGameTime <= now) {
                iterator.remove();
                runtime.nextCheckGameTime = now;
                changed = true;
            }
        }
        if (now < runtime.nextCheckGameTime) {
            return snapshot(runtime);
        }
        runtime.nextCheckGameTime = now + TICK_PERIOD;

        int target = targetCount(zone);
        int attempts = SPAWN_ATTEMPTS_PER_TICK;
        while (runtime.fields.size() < target && attempts-- > 0) {
            ActiveField created = trySpawn(level, runtime);
            if (created != null) {
                runtime.fields.add(created);
                changed = true;
                AnomalyManager.announceFieldAppearance(level,
                        new AnomalyInstance(created.region, created.type));
            }
        }
        if (changed) {
            broadcast(level.getServer());
        }
        return snapshot(runtime);
    }

    private static List<AnomalyInstance> snapshot(ZoneRuntime runtime) {
        List<AnomalyInstance> instances = new ArrayList<>(runtime.fields.size());
        for (ActiveField field : runtime.fields) {
            instances.add(new AnomalyInstance(field.region, field.type));
        }
        return instances;
    }

    private static int targetCount(ZoneRegion zone) {
        int area = zone.sizeX() * zone.sizeZ();
        int target = area / AREA_PER_FIELD;
        return Math.max(MIN_FIELDS, Math.min(MAX_FIELDS, target));
    }

    private static ActiveField trySpawn(ServerLevel level, ZoneRuntime runtime) {
        return trySpawn(level, runtime, protectedRegions(level));
    }

    private static ActiveField trySpawn(ServerLevel level, ZoneRuntime runtime,
                                        List<ZoneRegion> protectedRegions) {
        ZoneRegion zone = runtime.zone;
        String dimensionId = runtime.dimensionId;
        int minX = zone.min().getX() + BORDER_MARGIN;
        int maxX = zone.max().getX() - BORDER_MARGIN;
        int minZ = zone.min().getZ() + BORDER_MARGIN;
        int maxZ = zone.max().getZ() - BORDER_MARGIN;
        if (maxX < minX || maxZ < minZ) {
            return null;
        }
        int spanX = maxX - minX + 1;
        int spanZ = maxZ - minZ + 1;
        ZoneRegion boundary = boundaryRegion(level, dimensionId);

        for (int attempt = 0; attempt < 4; attempt++) {
            int x = minX + level.random.nextInt(spanX);
            int z = minZ + level.random.nextInt(spanZ);
            BlockPos position = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, position)
                    || intersectsProtected(protectedRegions, dimensionId, position)
                    || (boundary != null && !boundary.containsHorizontal(dimensionId, position))
                    || tooCloseToPlayer(level, x, z)
                    || tooCloseToFields(runtime, x, z)) {
                continue;
            }
            int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            int half = 1 + level.random.nextInt(2);
            AnomalyType spawnedType = runtime.type != null
                    ? runtime.type
                    : AnomalyType.values()[level.random.nextInt(AnomalyType.values().length)];
            String id = "az_" + zone.id() + "_s" + (++spawnCounter);
            ZoneRegion field = new ZoneRegion(id, "anomaly_" + spawnedType.id(), dimensionId,
                    new BlockPos(x - half, surface, z - half),
                    new BlockPos(x + half, surface + FIELD_HEIGHT, z + half));
            // Raid-boundary fields (runtime.type == null) make up the random
            // raid layout: they persist until the next blowout tears the whole
            // set up (full rotation). Authored zone fields keep migrating.
            // The lifetime must never be added to game time for persistent
            // fields: now + Long.MAX_VALUE would overflow into the past.
            long expireGameTime = runtime.type != null
                    ? level.getGameTime()
                      + MIN_LIFETIME_TICKS
                      + level.random.nextInt(Math.max(1, MAX_LIFETIME_TICKS - MIN_LIFETIME_TICKS))
                    : Long.MAX_VALUE;
            return new ActiveField(field, spawnedType, expireGameTime);
        }
        return null;
    }

    private static List<ZoneRegion> protectedRegions(ServerLevel level) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equals("safe") || region.type().equals("extraction")) {
                result.add(region);
            }
        }
        return result;
    }

    private static ZoneRegion boundaryRegion(ServerLevel level, String dimensionId) {
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equals("raid") && region.dimensionId().equals(dimensionId)) {
                return region;
            }
        }
        return null;
    }

    private static boolean intersectsProtected(List<ZoneRegion> protectedRegions,
                                               String dimensionId, BlockPos position) {
        for (ZoneRegion region : protectedRegions) {
            if (region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tooCloseToPlayer(ServerLevel level, int x, int z) {
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(x, player.getY(), z) < PLAYER_CLEARANCE_SQR) {
                return true;
            }
        }
        return false;
    }

    /** Gap between the candidate point and an existing field footprint. */
    private static boolean tooCloseToFields(ZoneRuntime runtime, int x, int z) {
        for (ActiveField field : runtime.fields) {
            double dx = Math.max(field.region.min().getX() - x, Math.max(0, x - field.region.max().getX()));
            double dz = Math.max(field.region.min().getZ() - z, Math.max(0, z - field.region.max().getZ()));
            if (Math.sqrt(dx * dx + dz * dz) < MIN_SEPARATION) {
                return true;
            }
        }
        return false;
    }

    /** Currently active spawned fields for one dimension (commands, sync). */
    public static List<AnomalyInstance> activeInstances(String dimensionId) {
        List<AnomalyInstance> instances = new ArrayList<>();
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            if (!runtime.dimensionId.equals(dimensionId)) {
                continue;
            }
            instances.addAll(snapshot(runtime));
        }
        return instances;
    }

    /**
     * Drops runtimes whose zone regions no longer exist (deleted or renamed),
     * so their spawned fields stop ticking and leave the client snapshot.
     * The raid-boundary runtime is excluded: its zone (the raid region) is
     * never in the anomaly-zone id list. Returns true when anything was dropped.
     */
    public static boolean pruneMissing(ServerLevel level, Set<String> existingZoneIds) {
        String dimensionId = level.dimension().location().toString();
        int before = RUNTIMES.size();
        RUNTIMES.values().removeIf(runtime ->
                runtime.dimensionId.equals(dimensionId)
                        && !"raid".equals(runtime.zone.type())
                        && !existingZoneIds.contains(runtime.zone.id()));
        return RUNTIMES.size() != before;
    }

    /**
     * Blowout aftermath: tears up a share of the temporary fields of authored
     * anomaly zones and lets replacements migrate in on the next zone ticks,
     * so the Zone reads as rearranged after every emission. The raid boundary
     * layout is excluded: its full re-rotation happens in {@link #regenerateRaid}.
     */
    public static void reshuffle(ServerLevel level, double expireFraction) {
        String dimensionId = level.dimension().location().toString();
        double fraction = Math.max(0.0D, Math.min(1.0D, expireFraction));
        boolean changed = false;
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            if (!runtime.dimensionId.equals(dimensionId)
                    // The raid boundary rotation is handled exclusively by
                    // regenerateRaid: the whole layout is re-rolled there.
                    || runtime.fields.isEmpty()
                    || "raid".equals(runtime.zone.type())) {
                continue;
            }
            int kill = (int) Math.round(runtime.fields.size() * fraction);
            for (int index = 0; index < kill && !runtime.fields.isEmpty(); index++) {
                int victim = level.random.nextInt(runtime.fields.size());
                ActiveField removed = runtime.fields.remove(victim);
                if (removed != null) {
                    announceGone(level, removed);
                    changed = true;
                }
            }
            runtime.nextCheckGameTime = level.getGameTime();
        }
        if (changed) {
            broadcast(level.getServer());
        }
    }

    private static void announceGone(ServerLevel level, ActiveField removed) {
        AnomalyManager.announceFieldAppearance(level,
                new AnomalyInstance(removed.region, removed.type));
    }

    /** Point placements and temporary fields share one authoritative client snapshot. */
    private static List<AnomalyFieldSyncPacket.FieldData> fieldData(MinecraftServer server) {
        List<AnomalyFieldSyncPacket.FieldData> data = new ArrayList<>();
        for (AnomalyInstance instance : AnomalyPlacementStore.get(server.overworld()).all()) {
            ZoneRegion bounds = instance.region();
            data.add(new AnomalyFieldSyncPacket.FieldData(
                    instance.type().id(), bounds.dimensionId(),
                    bounds.min().getX(), bounds.min().getY(), bounds.min().getZ(),
                    bounds.max().getX(), bounds.max().getY(), bounds.max().getZ()));
        }
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            for (ActiveField field : runtime.fields) {
                data.add(new AnomalyFieldSyncPacket.FieldData(
                        field.type.id(), field.region.dimensionId(),
                        field.region.min().getX(), field.region.min().getY(), field.region.min().getZ(),
                        field.region.max().getX(), field.region.max().getY(), field.region.max().getZ()));
            }
        }
        return data;
    }

    /** Pushes point placements and active spawned fields to every online player. */
    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        AnomalyFieldSyncPacket packet = new AnomalyFieldSyncPacket(fieldData(server));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ModNetworking.sendToPlayer(player, packet);
        }
    }

    private static void sendTo(ServerPlayer player) {
        ModNetworking.sendToPlayer(player, new AnomalyFieldSyncPacket(fieldData(player.getServer())));
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendTo(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RUNTIMES.clear();
    }
}
