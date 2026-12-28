package com.raidpack.anomalies;

import com.raidpack.ExampleMod;
import com.raidpack.infection.InfectionDose;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.network.AnomalyReactionPacket;
import com.raidpack.network.AnomalyTriggerPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side anomaly simulation. Point placements use their own saved store;
 * editor anomaly fields reuse Core regions with the
 * type {@code anomaly} (optionally {@code anomaly_<id>}); an
 * {@code anomaly_zone_<id>} region also exposes its whole footprint. The
 * manager scans levels on a fixed interval and drives each field through its
 * discharge cycle: traps strike on contact, while auras press continuously
 * and discharge periodically while occupied.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyManager {
    /** Behaviour scan interval in ticks; motion effects are scaled to it. */
    private static final int SCAN_INTERVAL = 4;
    private static final double TRIGGER_BROADCAST_RANGE_SQR = 64.0D * 64.0D;
    /** Safety cap so deleted regions can never grow the state map. */
    private static final int MAX_FIELD_STATES = 2048;

    private static final Map<String, AnomalyFieldState> FIELD_STATES = new HashMap<>();
    /** Current light positions; durable ownership lives in AnomalyLightStore. */
    private static final Map<String, BlockPos> FIELD_LIGHTS = new HashMap<>();
    private record CachedHazardIndex(long gameTime, AnomalyHazardIndex index) {}
    private static final Map<String, CachedHazardIndex> HAZARD_CACHE = new HashMap<>();
    private static long tickCounter;
    /**
     * Blowout surge, driven by the zone blowout director: while a blowout
     * warning/strike runs, anomaly cooldowns tick twice as fast, so the Zone
     * reads as agitated. Pure presentation pressure — no damage retuning.
     */
    private static volatile boolean blowoutSurge;
    /**
     * Ticks remaining in the post-blowout residue window: for about two
     * minutes the sampled fields keep a faint glow bed while the world settles.
     */
    private static volatile int residueTicks;
    /** Player reach for drifting field motes. */
    private static final double MOTE_REACH = 40.0D;
    /** Per-second mote cap so thick field clusters stay cheap. */
    private static final int MOTES_PER_PASS = 8;

    private AnomalyManager() {
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) {
            return;
        }
        tickCounter++;
        if (residueTicks > 0) {
            residueTicks--;
        }
        if (!(event.level instanceof ServerLevel level)
                || level.getGameTime() % SCAN_INTERVAL != 0) {
            return;
        }
        scanLevel(level);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        FIELD_STATES.clear();
        FIELD_LIGHTS.clear();
        HAZARD_CACHE.clear();
        residueTicks = 0;
    }

    /** Short phase/timer label for the {@code anomaly phase} debug command. */
    public static String describe(String dimensionId, String regionId) {
        AnomalyFieldState state = FIELD_STATES.get(fieldKey(dimensionId, regionId));
        if (state == null) {
            return "IDLE";
        }
        return state.phase().name() + "/" + Math.max(0, state.timerTicks());
    }

    private static String fieldKey(String dimensionId, String regionId) {
        return dimensionId + "\n" + regionId;
    }

    /** Called by the blowout director: agitate (or calm) every anomaly field. */
    public static void setBlowoutSurge(boolean active) {
        blowoutSurge = active;
    }

    /** Cooldown step, doubled while a blowout agitates the Zone. */
    private static int cooldownStep() {
        double step = (blowoutSurge ? SCAN_INTERVAL * 2 : SCAN_INTERVAL)
                * com.raidpack.world.ActiveRaidState.current().anomalyCooldownStepScale();
        return Math.max(SCAN_INTERVAL, (int) Math.round(step));
    }

    /** Opens the roughly two-minute post-blowout field glow window. */
    public static void setBlowoutResidue() {
        residueTicks = 2 * 60 * 20;
    }

    /**
     * Short warning burst played when a zone spawner brings a new field into
     * the world: sells the "anomaly migration" moment without being loud.
     */
    public static void announceFieldAppearance(ServerLevel level, AnomalyInstance instance) {
        broadcastTrigger(level, instance, instance.center(), true);
    }

    /**
     * Every anomaly hazard footprint of the level: authored zone footprints
     * (their whole area is contaminated), the random raid-boundary layout,
     * wand-placed singles and legacy editor regions. Spawn directors use the
     * list to keep quest objectives and raid NPCs out of anomaly hazards.
     */
    public static List<ZoneRegion> hazardRegions(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> hazards = new ArrayList<>();
        for (AnomalyInstance instance : EventAnomalyFields.inDimension(dimensionId)) hazards.add(instance.region());
        for (AnomalyInstance instance : AnomalyPlacementStore.get(level).inDimension(dimensionId)) {
            hazards.add(instance.region());
        }
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            if (AnomalyType.resolve(region.type(), region.id()) != null
                    || !AnomalyZoneSpawner.zoneAnomalyTypes(region.type()).isEmpty()) {
                hazards.add(region);
            }
        }
        // The raid layout is seeded lazily on the first scan with a player
        // inside the boundary, while quest objectives are picked right after
        // the deploy teleport; force the seed so the fresh layout is visible.
        for (AnomalyInstance instance : AnomalyZoneSpawner.ensureRaidPopulation(level)) {
            hazards.add(instance.region());
        }
        for (DynamicRaidHazards.ExposureZone cluster : AnomalyZoneSpawner.dynamicClusters(dimensionId)) {
            hazards.add(cluster.toPolygonRegion());
        }
        return hazards;
    }

    /** Whether the position lies inside any anomaly hazard (box regions respect Y). */
    public static boolean insideHazard(ServerLevel level, BlockPos position) {
        String dimensionId = level.dimension().location().toString();
        for (ZoneRegion hazard : hazardRegions(level)) {
            if (containsHazardRegion(hazard, dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    /** Matches authored anomaly zones strictly in 3D when boxed, and single fields with a small slope tolerance. */
    public static boolean containsHazardRegion(ZoneRegion hazard, String dimensionId, BlockPos position) {
        if (!AnomalyZoneSpawner.zoneAnomalyTypes(hazard.type()).isEmpty()) {
            return hazard.containsHazard(dimensionId, position);
        }
        if (hazard.isVerticallyBounded()) {
            int y = position.getY();
            if (y < hazard.min().getY() - AnomalyHazardIndex.FIELD_VERTICAL_PADDING
                    || y > hazard.max().getY() + AnomalyHazardIndex.FIELD_VERTICAL_PADDING) {
                return false;
            }
        }
        return hazard.containsHorizontal(dimensionId, position);
    }

    /**
     * Read-only cached hazard index for pathfinding, AI steering and simulation
     * routing. Refreshed at most once per {@link #SCAN_INTERVAL} ticks and never
     * triggers lazy raid population seeding.
     */
    public static AnomalyHazardIndex hazardIndex(ServerLevel level) {
        if (level == null) return AnomalyHazardIndex.EMPTY;
        String dimensionId = level.dimension().location().toString();
        long now = level.getGameTime();
        CachedHazardIndex cached = HAZARD_CACHE.get(dimensionId);
        if (cached != null && now >= cached.gameTime() && now - cached.gameTime() < SCAN_INTERVAL) {
            return cached.index();
        }
        List<ZoneRegion> zones = new ArrayList<>();
        List<ZoneRegion> fields = new ArrayList<>();
        for (AnomalyInstance instance : EventAnomalyFields.inDimension(dimensionId)) {
            fields.add(instance.region());
        }
        for (AnomalyInstance instance : AnomalyPlacementStore.get(level).inDimension(dimensionId)) {
            fields.add(instance.region());
        }
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(region.type()).isEmpty()) {
                zones.add(region);
            } else if (AnomalyType.resolve(region.type(), region.id()) != null) {
                fields.add(region);
            }
        }
        for (AnomalyInstance instance : AnomalyZoneSpawner.raidInstances(dimensionId)) {
            fields.add(instance.region());
        }
        for (DynamicRaidHazards.ExposureZone cluster : AnomalyZoneSpawner.dynamicClusters(dimensionId)) {
            zones.add(cluster.toPolygonRegion());
        }
        AnomalyHazardIndex index = new AnomalyHazardIndex(dimensionId, zones, fields);
        HAZARD_CACHE.put(dimensionId, new CachedHazardIndex(now, index));
        return index;
    }

    /** Fast cached check: whether (x, z) lies inside or within {@code margin} blocks of any anomaly hazard. */
    public static boolean insideHazardFast(ServerLevel level, int x, int z, int margin) {
        return hazardIndex(level).containsAny(x, z, margin);
    }

    /** Fast cached height-aware check: box regions respect vertical bounds. */
    public static boolean insideHazardFast(ServerLevel level, int x, int y, int z, int margin) {
        return hazardIndex(level).containsAny(x, y, z, margin);
    }

    /** Fast cached check: whether {@code pos} lies inside or within {@code margin} blocks of any anomaly hazard. */
    public static boolean insideHazardFast(ServerLevel level, BlockPos pos, int margin) {
        return pos != null && hazardIndex(level).containsAny(pos.getX(), pos.getY(), pos.getZ(), margin);
    }

    /** Fast cached check: whether (x, z) lies inside or within {@code margin} blocks of an authored anomaly zone. */
    public static boolean insideAnomalyZone(ServerLevel level, int x, int z, int margin) {
        return hazardIndex(level).containsZone(x, z, margin);
    }

    /** Fast cached height-aware check: box zones respect {@code [min.y, max.y]}. */
    public static boolean insideAnomalyZone(ServerLevel level, int x, int y, int z, int margin) {
        return hazardIndex(level).containsZone(x, y, z, margin);
    }

    /** Fast cached check: whether {@code pos} lies inside or within {@code margin} blocks of an authored anomaly zone. */
    public static boolean insideAnomalyZone(ServerLevel level, BlockPos pos, int margin) {
        return pos != null && hazardIndex(level).containsZone(pos.getX(), pos.getY(), pos.getZ(), margin);
    }

    private static void scanLevel(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        Set<String> seen = new HashSet<>();
        Set<String> litSeen = new HashSet<>();
        List<AnomalyInstance> instances = new ArrayList<>(
                AnomalyPlacementStore.get(level).inDimension(dimensionId));
        instances.addAll(EventAnomalyFields.inDimension(dimensionId));
        List<ZoneRegion> zones = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type != null) {
                instances.add(new AnomalyInstance(region, type));
                continue;
            }
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(region.type()).isEmpty()) {
                zones.add(region);
            }
        }
        for (ZoneRegion zone : zones) {
            instances.addAll(AnomalyZoneSpawner.tickZone(level, zone));
        }
        // Random raid-boundary layout: lazily seeded rotation of spawned
        // fields (not in the region store), simulated exactly like authored
        // anomalies and re-rolled in full after every blowout.
        instances.addAll(AnomalyZoneSpawner.ensureRaidPopulation(level));
        blowoutResidueMotes(level, instances);
        Map<UUID, EnumMap<InfectionType, InfectionDose>> exposures = new HashMap<>();
        for (ZoneRegion zone : zones) {
            // Polygon/chunk zones are horizontal map footprints; box zones carry
            // explicit vertical bounds so underground labs never leak to the surface.
            List<LivingEntity> occupants = zoneOccupants(level, zone, dimensionId);
            for (AnomalyType type : AnomalyZoneSpawner.zoneAnomalyTypes(zone.type())) {
                registerExposure(new AnomalyInstance(zone, type,
                        AnomalyZoneSpawner.zoneTier(zone.type())), occupants, exposures);
            }
        }
        for (DynamicRaidHazards.ExposureZone dynamicZone : AnomalyZoneSpawner.dynamicExposureZones(dimensionId)) {
            registerDynamicExposure(level, dimensionId, dynamicZone, exposures);
        }
        Set<String> zoneIds = new HashSet<>();
        for (ZoneRegion zone : zones) {
            zoneIds.add(zone.id());
        }
        if (AnomalyZoneSpawner.pruneMissing(level, zoneIds)
                | AnomalyZoneSpawner.pruneExpiredRaid(level)) {
            AnomalyZoneSpawner.broadcast(level.getServer());
        }
        for (AnomalyInstance instance : instances) {
            AnomalyType type = instance.type();
            String regionId = instance.region().id();
            playAmbientSound(level, instance);
            if (FIELD_STATES.size() >= MAX_FIELD_STATES && !FIELD_STATES.containsKey(fieldKey(dimensionId, regionId))) {
                continue;
            }
            String fieldKey = fieldKey(dimensionId, regionId);
            AnomalyFieldState state = FIELD_STATES.computeIfAbsent(fieldKey, key -> new AnomalyFieldState());
            seen.add(fieldKey);
            // Electra and Kissel cast true colored 3D dynamic light client-side so
            // shaderpacks without colored blocklight do not wash them in warm torch orange.
            // Server LightBlocks stay on fiery Lighter eruptions (matching warm flame light).
            List<LivingEntity> occupants = occupants(level, instance, dimensionId);
            // Individual anomalies deal impact damage and motion effects only.
            // Persistent contamination comes from authored anomaly-zone footprints.
            if (state.phase() != AnomalyFieldState.Phase.COOLDOWN) {
                applyPressure(level, instance, occupants);
            }
            if (type.isAura()) {
                tickAura(level, instance, state, occupants);
            } else {
                tickTrap(level, instance, state, occupants);
            }
            if (type == AnomalyType.LIGHTER) {
                // Light starts on the same scan as the immediate eruption.
                updateZharkaLight(level, fieldKey, instance, state);
                if (FIELD_LIGHTS.containsKey(fieldKey)) {
                    litSeen.add(fieldKey);
                }
            }
        }
        FIELD_STATES.keySet().removeIf(key -> !seen.contains(key)
                && key.startsWith(dimensionId + "\n"));
        com.raidpack.extraction.granit.GranitDungeonDirector.collectExposures(level, exposures);
        applyInfectionTick(level, exposures);
        // Remove light blocks of electra/lighter/kissel fields that vanished or changed type.
        var lightIt = FIELD_LIGHTS.entrySet().iterator();
        while (lightIt.hasNext()) {
            var entry = lightIt.next();
            if (entry.getKey().startsWith(dimensionId + "\n") && !litSeen.contains(entry.getKey())) {
                lightIt.remove();
            }
        }
        Set<BlockPos> activeLights = new HashSet<>();
        FIELD_LIGHTS.forEach((key, pos) -> {
            if (key.startsWith(dimensionId + "\n")) {
                activeLights.add(pos);
            }
        });
        AnomalyLightStore.get(level).cleanup(level, activeLights);
        if (tickCounter % 600L == 0) {
            FIELD_STATES.entrySet().removeIf(entry ->
                    !seen.contains(entry.getKey()) && entry.getValue().phase() == AnomalyFieldState.Phase.IDLE);
        }
    }

    /**
     * Faint glowing residue above nearby fields for a couple of minutes after
     * a blowout. Normal idle effects belong to the type-specific client renderer;
     * a shared dust sprite would add smoke clouds even to geometry-only fields.
     */
    private static void blowoutResidueMotes(ServerLevel level, List<AnomalyInstance> instances) {
        if (residueTicks <= 0 || (level.getGameTime() % 20L) != 0L || instances.isEmpty()) {
            return;
        }
        int spawned = 0;
        for (Player player : level.players()) {
            AABB reach = player.getBoundingBox().inflate(MOTE_REACH);
            for (AnomalyInstance instance : instances) {
                if (spawned >= MOTES_PER_PASS) {
                    return;
                }
                if (!instance.bounds().intersects(reach)) {
                    continue;
                }
                var region = instance.region();
                double x = region.min().getX() + level.random.nextDouble() * region.sizeX();
                double y = region.min().getY() + level.random.nextDouble() * region.sizeY();
                double z = region.min().getZ() + level.random.nextDouble() * region.sizeZ();
                if (level.random.nextInt(3) == 0) {
                    burst(level, AnomalyParticles.GLOW, x, y, z, 1, 0.4D, 0.4D, 0.4D, 0.02D);
                }
                spawned++;
            }
        }
    }

    private static List<LivingEntity> occupants(ServerLevel level, AnomalyInstance instance, String dimensionId) {
        List<LivingEntity> found = level.getEntitiesOfClass(
                LivingEntity.class, instance.bounds().inflate(0.5D, AnomalyGround.SEARCH + 3.0D, 0.5D),
                entity -> entity.isAlive() && !entity.isSpectator());
        List<LivingEntity> inside = new ArrayList<>(found.size());
        for (LivingEntity entity : found) {
            if (AnomalyGround.touches(instance, level, entity.getBoundingBox())) {
                inside.add(entity);
            }
        }
        return inside;
    }

    /**
     * Finds players inside an authored anomaly zone. Box zones check their 3D
     * bounds so underground facilities and pits stay isolated from the surface;
     * polygons and chunk zones remain horizontal footprints.
     */
    private static List<LivingEntity> zoneOccupants(ServerLevel level, ZoneRegion zone,
                                                     String dimensionId) {
        List<LivingEntity> inside = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator()
                    && zone.containsHazard(dimensionId, player.blockPosition())) {
                inside.add(player);
            }
        }
        return inside;
    }

    /**
     * Adds one channel per player; overlapping same-channel fields do not
     * double the dose. The strongest pressure wins and carries its tier.
     */
    private static void registerExposure(AnomalyInstance instance, List<LivingEntity> occupants,
                                         Map<UUID, EnumMap<InfectionType, InfectionDose>> exposures) {
        InfectionType channel = instance.type().infectionType();
        if (channel == null || instance.type().infectionPerTick() <= 0) {
            return;
        }
        InfectionDose dose = new InfectionDose(instance.type().infectionPerTick(), instance.tier());
        for (LivingEntity entity : occupants) {
            if (entity instanceof ServerPlayer player) {
                exposures.computeIfAbsent(player.getUUID(), ignored ->
                                new EnumMap<>(InfectionType.class))
                        .merge(channel, dose, InfectionDose::merge);
            }
        }
    }

    private static void registerDynamicExposure(ServerLevel level, String dimensionId,
                                                DynamicRaidHazards.ExposureZone zone,
                                                Map<UUID, EnumMap<InfectionType, InfectionDose>> exposures) {
        InfectionType channel = zone.infectionType();
        int perTick = zone.infectionPerTick();
        if (channel == null || perTick <= 0) {
            return;
        }
        InfectionDose dose = new InfectionDose(perTick, zone.tier());
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator()
                    && zone.contains(dimensionId, player.getX(), player.getY(), player.getZ())) {
                exposures.computeIfAbsent(player.getUUID(), ignored ->
                                new EnumMap<>(InfectionType.class))
                        .merge(channel, dose, InfectionDose::merge);
            }
        }
    }

    private static void applyInfectionTick(ServerLevel level,
                                            Map<UUID, EnumMap<InfectionType, InfectionDose>> exposures) {
        for (ServerPlayer player : level.players()) {
            EnumMap<InfectionType, InfectionDose> channels = exposures.get(player.getUUID());
            PlayerInfections.passiveTick(player, channels, SCAN_INTERVAL);
        }
    }

    /**
     * Real block light for fiery zharka eruptions so nearby hands, weapons and
     * entities catch the warm flash even in the vanilla lightmap. Re-checks
     * stale light sections if a persisted LightBlock loaded with zero BlockLight.
     */
    private static void updateFieldLight(ServerLevel level, String key,
                                         AnomalyInstance instance, double heightAboveGround,
                                         int lightLevel) {
        BlockPos basePos = BlockPos.containing(instance.center().x,
                AnomalyGround.surface(level, instance.center().x, instance.center().z,
                        instance.region().min().getY()) + heightAboveGround, instance.center().z);
        FIELD_LIGHTS.remove(key);
        if (basePos.getY() < level.getMinBuildHeight() + 1 || basePos.getY() >= level.getMaxBuildHeight()) {
            return;
        }
        AnomalyLightStore lights = AnomalyLightStore.get(level);
        if (!level.isLoaded(basePos)) {
            if (lights.owns(basePos)) {
                FIELD_LIGHTS.put(key, basePos);
            }
            return;
        }
        BlockPos pos = basePos;
        var state = level.getBlockState(pos);
        if (!state.isAir() && !(state.is(Blocks.LIGHT) && lights.owns(pos))) {
            BlockPos above = basePos.above();
            if (above.getY() < level.getMaxBuildHeight() && level.isLoaded(above)) {
                var aboveState = level.getBlockState(above);
                if (aboveState.isAir() || (aboveState.is(Blocks.LIGHT) && lights.owns(above))) {
                    pos = above;
                    state = aboveState;
                }
            }
        }
        if (state.isAir()) {
            if (!level.setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, lightLevel), 3)) {
                return;
            }
            lights.remember(pos);
            FIELD_LIGHTS.put(key, pos);
        } else if (state.is(Blocks.LIGHT) && lights.owns(pos)) {
            if (state.getValue(LightBlock.LEVEL) != lightLevel) {
                level.setBlock(pos, state.setValue(LightBlock.LEVEL, lightLevel), 3);
            } else if (level.getBrightness(LightLayer.BLOCK, pos) < lightLevel) {
                level.getChunkSource().getLightEngine().checkBlock(pos);
            }
            FIELD_LIGHTS.put(key, pos);
        }
    }

    /**
     * Zharka light follows the trap phase: no light at rest (the danger stays
     * hidden like the S.T.A.L.K.E.R. Burner), with a flash while the
     * eruption visual is alive (~20 ticks).
     */
    private static void updateZharkaLight(ServerLevel level, String key,
                                          AnomalyInstance instance, AnomalyFieldState state) {
        switch (state.phase()) {
            case COOLDOWN -> {
                if (state.timerTicks() > instance.type().cooldownTicks() - 20) {
                    updateFieldLight(level, key, instance, 1.0D, 15);
                } else {
                    FIELD_LIGHTS.remove(key);
                }
            }
            default -> FIELD_LIGHTS.remove(key);
        }
    }

    /** Continuous field pressure applied every scan while victims stay inside. */
    private static void applyPressure(ServerLevel level, AnomalyInstance instance, List<LivingEntity> occupants) {
        if (occupants.isEmpty()) {
            return;
        }
        AnomalyType type = instance.type();
        switch (type) {
            case KISSEL -> {
                for (LivingEntity entity : occupants) {
                    entity.addEffect(new MobEffectInstance(
                            MobEffects.MOVEMENT_SLOWDOWN, 80, 2, true, false));
                    entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 1, true, false));
                }
            }
            case STEAM -> {
                for (LivingEntity entity : occupants) {
                    // The client's pale condensation veil replaces vanilla black blindness fog.
                    entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0, true, false));
                }
            }
            case CAROUSEL -> {
                for (LivingEntity entity : occupants) {
                    Vec3 toCenter = instance.center().subtract(entity.position());
                    Vec3 horizontal = new Vec3(toCenter.x, 0.0D, toCenter.z);
                    double dist = horizontal.length();
                    if (dist > 0.05D) {
                        Vec3 inward = horizontal.normalize();
                        Vec3 swirl = new Vec3(inward.z, 0.0D, -inward.x);
                        // Steer into an orbit without accumulating outward inertia.
                        double suck = Math.min(0.38D, dist * 0.3D);
                        double spin = Math.min(0.22D, dist * 0.4D);
                        Vec3 current = entity.getDeltaMovement();
                        Vec3 orbit = inward.scale(suck).add(swirl.scale(spin));
                        setMotion(entity, new Vec3(current.x * 0.2D + orbit.x,
                                type.liftSpeed(), current.z * 0.2D + orbit.z));
                    } else {
                        applyBoundedMotion(entity, new Vec3(0.0D, 0.06D, 0.0D));
                    }
                }
            }
            default -> {
            }
        }
    }

    /** Aura fields: discharge on a fixed period while occupied. */
    private static void tickAura(ServerLevel level, AnomalyInstance instance,
                                 AnomalyFieldState state, List<LivingEntity> occupants) {
        if (occupants.isEmpty()) {
            state.tickDown(cooldownStep());
            return;
        }
        if (state.timerTicks() <= 0) {
            discharge(level, instance, occupants);
            state.settle(instance.type().cooldownTicks());
        }
        state.tickDown(cooldownStep());
    }

    /** Trap fields: strike on the first occupied scan, then cool down. */
    private static void tickTrap(ServerLevel level, AnomalyInstance instance,
                                 AnomalyFieldState state, List<LivingEntity> occupants) {
        // Electra strikes on any touch; other traps use their inner zone.
        List<LivingEntity> victims = instance.type() == AnomalyType.ELECTRA
                ? occupants : victims(level, instance, occupants);
        switch (state.phase()) {
            case IDLE -> {
                if (!victims.isEmpty()) {
                    if (instance.type() == AnomalyType.CAROUSEL) {
                        state.capture(32);
                        SoundEvent spinSound = sound("anomaly_carousel_spin");
                        if (spinSound != null) {
                            Vec3 anchor = victims.get(0).position();
                            level.playSound(null, anchor.x, anchor.y + 0.8D, anchor.z,
                                    spinSound, SoundSource.AMBIENT, 1.15F, 1.0F);
                        }
                        for (LivingEntity victim : victims) {
                            broadcastReaction(level, victim, AnomalyType.CAROUSEL,
                                    AnomalyReactionMotion.PHASE_CAPTURE);
                        }
                    } else {
                        discharge(level, instance, victims);
                        state.coolDown(instance.type().cooldownTicks());
                    }
                }
            }
            case CAPTURING -> {
                if (state.tickDown(SCAN_INTERVAL)) {
                    if (!occupants.isEmpty()) {
                        discharge(level, instance, occupants);
                    }
                    state.coolDown(instance.type().cooldownTicks());
                }
            }
            case COOLDOWN -> {
                if (state.tickDown(cooldownStep())) {
                    state.disarm();
                }
            }
        }
    }

    /** Victims able to arm the trap: inner zone (and on ground for trampoline). */
    private static List<LivingEntity> victims(ServerLevel level, AnomalyInstance instance, List<LivingEntity> occupants) {
        AnomalyType type = instance.type();
        Vec3 center = instance.center();
        List<LivingEntity> victims = new ArrayList<>(occupants.size());
        for (LivingEntity entity : occupants) {
            if (type == AnomalyType.TRAMPOLINE && !grounded(level, instance, entity)) {
                continue;
            }
            double x = Math.max(entity.getBoundingBox().minX, Math.min(entity.getBoundingBox().maxX, center.x));
            double z = Math.max(entity.getBoundingBox().minZ, Math.min(entity.getBoundingBox().maxZ, center.z));
            double radius = 0.9D;
            if (AnomalyContact.horizontal(x, z, center.x, center.z,
                    instance.region().sizeX() * 0.5D, instance.region().sizeZ() * 0.5D, radius)) {
                victims.add(entity);
            }
        }
        return victims;
    }

    private static void discharge(ServerLevel level, AnomalyInstance instance, List<LivingEntity> victims) {
        AnomalyType type = instance.type();
        switch (type) {
            case ELECTRA -> {
                int sent = 0;
                for (LivingEntity victim : victims) {
                    damage(level, victim, type, falloffDamage(instance, victim));
                    broadcastReaction(level, victim, type, AnomalyReactionMotion.PHASE_HIT);
                    // Electric shock: brief muscle spasm (slow) + sharp shove away from the strike.
                    victim.addEffect(new MobEffectInstance(
                            MobEffects.MOVEMENT_SLOWDOWN, 35, 4, true, false));
                    victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 2, true, false));
                    Vec3 away = victim.position().subtract(instance.center());
                    Vec3 horizontal = new Vec3(away.x, 0.0D, away.z);
                    if (horizontal.lengthSqr() < 0.01D) {
                        double angle = level.random.nextDouble() * Math.PI * 2.0D;
                        horizontal = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
                    }
                    applyMotion(victim, horizontal.normalize().scale(0.35D).add(0.0D, 0.28D, 0.0D));
                    if (sent < 5) {
                        broadcastTrigger(level, instance, victim.position(), false, sent == 0);
                        sent++;
                    }
                }
                Vec3 anchor = victims.isEmpty() ? instance.center() : victims.get(0).position();
                if (victims.isEmpty()) {
                    broadcastTrigger(level, instance, anchor, false);
                }
            }
            case KISSEL -> {
                for (LivingEntity victim : victims) {
                    damage(level, victim, type, falloffDamage(instance, victim));
                    victim.addEffect(new MobEffectInstance(MobEffects.POISON, 80, 0, true, false));
                    broadcastReaction(level, victim, type, AnomalyReactionMotion.PHASE_HIT);
                }
                Vec3 anchor = victims.isEmpty() ? instance.center() : victims.get(0).position();
                broadcastTrigger(level, instance, anchor, false);
            }
            case STEAM -> {
                for (LivingEntity victim : victims) {
                    damage(level, victim, type, falloffDamage(instance, victim));
                    victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 0, true, false));
                }
                broadcastTrigger(level, instance, victims.get(0).position(), false);
            }
            case LIGHTER -> {
                // Burner eruption: impact damage plus a long burn. No launch —
                // zharka kills with heat, not with a trampoline throw.
                for (LivingEntity victim : victims) {
                    damage(level, victim, type, falloffDamage(instance, victim));
                    victim.setSecondsOnFire(8);
                    broadcastReaction(level, victim, type, AnomalyReactionMotion.PHASE_HIT);
                }
                Vec3 anchor = victims.isEmpty() ? instance.center() : victims.get(0).position();
                broadcastTrigger(level, instance, anchor, false);
            }
            case CAROUSEL -> {
                for (LivingEntity victim : victims) {
                    Vec3 toCenter = instance.center().subtract(victim.position());
                    Vec3 horizontal = new Vec3(toCenter.x, 0.0D, toCenter.z);
                    Vec3 swirl = horizontal.lengthSqr() > 0.001D
                            ? new Vec3(horizontal.z, 0.0D, -horizontal.x).normalize()
                            : new Vec3(1.0D, 0.0D, 0.0D);
                    // Torn off the ground along the spin: fall damage lands the rest.
                    victim.fallDistance = 0.0F;
                    damage(level, victim, type, falloffDamage(instance, victim));
                    setMotion(victim, swirl.scale(0.22D).add(0.0D, 0.85D, 0.0D));
                    victim.addEffect(new MobEffectInstance(
                            MobEffects.CONFUSION, 60, 0, true, false));
                    broadcastReaction(level, victim, type, AnomalyReactionMotion.PHASE_DISCHARGE);
                }
                broadcastTrigger(level, instance, instance.center(), false);
            }
            case TRAMPOLINE -> {
                List<LivingEntity> grounded = new ArrayList<>();
                for (LivingEntity victim : victims) {
                    if (grounded(level, instance, victim)) {
                        victim.fallDistance = 0.0F;
                        applyMotion(victim, new Vec3(0.0D, type.liftSpeed(), 0.0D));
                        damage(level, victim, type, falloffDamage(instance, victim));
                        broadcastReaction(level, victim, type, AnomalyReactionMotion.PHASE_HIT);
                        grounded.add(victim);
                    }
                }
                Vec3 anchor = grounded.isEmpty() ? instance.center() : grounded.get(0).position();
                broadcastTrigger(level, instance, anchor, false);
            }
            case BLACKHOLE -> {
                for (LivingEntity victim : victims) {
                    BlackHoleCapture.start(level, instance, victim);
                }
                broadcastTrigger(level, instance, instance.center(), false);
            }
        }
    }

    /** Discharge damage fades to 65% at the actual elliptical field edge. */
    private static float falloffDamage(AnomalyInstance instance, LivingEntity victim) {
        Vec3 center = instance.center();
        double dx = victim.getX() - center.x;
        double dz = victim.getZ() - center.z;
        double rx = Math.max(0.5D, instance.region().sizeX() * 0.5D);
        double rz = Math.max(0.5D, instance.region().sizeZ() * 0.5D);
        double factor = 1.0D - 0.35D * Math.min(1.0D, Math.sqrt(dx * dx / (rx * rx) + dz * dz / (rz * rz)));
        return Math.max(1.0F, (float) (instance.type().damage() * factor));
    }

    private static void applyMotion(LivingEntity entity, Vec3 motion) {
        Vec3 current = entity.getDeltaMovement();
        setMotion(entity, current.add(motion));
    }

    private static boolean grounded(ServerLevel level, AnomalyInstance field, LivingEntity entity) {
        if (entity.onGround()) return true;
        double surface = AnomalyGround.surface(level, entity.getX(), entity.getZ(), field.region().min().getY());
        return Math.abs(entity.getY() - surface) <= 0.12D && entity.getDeltaMovement().y <= 0.1D;
    }

    private static void applyBoundedMotion(LivingEntity entity, Vec3 acceleration) {
        Vec3 next = entity.getDeltaMovement().add(acceleration);
        double speed = Math.sqrt(next.x * next.x + next.z * next.z);
        double scale = speed > 0.85D ? 0.85D / speed : 1.0D;
        setMotion(entity, new Vec3(next.x * scale, Math.max(-0.65D, Math.min(0.3D, next.y)), next.z * scale));
    }

    private static void setMotion(LivingEntity entity, Vec3 motion) {
        entity.setDeltaMovement(motion);
        entity.hasImpulse = true;
        if (entity instanceof ServerPlayer player) {
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
    }

    private static void damage(ServerLevel level, LivingEntity entity, AnomalyType type, float amount) {
        entity.hurt(new AnomalyImpactDamage(level, type), amount);
    }

    private static void playAmbientSound(ServerLevel level, AnomalyInstance instance) {
        int period = Math.max(1, (instance.type().ambientIntervalTicks() + SCAN_INTERVAL - 1) / SCAN_INTERVAL);
        int phase = Math.floorMod(instance.region().id().hashCode(), period);
        if ((level.getGameTime() / SCAN_INTERVAL + phase) % period != 0) {
            return;
        }
        SoundEvent sound = sound(instance.type().ambientSoundId());
        if (sound == null) {
            return;
        }
        Vec3 center = instance.center();
        double groundY = AnomalyGround.surface(level, center.x, center.z, instance.region().min().getY());
        // Volumes above one stretch the default 16-block audible radius.
        float volume = Math.max(0.9F, Math.min(instance.horizontalSize() / 16.0F, 4.0F));
        float pitch = 0.98F + level.random.nextFloat() * 0.04F;
        level.playSound(null, center.x, groundY + 0.5D, center.z,
                sound, SoundSource.AMBIENT, volume, pitch);
    }

    /** Broadcasts a player's anomaly hit/capture reaction to all nearby clients (local + remote). */
    public static void broadcastReaction(ServerLevel level, LivingEntity victim,
                                         AnomalyType type, byte phaseCode) {
        if (!(victim instanceof ServerPlayer) || AnomalyReactionMotion.Kind.fromAnomalyType(type) == null) {
            return;
        }
        AnomalyReactionPacket packet = new AnomalyReactionPacket(victim.getId(), type.id(), phaseCode);
        for (ServerPlayer viewer : level.players()) {
            if (viewer == victim || viewer.distanceToSqr(victim) <= TRIGGER_BROADCAST_RANGE_SQR) {
                ModNetworking.sendToPlayer(viewer, packet);
            }
        }
    }

    private static void broadcastTrigger(ServerLevel level, AnomalyInstance instance, Vec3 position, boolean windup) {
        broadcastTrigger(level, instance, position, windup, true);
    }

    private static void broadcastTrigger(ServerLevel level, AnomalyInstance instance, Vec3 position,
                                         boolean windup, boolean playAudio) {
        SoundEvent sound = sound(windup ? instance.type().ambientSoundId() : instance.type().hitSoundId());
        Vec3 center = instance.center();
        if (position.equals(center)) {
            position = new Vec3(center.x, AnomalyGround.surface(level, center.x, center.z,
                    instance.region().min().getY()) + 0.05D, center.z);
        }
        for (Player player : level.players()) {
            double distanceSqr = player.distanceToSqr(center.x, center.y, center.z);
            if (distanceSqr > TRIGGER_BROADCAST_RANGE_SQR) {
                continue;
            }
            ModNetworking.sendToPlayer((ServerPlayer) player,
                    new AnomalyTriggerPacket(instance.type().id(), position.x, position.y, position.z, windup));
        }
        if (sound != null && playAudio) {
            float volume = windup ? 0.7F : 1.2F;
            float pitch = 0.98F + level.random.nextFloat() * 0.04F;
            level.playSound(null, position.x, position.y, position.z,
                    sound, SoundSource.AMBIENT, volume, pitch);
        }
        spawnFieldParticles(level, instance, position, windup);
    }

    private static void spawnFieldParticles(ServerLevel level, AnomalyInstance instance, Vec3 position, boolean windup) {
        double x = position.x;
        double y = position.y + 0.5D;
        double z = position.z;
        switch (instance.type()) {
            case ELECTRA -> {
                if (!windup) {
                    // Procedural 3D lightning + plasma orb only; sprite bursts break under shaderpacks.
                    // Removed legacy black-background arc sprite burst.
                }
            }
            case KISSEL, CAROUSEL, TRAMPOLINE, STEAM -> {
                // Pure procedural geometry; translucent smoke sprites break shader-pack depth/fog.
            }
            case LIGHTER -> {
                // Flame plume and smoke cap are procedural geometry composited after shader packs;
                // large translucent flame/smoke sprites write depth and break shader-pack depth/fog.
                if (windup) {
                    burst(level, AnomalyParticles.SPARK, x, y, z, 8, 1.0D, 0.8D, 1.0D, 0.10D);
                    burst(level, AnomalyParticles.GLOW, x, position.y + 0.25D, z,
                            4, 1.2D, 0.3D, 1.2D, 0.04D);
                } else {
                    burst(level, AnomalyParticles.SPARK, x, y, z, 22, 1.4D, 1.6D, 1.4D, 0.16D);
                    burst(level, AnomalyParticles.GLOW, x, position.y + 0.4D, z,
                            10, 1.6D, 0.6D, 1.6D, 0.06D);
                }
            }
            case BLACKHOLE ->
                    burst(level, AnomalyParticles.GLOW, x, y, z, windup ? 3 : 8, 0.8D, 0.6D, 0.8D, 0.12D);
        }
    }

    private static void burst(ServerLevel level, String particle, double x, double y, double z,
                               int count, double dx, double dy, double dz, double speed) {
        SimpleParticleType type = AnomalyParticles.get(particle);
        if (type != null) {
            level.sendParticles(type, x, y, z, count, dx, dy, dz, speed);
        }
    }

    private static SoundEvent sound(String name) {
        return AnomalySounds.get(name);
    }
}
