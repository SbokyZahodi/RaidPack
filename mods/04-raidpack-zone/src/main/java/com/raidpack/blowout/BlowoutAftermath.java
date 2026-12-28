package com.raidpack.blowout;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyPlacementStore;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyZoneSpawner;
import com.raidpack.anomalies.RaidAnomalyLayoutStore;
import com.raidpack.anomalies.DynamicRaidHazards;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidTier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * What the Zone looks like after the strike: anomaly fields migrate and the
 * fertile window opens. Each field rolls once at 10% right away, then every
 * 2 minutes rolls again with a linearly decaying chance (2.5% -&gt; 0) until
 * the 10-minute window closes. At most {@code artefactMaxPerBlowout}
 * server-wide, so artefacts stay rare.
 *
 * <p>When a blowout finishes while every player is sheltered at the base,
 * distant raid chunks are unloaded and dynamic anomaly populations are empty.
 * Instead of wasting the starter roll around the base, the aftermath stays
 * pending for that blowout cycle and populates the chosen raid location across
 * its full footprint when the player deploys into a raid (synchronously loading
 * only the target chunks of winning rolls). Re-entering raids cannot re-trigger
 * the same cycle, and sitting out multiple blowouts still yields at most one
 * cycle.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BlowoutAftermath {
    /** Share of temporary anomaly fields torn up by one blowout. */
    private static final double RESHUFFLE_FRACTION = 0.5D;
    /** Minimum horizontal spacing between artefacts surfaced in one pass. */
    private static final double MIN_ARTEFACT_SPACING_SQR = 6.0D * 6.0D;

    /** Persistent tag marking our surfaced artefact entities. */
    static final String TAG_ARTEFACT = "projecty_artefact";
    /** Persistent born game-time of a surfaced artefact entity. */
    static final String TAG_BORN = "projecty_artefact_born";
    /** Persistent blowout cycle id so stale artefacts in unloaded chunks despawn on load. */
    static final String TAG_CYCLE = "projecty_artefact_cycle";
    private static final String KEY_RAID_ACTIVE = "project_y_raid_active";

    /** Fields that already surfaced this cycle (in-memory, cleared per blowout). */
    private static final Set<String> CLAIMED_FIELDS = new HashSet<>();
    /** Count of artefacts surfaced per authored anomaly zone this cycle. */
    private static final Map<String, Integer> ZONE_CLAIMS = new HashMap<>();

    private BlowoutAftermath() {
    }

    public static void onStrikeEnd(ServerLevel overworld) {
        RaidAnomalyLayoutStore.get(overworld).invalidateAll();
        AnomalyZoneSpawner.reshuffle(overworld, RESHUFFLE_FRACTION);
        AnomalyZoneSpawner.regenerateRaid(overworld);
        for (ZoneRegion active : activeRaidBoundaries(overworld)) {
            com.raidpack.anomalies.roaming.RoamingAnomalySpawner.regenerateRaid(overworld, active.id());
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        clearRuntimeState();
        data.beginFertile(now, (long) Config.blowoutFertileSec * 20L);

        List<ZoneRegion> activeBoundaries = activeRaidBoundaries(overworld);
        if (!activeBoundaries.isEmpty()) {
            data.consumeRaidAftermath();
            populateBoundaries(overworld, data, activeBoundaries, true);
            return;
        }
        // Standard world with raid boundaries: everyone is at the base (or offline),
        // so keep the blowout aftermath pending until the next raid deploy.
        if (hasAnyRaidBoundary(overworld)) {
            return;
        }
        // Fallback for sandbox/custom worlds without raid boundaries.
        data.consumeRaidAftermath();
        initialRollLoaded(overworld, data);
    }

    /**
     * Applies a pending post-blowout artefact roll across the deployed raid
     * location if a fresh blowout finished while the player was at the base.
     */
    public static void onRaidStarted(ServerLevel overworld, String boundaryId) {
        if (overworld == null || boundaryId == null || boundaryId.isBlank()
                || !overworld.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        if (data.phase() != BlowoutPhase.IDLE && data.phase() != BlowoutPhase.FADING) {
            return;
        }
        long now = overworld.getGameTime();
        long lifetimeTicks = (long) Config.artefactLifetimeSec * 20L;
        if (!ArtefactDropTable.canTriggerPendingRaidAftermath(
                data.isRaidAftermathPending(), now, data.lastStrikeEndGameTime(), lifetimeTicks)) {
            return;
        }
        ZoneRegion boundary = ZoneRegionStore.get(overworld).find(boundaryId).orElse(null);
        if (boundary == null) {
            return;
        }
        data.consumeRaidAftermath();
        data.refreshFertileWindow(now, (long) Config.blowoutFertileSec * 20L);
        clearRuntimeState();
        populateBoundaries(overworld, data, List.of(boundary), true);
    }

    /** Decaying retick: fields that stayed empty roll again with less chance. */
    static void retick(ServerLevel overworld, BlowoutSavedData data) {
        if (data.isRaidAftermathPending()) {
            return;
        }
        long now = overworld.getGameTime();
        long total = (long) Config.blowoutFertileSec * 20L;
        long remaining = Math.max(0L, data.fertileUntilGameTime() - now);
        if (remaining <= 0L) {
            return;
        }
        List<ZoneRegion> activeBoundaries = activeRaidBoundaries(overworld);
        if (!activeBoundaries.isEmpty()) {
            populateBoundaries(overworld, data, activeBoundaries, false);
            return;
        }
        if (hasAnyRaidBoundary(overworld)) {
            return;
        }
        retickLoaded(overworld, data, remaining, total);
    }

    @SubscribeEvent
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(Level.OVERWORLD)
                || !(event.getEntity() instanceof ItemEntity item)
                || !event.loadedFromDisk()) {
            return;
        }
        CompoundTag tag = item.getPersistentData();
        if (!tag.getBoolean(TAG_ARTEFACT)) {
            return;
        }
        BlowoutSavedData data = BlowoutSavedData.get(level);
        if (tag.contains(TAG_CYCLE) && tag.getLong(TAG_CYCLE) != data.blowoutCycle()) {
            event.setCanceled(true);
            return;
        }
        long born = tag.getLong(TAG_BORN);
        long lifetimeTicks = (long) Config.artefactLifetimeSec * 20L;
        if (born > 0L && ArtefactDropTable.isExpired(level.getGameTime(), born, lifetimeTicks)) {
            event.setCanceled(true);
        }
    }

    private sealed interface RollCandidate permits ZoneCandidate, FieldCandidate, RandomBoundaryCandidate {
    }

    private record ZoneCandidate(ZoneRegion boundary, ZoneRegion zone, AnomalyType type,
                                 String zoneKey, int zoneCap, int tier)
            implements RollCandidate {
    }

    private record FieldCandidate(AnomalyInstance instance, String fieldKey, int tier)
            implements RollCandidate {
    }

    private record RandomBoundaryCandidate(ZoneRegion boundary, AnomalyType type, int tier)
            implements RollCandidate {
    }

    private static void populateBoundaries(ServerLevel overworld, BlowoutSavedData data,
                                           List<ZoneRegion> boundaries, boolean isInitial) {
        long now = overworld.getGameTime();
        long totalFertile = (long) Config.blowoutFertileSec * 20L;
        long remainingFertile = Math.max(0L, data.fertileUntilGameTime() - now);
        if (!isInitial && remainingFertile <= 0L) {
            return;
        }
        Random rng = new Random(overworld.random.nextLong());
        String dimensionId = overworld.dimension().location().toString();
        ZoneRegionStore regions = ZoneRegionStore.get(overworld);
        List<ZoneRegion> protectedZones = protectedRegions(regions, dimensionId);

        List<RollCandidate> candidates = collectBoundaryCandidates(
                overworld, regions, boundaries, dimensionId, rng);
        if (candidates.isEmpty()) {
            return;
        }
        Collections.shuffle(candidates, rng);

        List<BlockPos> spawnedPositions = new ArrayList<>();
        boolean createdAnyRaidField = false;
        double initialChance = Config.artefactInitialChance;
        double retickBaseChance = Config.artefactRetickBaseChance;

        for (RollCandidate candidate : candidates) {
            if (ArtefactDropTable.capReached(data.artefactsSpawned(), Config.artefactMaxPerBlowout)) {
                break;
            }
            if (candidate instanceof ZoneCandidate zc) {
                if (ZONE_CLAIMS.getOrDefault(zc.zoneKey(), 0) >= zc.zoneCap()) {
                    continue;
                }
            } else if (candidate instanceof FieldCandidate fc) {
                if (CLAIMED_FIELDS.contains(fc.fieldKey())) {
                    continue;
                }
            }

            boolean rolled = isInitial
                    ? ArtefactDropTable.rollInitial(rng, initialChance)
                    : ArtefactDropTable.rollRetick(rng, remainingFertile, totalFertile, retickBaseChance);
            if (!rolled) {
                continue;
            }

            if (candidate instanceof ZoneCandidate zc) {
                BlockPos landing = findLandingInZone(
                        overworld, zc.boundary(), zc.zone(), dimensionId, protectedZones, spawnedPositions, rng);
                if (landing != null && spawnArtefactAt(overworld, data, landing, zc.type().id(), zc.tier(), rng)) {
                    ZONE_CLAIMS.merge(zc.zoneKey(), 1, Integer::sum);
                    spawnedPositions.add(landing);
                    data.recordArtefact();
                }
            } else if (candidate instanceof FieldCandidate fc) {
                BlockPos landing = findLandingInField(
                        overworld, fc.instance(), dimensionId, protectedZones, spawnedPositions, rng);
                if (landing != null && spawnArtefactAt(overworld, data, landing, fc.instance().type().id(), fc.tier(), rng)) {
                    CLAIMED_FIELDS.add(fc.fieldKey());
                    spawnedPositions.add(landing);
                    data.recordArtefact();
                }
            } else if (candidate instanceof RandomBoundaryCandidate rbc) {
                AnomalyInstance field = AnomalyZoneSpawner.spawnBlowoutField(
                        overworld, rbc.boundary(), protectedZones, rbc.type(), rng);
                if (field != null) {
                    createdAnyRaidField = true;
                    BlockPos landing = new BlockPos(
                            (int) Math.floor(field.center().x),
                            field.region().min().getY(),
                            (int) Math.floor(field.center().z));
                    if (spawnArtefactAt(overworld, data, landing, field.type().id(), rbc.tier(), rng)) {
                        CLAIMED_FIELDS.add(fieldKey(field));
                        spawnedPositions.add(landing);
                        data.recordArtefact();
                    }
                }
            }
        }
        if (createdAnyRaidField) {
            AnomalyZoneSpawner.broadcast(overworld.getServer());
        }
    }

    private static List<RollCandidate> collectBoundaryCandidates(ServerLevel overworld,
                                                                 ZoneRegionStore regions,
                                                                 List<ZoneRegion> boundaries,
                                                                 String dimensionId,
                                                                 Random rng) {
        List<RollCandidate> candidates = new ArrayList<>();
        Set<String> seenZones = new HashSet<>();
        Set<String> seenFields = new HashSet<>();
        List<AnomalyInstance> placedAll = AnomalyPlacementStore.get(overworld).inDimension(dimensionId);
        List<AnomalyInstance> raidFieldsAll = AnomalyZoneSpawner.wanderingRaidInstances(dimensionId);
        AnomalyType[] allTypes = AnomalyType.values();

        for (ZoneRegion boundary : boundaries) {
            int boundaryCount = 0;
            int locationTier = locationTierForBoundary(boundary.id());

            for (ZoneRegion zone : regions.all()) {
                if (!zone.dimensionId().equals(dimensionId)
                        || !overlapsBoundary(zone, boundary, dimensionId)) {
                    continue;
                }
                List<AnomalyType> zoneTypes = AnomalyZoneSpawner.zoneAnomalyTypes(zone.type());
                if (!zoneTypes.isEmpty()) {
                    String zKey = dimensionId + "\n" + zone.id();
                    if (!seenZones.add(zKey)) {
                        continue;
                    }
                    int budget = Math.max(1, AnomalyZoneSpawner.totalTargetCount(zone));
                    int zoneCap = ArtefactDropTable.zoneArtefactCap(
                            AnomalyZoneSpawner.isArchAnomalyZone(zone.type()));
                    int zoneTier = Math.max(locationTier,
                            ArchAnomalyArtefactRules.zoneTier(zone.type(), zone.id()));
                    for (int i = 0; i < budget; i++) {
                        candidates.add(new ZoneCandidate(
                                boundary, zone, zoneTypes.get(i % zoneTypes.size()), zKey, zoneCap, zoneTier));
                        boundaryCount++;
                    }
                    continue;
                }
                AnomalyType singleType = AnomalyType.resolve(zone.type(), zone.id());
                if (singleType != null && seenFields.add(zone.id())) {
                    AnomalyInstance instance = new AnomalyInstance(zone, singleType);
                    int fieldTier = Math.max(locationTier,
                            ArchAnomalyArtefactRules.zoneTier(zone.type(), zone.id()));
                    candidates.add(new FieldCandidate(instance, fieldKey(instance), fieldTier));
                    boundaryCount++;
                }
            }

            for (AnomalyInstance placed : placedAll) {
                if (!overlapsBoundary(placed.region(), boundary, dimensionId)) {
                    continue;
                }
                if (seenFields.add(placed.region().id())) {
                    int fieldTier = Math.max(locationTier, placed.tier().requiredLevel());
                    candidates.add(new FieldCandidate(placed, fieldKey(placed), fieldTier));
                    boundaryCount++;
                }
            }

            for (DynamicRaidHazards.ExposureZone cluster : AnomalyZoneSpawner.dynamicClusters(dimensionId, boundary.id())) {
                if (cluster.anomalyType() == null) {
                    continue;
                }
                String cKey = dimensionId + "\n" + cluster.id();
                if (!seenZones.add(cKey)) {
                    continue;
                }
                ZoneRegion clusterRegion = cluster.toPolygonRegion();
                int clusterTier = Math.max(locationTier, cluster.tier().requiredLevel());
                // Each dynamic cluster gets 3 roll slots but caps at 1 blowout artefact
                // so fresh post-blowout finds spread across clusters without crowding one spot.
                for (int i = 0; i < 3; i++) {
                    candidates.add(new ZoneCandidate(
                            boundary, clusterRegion, cluster.anomalyType(), cKey, 1, clusterTier));
                    boundaryCount++;
                }
            }

            int existingRaidFields = 0;
            for (AnomalyInstance raidField : raidFieldsAll) {
                if (!overlapsBoundary(raidField.region(), boundary, dimensionId)) {
                    continue;
                }
                if (seenFields.add(raidField.region().id())) {
                    int fieldTier = Math.max(locationTier, raidField.tier().requiredLevel());
                    candidates.add(new FieldCandidate(raidField, fieldKey(raidField), fieldTier));
                    existingRaidFields++;
                    boundaryCount++;
                }
            }

            int baseRandom = Math.max(0, AnomalyZoneSpawner.targetCount(boundary) - existingRaidFields);
            int extraRandom = ArtefactDropTable.extraRandomPoolCandidates(
                    boundaryCount + baseRandom, ArtefactDropTable.MIN_LOCATION_ROLL_POOL);
            int randomSlots = baseRandom + extraRandom;
            for (int i = 0; i < randomSlots; i++) {
                AnomalyType type = allTypes[rng.nextInt(allTypes.length)];
                candidates.add(new RandomBoundaryCandidate(boundary, type, locationTier));
            }
        }
        return candidates;
    }

    /**
     * Raid locations currently occupied by players: active raids first, then
     * free-roam players standing outside safe zones inside a raid boundary.
     */
    private static List<ZoneRegion> activeRaidBoundaries(ServerLevel overworld) {
        String dimensionId = overworld.dimension().location().toString();
        ZoneRegionStore regions = ZoneRegionStore.get(overworld);
        List<ZoneRegion> safeZones = safeRegions(regions, dimensionId);
        Map<String, ZoneRegion> active = new LinkedHashMap<>();

        for (ServerPlayer player : overworld.players()) {
            if (player.isSpectator()) {
                continue;
            }
            CompoundTag pdata = player.getPersistentData();
            if (pdata.getBoolean(KEY_RAID_ACTIVE)) {
                RaidLocations.Location loc = RaidLocations.saved(
                        pdata.getString(RaidLocations.RAID_ID_KEY));
                ZoneRegion boundary = regions.find(loc.boundaryId()).orElse(null);
                if (boundary != null && boundary.dimensionId().equals(dimensionId)) {
                    active.putIfAbsent(boundary.id(), boundary);
                }
                continue;
            }
            if (isInsideAny(safeZones, dimensionId, player.blockPosition())) {
                continue;
            }
            for (ZoneRegion region : regions.all()) {
                if (region.type().equals("raid")
                        && region.dimensionId().equals(dimensionId)
                        && region.containsHorizontal(dimensionId, player.blockPosition())) {
                    active.putIfAbsent(region.id(), region);
                    break;
                }
            }
        }
        return new ArrayList<>(active.values());
    }

    private static boolean hasAnyRaidBoundary(ServerLevel overworld) {
        String dimensionId = overworld.dimension().location().toString();
        for (ZoneRegion region : ZoneRegionStore.get(overworld).all()) {
            if (region.type().equals("raid") && region.dimensionId().equals(dimensionId)) {
                return true;
            }
        }
        return false;
    }

    // -- fallback for worlds without raid boundaries --------------------------

    private static void initialRollLoaded(ServerLevel overworld, BlowoutSavedData data) {
        Random rng = new Random(overworld.random.nextLong());
        List<AnomalyInstance> fields = shuffledFields(overworld, rng);
        double chance = Config.artefactInitialChance;
        for (AnomalyInstance instance : fields) {
            if (ArtefactDropTable.capReached(data.artefactsSpawned(), Config.artefactMaxPerBlowout)) {
                break;
            }
            String key = fieldKey(instance);
            if (CLAIMED_FIELDS.contains(key)) {
                continue;
            }
            if (!ArtefactDropTable.rollInitial(rng, chance)) {
                continue;
            }
            if (spawnInLoadedField(overworld, data, instance, rng)) {
                CLAIMED_FIELDS.add(key);
                data.recordArtefact();
            }
        }
    }

    private static void retickLoaded(ServerLevel overworld, BlowoutSavedData data,
                                     long remaining, long total) {
        Random rng = new Random(overworld.random.nextLong());
        List<AnomalyInstance> fields = shuffledFields(overworld, rng);
        for (AnomalyInstance instance : fields) {
            if (ArtefactDropTable.capReached(data.artefactsSpawned(), Config.artefactMaxPerBlowout)) {
                break;
            }
            String key = fieldKey(instance);
            if (CLAIMED_FIELDS.contains(key)) {
                continue;
            }
            if (!ArtefactDropTable.rollRetick(rng, remaining, total,
                    Config.artefactRetickBaseChance)) {
                continue;
            }
            if (spawnInLoadedField(overworld, data, instance, rng)) {
                CLAIMED_FIELDS.add(key);
                data.recordArtefact();
            }
        }
    }

    private static List<AnomalyInstance> shuffledFields(ServerLevel overworld, Random rng) {
        List<AnomalyInstance> fields = collectFields(overworld);
        Collections.shuffle(fields, rng);
        return fields;
    }

    /** Point placements, authored regions and live spawner fields, deduplicated by id. */
    static List<AnomalyInstance> collectFields(ServerLevel overworld) {
        String dimensionId = overworld.dimension().location().toString();
        List<AnomalyInstance> fields = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AnomalyInstance placed : AnomalyPlacementStore.get(overworld).inDimension(dimensionId)) {
            if (seen.add(placed.region().id())) {
                fields.add(placed);
            }
        }
        for (ZoneRegion region : ZoneRegionStore.get(overworld).all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type == null) {
                continue;
            }
            if (seen.add(region.id())) {
                fields.add(new AnomalyInstance(region, type));
            }
        }
        for (AnomalyInstance spawned : AnomalyZoneSpawner.activeInstances(dimensionId)) {
            if (seen.add(spawned.region().id())) {
                fields.add(spawned);
            }
        }
        return fields;
    }

    private static String fieldKey(AnomalyInstance instance) {
        return instance.dimensionId() + "\n" + instance.region().id();
    }

    private static boolean spawnInLoadedField(ServerLevel overworld, BlowoutSavedData data,
                                              AnomalyInstance instance, Random rng) {
        BlockPos landing = findLoadedLanding(overworld, instance, rng);
        if (landing == null) {
            return false;
        }
        return spawnArtefactAt(overworld, data, landing, instance.type().id(),
                instance.tier().requiredLevel(), rng);
    }

    private static boolean spawnArtefactAt(ServerLevel overworld, BlowoutSavedData data,
                                           BlockPos landing, String anomalyTypeId, int tier, Random rng) {
        String artefactId = ArtefactDropTable.rollArtefactId(rng, anomalyTypeId, tier);
        ItemStack stack = stackFor(overworld, artefactId, tier);
        if (stack.isEmpty()) {
            return false;
        }
        ItemEntity artefact = new ItemEntity(overworld,
                landing.getX() + 0.5D, landing.getY() + 0.6D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        long lifetimeTicks = (long) Config.artefactLifetimeSec * 20L;
        artefact.lifespan = (int) Math.min(Integer.MAX_VALUE, Math.max(6000L, lifetimeTicks));
        CompoundTag persistent = artefact.getPersistentData();
        persistent.putBoolean(TAG_ARTEFACT, true);
        persistent.putLong(TAG_BORN, overworld.getGameTime());
        persistent.putLong(TAG_CYCLE, data.blowoutCycle());
        if (!overworld.addFreshEntity(artefact)) {
            return false;
        }
        return true;
    }

    private static ItemStack stackFor(ServerLevel level, String artefactId, int tier) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (entry.definition().id().equals(artefactId)) {
                ItemStack first = ArtefactItem.createFind(entry.item().get(), level.random);
                if (tier >= 2 && ArtefactItem.brightness(first) == 0) {
                    ItemStack reroll = ArtefactItem.createFind(entry.item().get(), level.random);
                    if (ArtefactItem.brightness(reroll) > ArtefactItem.brightness(first)) {
                        return reroll;
                    }
                }
                return first;
            }
        }
        List<ArtefactContent.Entry> catalog = ArtefactContent.entries();
        if (catalog.isEmpty()) {
            return ItemStack.EMPTY;
        }
        // Registry not ready or id renamed: fall back instead of dropping the roll.
        return ArtefactItem.createFind(catalog.get(0).item().get(), level.random);
    }

    private static int locationTierForBoundary(String boundaryId) {
        for (RaidLocations.Location location : RaidLocations.ALL) {
            if (location.boundaryId().equals(boundaryId)) {
                return RaidTier.ratingTier(location.id());
            }
        }
        return 1;
    }

    private static BlockPos findLandingInZone(ServerLevel overworld, ZoneRegion boundary,
                                              ZoneRegion zone, String dimensionId,
                                              List<ZoneRegion> protectedZones,
                                              List<BlockPos> spawnedPositions, Random rng) {
        int margin = (zone.sizeX() > 6 && zone.sizeZ() > 6) ? 2 : 0;
        int minX = zone.min().getX() + margin;
        int maxX = Math.max(minX, zone.max().getX() - margin);
        int minZ = zone.min().getZ() + margin;
        int maxZ = Math.max(minZ, zone.max().getZ() - margin);
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = minX + rng.nextInt(maxX - minX + 1);
            int z = minZ + rng.nextInt(maxZ - minZ + 1);
            BlockPos probe = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, probe)
                    || !boundary.containsHorizontal(dimensionId, probe)
                    || isInsideAny(protectedZones, dimensionId, probe)
                    || tooCloseToSpawned(spawnedPositions, x, z)) {
                continue;
            }
            int surface = overworld.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= overworld.getMinBuildHeight() + 1
                    || surface >= overworld.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!zone.containsHazard(dimensionId, pos)
                    || !overworld.getFluidState(pos).isEmpty() || !overworld.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static BlockPos findLandingInField(ServerLevel overworld, AnomalyInstance instance,
                                               String dimensionId, List<ZoneRegion> protectedZones,
                                               List<BlockPos> spawnedPositions, Random rng) {
        double radius = Math.max(1.0D, instance.horizontalSize() / 2.0D);
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double dist = rng.nextDouble() * radius;
            int x = (int) Math.round(instance.center().x + Math.cos(angle) * dist);
            int z = (int) Math.round(instance.center().z + Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(x, instance.region().min().getY(), z);
            if (isInsideAny(protectedZones, dimensionId, probe)
                    || tooCloseToSpawned(spawnedPositions, x, z)) {
                continue;
            }
            int surface = overworld.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= overworld.getMinBuildHeight() + 1
                    || surface >= overworld.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!overworld.getFluidState(pos).isEmpty() || !overworld.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static BlockPos findLoadedLanding(ServerLevel overworld, AnomalyInstance instance, Random rng) {
        double radius = Math.max(1.0D, instance.horizontalSize() / 2.0D);
        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double dist = rng.nextDouble() * radius;
            int x = (int) Math.round(instance.center().x + Math.cos(angle) * dist);
            int z = (int) Math.round(instance.center().z + Math.sin(angle) * dist);
            int surface;
            try {
                surface = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            } catch (Exception ignored) {
                continue;
            }
            if (surface <= overworld.getMinBuildHeight() + 1
                    || surface >= overworld.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!overworld.isLoaded(pos)) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static boolean tooCloseToSpawned(List<BlockPos> spawnedPositions, int x, int z) {
        for (BlockPos existing : spawnedPositions) {
            double dx = existing.getX() - x;
            double dz = existing.getZ() - z;
            if (dx * dx + dz * dz < MIN_ARTEFACT_SPACING_SQR) {
                return true;
            }
        }
        return false;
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
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : regions.all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            if (region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction")) {
                result.add(region);
            }
        }
        return result;
    }

    private static List<ZoneRegion> safeRegions(ZoneRegionStore regions, String dimensionId) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : regions.all()) {
            if (region.dimensionId().equals(dimensionId) && region.type().equalsIgnoreCase("safe")) {
                result.add(region);
            }
        }
        return result;
    }

    private static boolean isInsideAny(List<ZoneRegion> regions, String dimensionId, BlockPos pos) {
        for (ZoneRegion region : regions) {
            if (region.containsHorizontal(dimensionId, pos)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Decays surfaced artefacts older than the configured lifetime.
     * Runs periodically from the director; unloaded chunks are checked as
     * soon as they load because the born game-time keeps ticking.
     */
    static int sweepExpired(ServerLevel overworld, long lifetimeTicks) {
        long now = overworld.getGameTime();
        int removed = 0;
        for (Entity entity : overworld.getAllEntities()) {
            if (!(entity instanceof ItemEntity item) || item.isRemoved()) {
                continue;
            }
            if (!item.getPersistentData().getBoolean(TAG_ARTEFACT)) {
                continue;
            }
            long born = item.getPersistentData().getLong(TAG_BORN);
            if (born <= 0L) {
                continue;
            }
            if (!ArtefactDropTable.isExpired(now, born, lifetimeTicks)) {
                continue;
            }
            item.discard();
            removed++;
        }
        return removed;
    }

    /** Removes every uncollected surfaced artefact (next blowout starts). */
    static int clearLeftovers(ServerLevel overworld) {
        BlowoutSavedData.get(overworld).advanceBlowoutCycle();
        int removed = 0;
        for (Entity entity : overworld.getAllEntities()) {
            if (!(entity instanceof ItemEntity item) || item.isRemoved()) {
                continue;
            }
            if (!item.getPersistentData().getBoolean(TAG_ARTEFACT)) {
                continue;
            }
            item.discard();
            removed++;
        }
        clearRuntimeState();
        return removed;
    }

    static void clearRuntimeState() {
        CLAIMED_FIELDS.clear();
        ZONE_CLAIMS.clear();
    }

    /** Test hook: forgets per-cycle claims without touching the world. */
    static void clearClaimsForTests() {
        clearRuntimeState();
    }
}
