package com.raidpack.blowout;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyPlacementStore;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyZoneSpawner;
import com.raidpack.anomalies.DynamicRaidHazards;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidModifier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Populates authored arch-anomalies and tiered hazard zones with standing
 * artefacts at the start of each raid so artefact hunting stays rewarding even
 * between blowouts.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ArchAnomalyArtefacts {
    private static final String TAG_STANDING = "projecty_standing_artefact";
    private static final String TAG_SESSION = "projecty_standing_session";
    private static final int STANDING_LIFESPAN_TICKS = 20 * 60 * 25;
    /** Horizontal distance range from an active anomaly field to its artefact. */
    private static final double FIELD_ARTEFACT_MIN_DISTANCE = 4.0D;
    private static final double FIELD_ARTEFACT_MAX_DISTANCE = 9.0D;
    private static final double SINGLE_ARTEFACT_MIN_DISTANCE = 2.5D;
    private static final double SINGLE_ARTEFACT_MAX_DISTANCE = 6.5D;
    private static final int FIELD_ARTEFACT_ATTEMPTS = 24;

    private ArchAnomalyArtefacts() {
    }

    public static void onRaidStarted(ServerLevel level, String boundaryId,
                                     boolean allowRareOnLocation, RaidModifier modifier) {
        onRaidStarted(level, boundaryId, allowRareOnLocation ? 2 : 1, modifier);
    }

    public static void onRaidStarted(ServerLevel level, String boundaryId,
                                     int locationTier, RaidModifier modifier) {
        if (level == null || boundaryId == null || boundaryId.isBlank()) {
            return;
        }
        int effectiveLocationTier = Math.max(1, locationTier);
        boolean allowRareOnLocation = effectiveLocationTier >= 2;
        Store store = Store.get(level);
        long session = store.nextSession();
        discardLoaded(level);

        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion boundary = regions.find(boundaryId).orElse(null);
        if (boundary == null) {
            return;
        }
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> protectedZones = protectedRegions(regions, dimensionId);
        Random rng = new Random(level.random.nextLong());
        boolean surge = modifier != null && modifier.boostsStandingArtefacts();

        for (ZoneRegion zone : regions.all()) {
            if (!zone.dimensionId().equals(dimensionId)
                    || !AnomalyZoneSpawner.isArchAnomalyZone(zone.type())
                    || !overlapsBoundary(zone, boundary, dimensionId)) {
                continue;
            }
            List<AnomalyType> types = AnomalyZoneSpawner.zoneAnomalyTypes(zone.type());
            if (types.isEmpty()) {
                continue;
            }
            List<String> typeIds = types.stream().map(AnomalyType::id).toList();
            int zoneTier = ArchAnomalyArtefactRules.zoneTier(zone.type(), zone.id());
            int count = ArchAnomalyArtefactRules.rollCount(rng, surge, zoneTier);
            for (int i = 0; i < count; i++) {
                String artefactId = ArchAnomalyArtefactRules.rollArtefactId(
                        rng, typeIds, allowRareOnLocation, surge, zoneTier);
                spawnInZone(level, zone, dimensionId, protectedZones, artefactId, session, rng, zoneTier);
            }
        }

        // Dynamic small anomaly clusters: a random subset harbors one thematic
        // standing artefact so fresh fields along routes reward detector checks.
        List<DynamicRaidHazards.ExposureZone> clusters = new ArrayList<>(
                AnomalyZoneSpawner.dynamicClusters(dimensionId, boundaryId));
        int clusterBudget = ArchAnomalyArtefactRules.rollDynamicClusterBudget(
                rng, clusters.size(), surge, effectiveLocationTier);
        if (clusterBudget > 0) {
            Collections.shuffle(clusters, rng);
            int spawned = 0;
            for (DynamicRaidHazards.ExposureZone cluster : clusters) {
                if (spawned >= clusterBudget) {
                    break;
                }
                if (cluster.anomalyType() == null) {
                    continue;
                }
                int clusterTier = Math.max(effectiveLocationTier, cluster.tier().requiredLevel());
                String artefactId = ArchAnomalyArtefactRules.rollDynamicClusterArtefactId(
                        rng, cluster.anomalyType().id(), allowRareOnLocation, surge, clusterTier);
                if (spawnInCluster(level, boundary, cluster, dimensionId, protectedZones,
                        artefactId, session, rng, clusterTier)) {
                    spawned++;
                }
            }
        }

        // Solitary anomalies (wandering singles + placed/authored single fields):
        // mirror T2 arch-anomaly rarity/brightness scaling on higher-tier locations.
        List<AnomalyInstance> singles = collectSingleAnomalies(level, regions, boundary, dimensionId);
        int singleBudget = ArchAnomalyArtefactRules.rollSingleAnomalyBudget(
                rng, singles.size(), surge, effectiveLocationTier);
        if (singleBudget > 0) {
            Collections.shuffle(singles, rng);
            int spawned = 0;
            for (AnomalyInstance single : singles) {
                if (spawned >= singleBudget) {
                    break;
                }
                int singleTier = Math.max(effectiveLocationTier, single.tier().requiredLevel());
                String artefactId = ArchAnomalyArtefactRules.rollSingleAnomalyArtefactId(
                        rng, single.type().id(), allowRareOnLocation, surge, singleTier);
                if (spawnNearSingle(level, boundary, single, dimensionId, protectedZones,
                        artefactId, session, rng, singleTier)) {
                    spawned++;
                }
            }
        }
    }

    public static void finish(ServerLevel level) {
        if (level == null) {
            return;
        }
        Store.get(level).nextSession();
        discardLoaded(level);
    }

    @SubscribeEvent
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ItemEntity item)
                || !event.loadedFromDisk()) {
            return;
        }
        CompoundTag data = item.getPersistentData();
        if (!data.getBoolean(TAG_STANDING)) {
            return;
        }
        long currentSession = Store.get(level).currentSession();
        if (data.getLong(TAG_SESSION) != currentSession) {
            event.setCanceled(true);
        }
    }

    private static void discardLoaded(ServerLevel level) {
        for (Entity entity : level.getEntities(EntityType.ITEM,
                candidate -> candidate.getPersistentData().getBoolean(TAG_STANDING))) {
            entity.discard();
        }
    }

    private static void spawnInZone(ServerLevel level, ZoneRegion zone, String dimensionId,
                                    List<ZoneRegion> protectedZones, String artefactId,
                                    long session, Random rng, int zoneTier) {
        ItemStack stack = stackFor(level, artefactId, zoneTier);
        if (stack.isEmpty()) {
            return;
        }
        BlockPos landing = findLanding(level, zone, dimensionId, protectedZones, rng);
        if (landing == null) {
            return;
        }
        ItemEntity artefact = new ItemEntity(level,
                landing.getX() + 0.5D, landing.getY() + 0.6D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        artefact.lifespan = STANDING_LIFESPAN_TICKS;
        artefact.getPersistentData().putBoolean(TAG_STANDING, true);
        artefact.getPersistentData().putLong(TAG_SESSION, session);
        level.addFreshEntity(artefact);
    }

    private static boolean spawnInCluster(ServerLevel level, ZoneRegion boundary,
                                          DynamicRaidHazards.ExposureZone cluster, String dimensionId,
                                          List<ZoneRegion> protectedZones, String artefactId,
                                          long session, Random rng, int effectiveTier) {
        ItemStack stack = stackFor(level, artefactId, effectiveTier);
        if (stack.isEmpty()) {
            return false;
        }
        BlockPos landing = findClusterLanding(level, boundary, cluster, dimensionId, protectedZones, rng);
        if (landing == null) {
            return false;
        }
        ItemEntity artefact = new ItemEntity(level,
                landing.getX() + 0.5D, landing.getY() + 0.6D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        artefact.lifespan = STANDING_LIFESPAN_TICKS;
        artefact.getPersistentData().putBoolean(TAG_STANDING, true);
        artefact.getPersistentData().putLong(TAG_SESSION, session);
        return level.addFreshEntity(artefact);
    }

    private static List<AnomalyInstance> collectSingleAnomalies(ServerLevel level, ZoneRegionStore regions,
                                                                ZoneRegion boundary, String dimensionId) {
        List<AnomalyInstance> singles = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AnomalyInstance wandering : AnomalyZoneSpawner.wanderingRaidInstances(dimensionId, boundary.id())) {
            if (seen.add(wandering.region().id())) {
                singles.add(wandering);
            }
        }
        for (AnomalyInstance placed : AnomalyPlacementStore.get(level).inDimension(dimensionId)) {
            if (overlapsBoundary(placed.region(), boundary, dimensionId) && seen.add(placed.region().id())) {
                singles.add(placed);
            }
        }
        for (ZoneRegion zone : regions.all()) {
            if (!zone.dimensionId().equals(dimensionId)
                    || !overlapsBoundary(zone, boundary, dimensionId)
                    || !AnomalyZoneSpawner.zoneAnomalyTypes(zone.type()).isEmpty()) {
                continue;
            }
            AnomalyType singleType = AnomalyType.resolve(zone.type(), zone.id());
            if (singleType != null && seen.add(zone.id())) {
                singles.add(new AnomalyInstance(zone, singleType));
            }
        }
        return singles;
    }

    private static boolean spawnNearSingle(ServerLevel level, ZoneRegion boundary,
                                           AnomalyInstance single, String dimensionId,
                                           List<ZoneRegion> protectedZones, String artefactId,
                                           long session, Random rng, int effectiveTier) {
        ItemStack stack = stackFor(level, artefactId, effectiveTier);
        if (stack.isEmpty()) {
            return false;
        }
        BlockPos landing = findNearSingleLanding(level, boundary, single, dimensionId, protectedZones, rng);
        if (landing == null) {
            return false;
        }
        ItemEntity artefact = new ItemEntity(level,
                landing.getX() + 0.5D, landing.getY() + 0.6D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        artefact.lifespan = STANDING_LIFESPAN_TICKS;
        artefact.getPersistentData().putBoolean(TAG_STANDING, true);
        artefact.getPersistentData().putLong(TAG_SESSION, session);
        return level.addFreshEntity(artefact);
    }

    private static BlockPos findNearSingleLanding(ServerLevel level, ZoneRegion boundary,
                                                  AnomalyInstance single, String dimensionId,
                                                  List<ZoneRegion> protectedZones, Random rng) {
        for (int attempt = 0; attempt < FIELD_ARTEFACT_ATTEMPTS; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double dist = SINGLE_ARTEFACT_MIN_DISTANCE
                    + rng.nextDouble() * (SINGLE_ARTEFACT_MAX_DISTANCE - SINGLE_ARTEFACT_MIN_DISTANCE);
            int x = (int) Math.round(single.center().x + Math.cos(angle) * dist);
            int z = (int) Math.round(single.center().z + Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(x, boundary.min().getY(), z);
            if (!boundary.containsHorizontal(dimensionId, probe)
                    || isProtected(protectedZones, dimensionId, probe)) {
                continue;
            }
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static BlockPos findClusterLanding(ServerLevel level, ZoneRegion boundary,
                                               DynamicRaidHazards.ExposureZone cluster,
                                               String dimensionId, List<ZoneRegion> protectedZones,
                                               Random rng) {
        double maxDist = Math.max(2.0D, cluster.radius() - 2.0D);
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double dist = Math.sqrt(rng.nextDouble()) * maxDist;
            int x = cluster.centerX() + (int) Math.round(Math.cos(angle) * dist);
            int z = cluster.centerZ() + (int) Math.round(Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(x, boundary.min().getY(), z);
            if (!boundary.containsHorizontal(dimensionId, probe)
                    || isProtected(protectedZones, dimensionId, probe)) {
                continue;
            }
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static BlockPos findLanding(ServerLevel level, ZoneRegion zone, String dimensionId,
                                        List<ZoneRegion> protectedZones, Random rng) {
        BlockPos nearField = findNearFieldLanding(level, zone, dimensionId, protectedZones, rng);
        if (nearField != null) {
            return nearField;
        }
        int minX = zone.min().getX() + 2;
        int maxX = Math.max(minX, zone.max().getX() - 2);
        int minZ = zone.min().getZ() + 2;
        int maxZ = Math.max(minZ, zone.max().getZ() - 2);
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = minX + rng.nextInt(maxX - minX + 1);
            int z = minZ + rng.nextInt(maxZ - minZ + 1);
            BlockPos probe = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, probe)
                    || isProtected(protectedZones, dimensionId, probe)) {
                continue;
            }
            // Prepare the target chunk synchronously at raid deploy so standing artefacts
            // reliably exist inside distant arch-anomalies on arrival.
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!zone.containsHazard(dimensionId, pos)
                    || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    /**
     * Places the artefact beside one of the zone's currently active anomaly
     * fields so it can be found while exploring the fields instead of getting
     * lost in an empty corner of the whole zone footprint.
     */
    private static BlockPos findNearFieldLanding(ServerLevel level, ZoneRegion zone, String dimensionId,
                                                List<ZoneRegion> protectedZones, Random rng) {
        List<AnomalyInstance> fields = AnomalyZoneSpawner.zoneInstances(dimensionId, zone.id());
        if (fields.isEmpty()) {
            return null;
        }
        for (int attempt = 0; attempt < FIELD_ARTEFACT_ATTEMPTS; attempt++) {
            AnomalyInstance field = fields.get(rng.nextInt(fields.size()));
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double distance = FIELD_ARTEFACT_MIN_DISTANCE
                    + rng.nextDouble() * (FIELD_ARTEFACT_MAX_DISTANCE - FIELD_ARTEFACT_MIN_DISTANCE);
            int x = (int) Math.round(field.center().x + Math.cos(angle) * distance);
            int z = (int) Math.round(field.center().z + Math.sin(angle) * distance);
            BlockPos probe = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, probe)
                    || isProtected(protectedZones, dimensionId, probe)) {
                continue;
            }
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!zone.containsHazard(dimensionId, pos)
                    || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static boolean overlapsBoundary(ZoneRegion zone, ZoneRegion boundary, String dimensionId) {
        BlockPos center = new BlockPos(
                (zone.min().getX() + zone.max().getX()) / 2,
                zone.min().getY(),
                (zone.min().getZ() + zone.max().getZ()) / 2);
        if (boundary.containsHorizontal(dimensionId, center)) {
            return true;
        }
        return zone.min().getX() <= boundary.max().getX() && zone.max().getX() >= boundary.min().getX()
                && zone.min().getZ() <= boundary.max().getZ() && zone.max().getZ() >= boundary.min().getZ();
    }

    private static List<ZoneRegion> protectedRegions(ZoneRegionStore regions, String dimensionId) {
        List<ZoneRegion> protectedZones = new ArrayList<>();
        for (ZoneRegion region : regions.all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            if (region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction")) {
                protectedZones.add(region);
            }
        }
        return protectedZones;
    }

    private static boolean isProtected(List<ZoneRegion> protectedZones, String dimensionId, BlockPos pos) {
        for (ZoneRegion region : protectedZones) {
            if (region.containsHorizontal(dimensionId, pos)) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack stackFor(ServerLevel level, String artefactId) {
        return stackFor(level, artefactId, 1);
    }

    private static ItemStack stackFor(ServerLevel level, String artefactId, int zoneTier) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (entry.definition().id().equals(artefactId)) {
                ItemStack first = ArtefactItem.createFind(entry.item().get(), level.random);
                if (zoneTier >= 2 && ArtefactItem.brightness(first) == 0) {
                    ItemStack reroll = ArtefactItem.createFind(entry.item().get(), level.random);
                    if (ArtefactItem.brightness(reroll) > ArtefactItem.brightness(first)) {
                        return reroll;
                    }
                }
                return first;
            }
        }
        return ItemStack.EMPTY;
    }

    private static final class Store extends SavedData {
        private static final String NAME = "project_y_standing_artefacts";
        private long session;

        static Store get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage()
                    .computeIfAbsent(Store::load, Store::new, NAME);
        }

        static Store load(CompoundTag tag) {
            Store store = new Store();
            store.session = tag.getLong("session");
            return store;
        }

        long currentSession() {
            return session;
        }

        long nextSession() {
            session++;
            setDirty();
            return session;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLong("session", session);
            return tag;
        }
    }
}
