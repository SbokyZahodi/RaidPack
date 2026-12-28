package com.raidpack.extraction.granit;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.RankedNpcEquipment;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.behavior.NpcBrain;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.ai.mutant.UndergroundMutantDirector;
import com.raidpack.ai.mutant.UndergroundMutantRules;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.EventAnomalyFields;
import com.raidpack.content.structures.PsyEmitterBlock;
import com.raidpack.content.structures.SecurityVaultDoorBlock;
import com.raidpack.infection.InfectionDose;
import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.region.ZoneRegion;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.world.RaidEncounterChunks;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * Dynamic encounter director for the Granit underground raid instance.
 *
 * <p>Re-rolls every fresh entry so no two runs play identically:
 * <ul>
 *   <li>Zombified garrison squads ({@link Faction#ZOMBIFIED}) scaling from light/medium to heavy veteran armor;</li>
 *   <li>Strictly subterranean mutants (tushkans, snorks, bloodsuckers, plus rare Level III chimera/pseudogigant; no dogs);</li>
 *   <li>Randomized active subsets of shootable {@link PsyEmitterBlock} relays per level;</li>
 *   <li>Dense static anomalies via {@link EventAnomalyFields} (zero roaming predators);</li>
 *   <li>Tiered 3-level dungeon loot + guaranteed Emergency Data Carrier on Level III.</li>
 * </ul></p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GranitDungeonDirector {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String ENTITY_TAG = "project_y_granit_dungeon_mob";
    private static final String SESSION_KEY = "py_gd_session";
    private static final String FLOOR_KEY = "py_gd_floor";
    private static final String SQUAD_RANK_KEY = "project_y_squad_rank";
    private static final String ANOMALY_OWNER = "granit_dungeon";
    private static final double MIN_ANOMALY_SPACING_SQR = 4.0D * 4.0D;
    private static final double MIN_MOB_ANOMALY_SPACING_SQR = 3.5D * 3.5D;
    /** Player Y threshold at which Level II mobs wake while descending the L1->L2 freight-lift shaft. */
    public static final double LEVEL2_WAKE_Y = 40.5D;
    /** Player Y threshold at which Level III mobs wake while descending the L2->L3 cable-drift (below L2 sunken floor Y=26). */
    public static final double LEVEL3_WAKE_Y = 20.5D;

    private static volatile RunState activeRun;

    private static final class RunState {
        final UUID session = UUID.randomUUID();
        final Set<UUID> entityIds = new HashSet<>();
        final Map<String, Float> activeEmitterHp = new HashMap<>();
        final Map<Integer, List<GranitDungeonLayout.SpawnSlot>> plannedZombified = new HashMap<>();
        final Map<Integer, List<GranitDungeonLayout.SpawnSlot>> plannedMutants = new HashMap<>();
        final Map<Integer, List<GranitDungeonLayout.SpawnSlot>> plannedApex = new HashMap<>();
        final Map<Integer, List<BlockPos>> activeAnomaliesByLevel = new HashMap<>();
        final Set<Integer> spawnedLevels = new HashSet<>();
        int spawnedZombified;
        int spawnedMutants;
        int spawnedAnomalies;
        int filledCrates;
    }

    static {
        PsyEmitterBlock.setDamageHandler(GranitDungeonDirector::handleEmitterHit);
    }

    private GranitDungeonDirector() { }

    /** Ensures static damage handler registration runs at mod startup. */
    public static void bootstrap() {
        PsyEmitterBlock.setDamageHandler(GranitDungeonDirector::handleEmitterHit);
    }

    /** Rebuilds the entire Granit instance encounter state for a fresh 30-minute run. */
    public static void startFreshRun(ServerLevel level) {
        cleanup(level);
        RunState run = new RunState();
        activeRun = run;
        // Ensure gunshots and buddy deaths propagate to dungeon zombified even in standalone test runs.
        com.raidpack.ai.awareness.CombatAwareness.bindStandalone(level);

        RaidEncounterChunks chunks = new RaidEncounterChunks(level);
        try {
            // Load the ~10x10 chunk footprint of the v4 dungeon (X -5924..-5814, Z 1756..1868) so spawns & block states apply cleanly.
            chunks.load(-5869, 1812, 80);

            // 1. Purge any stray mobs or corpses left inside dungeon bounds.
            purgeStrayEntities(level);

            // 2. Re-seal Level III->I one-way return shortcut door.
            SecurityVaultDoorBlock.resealSite(level, GranitDungeonLayout.SHORTCUT_DOOR_POS);

            // 3. Roll active psi-emitter relays (L1: 2-3, L2: 2-3, L3: 3-4) and update block states.
            rollEmitters(level, run);

            // 4. Plan subterranean mutants first, then place static anomalies cleanly around them.
            planAllFloorsMutants(level.random, run);

            // 5. Populate dense static anomalies strictly outside safe pockets, staircases and mutant slots.
            spawnStaticAnomalies(level, run);

            // 6. Dynamically flood-fill walkable floor tiles on each level and pick randomized zombified
            //    horde positions (avoiding active anomalies, mutants & emitter pedestals so 0 spawns are lost).
            planAllFloorsZombified(level, run);

            // 7. Spawn Level I garrison & mutants immediately; Levels II & III materialize lazily on descent
            //    (plus any floor a player is already standing on, e.g. during /raidpack granit reroll).
            spawnFloorMobs(level, run, 1);
            ensureFloorMobsForPlayers(level, run);

            // 8. Refill tiered crates (capped per floor) & guaranteed Level III Report safe.
            run.filledCrates = GranitDungeonLoot.refillDungeon(level);
        } finally {
            chunks.close();
        }

        LOGGER.info("[GranitDungeon] fresh run {} ready: zombified={}, mutants={}, emitters={}, anomalies={}, crates={}",
                run.session, run.spawnedZombified, run.spawnedMutants,
                run.activeEmitterHp.size(), run.spawnedAnomalies, run.filledCrates);
    }

    /** Cleans up all dungeon mobs and temporary static anomalies when nobody remains inside. */
    public static void cleanup(ServerLevel level) {
        RunState prev = activeRun;
        activeRun = null;
        com.raidpack.ai.awareness.CombatAwareness.unbindStandalone();
        if (level != null) {
            if (prev != null) {
                for (UUID id : prev.entityIds) {
                    Entity entity = level.getEntity(id);
                    if (entity != null) entity.discard();
                }
            }
            purgeStrayEntities(level);
            EventAnomalyFields.remove(level, ANOMALY_OWNER);
        }
    }

    /** Hook invoked from {@link com.raidpack.anomalies.AnomalyManager} on every 4-tick scan (Bio zones). */
    public static void collectExposures(ServerLevel level,
                                        Map<UUID, EnumMap<InfectionType, InfectionDose>> exposures) {
        if (level == null || !level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            if (!GranitDungeonLayout.isInsideDungeon(x, y, z)) continue;

            InfectionDose bio = GranitDungeonLayout.bioDoseAt(x, y, z);
            if (bio != null) {
                exposures.computeIfAbsent(player.getUUID(), ignored -> new EnumMap<>(InfectionType.class))
                        .merge(InfectionType.BIO, bio, InfectionDose::merge);
            }
        }
    }

    /**
     * Per-tick floor-wide psi grid application (runs at HIGH priority before {@link AnomalyManager}'s
     * passive recovery tick so continuous exposure never slips a spurious recovery tick), lazy floor
     * mob wake-up, and periodic directional audio cues from active emitters so players can hunt them by ear.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER
                || !(event.level instanceof ServerLevel level)
                || !level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            return;
        }
        RunState run = activeRun;
        if (run == null) {
            return;
        }
        applyFloorPsi(level, run);
        long gameTime = level.getGameTime();
        if (gameTime % 20L == 0L && run.spawnedLevels.size() < 3) {
            ensureFloorMobsForPlayers(level, run);
        }
        if (run.activeEmitterHp.isEmpty() || gameTime % 40L != 0L) {
            return;
        }
        boolean anyInside = false;
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && GranitDungeonLayout.isInsideDungeon(p.blockPosition())) {
                anyInside = true;
                break;
            }
        }
        if (!anyInside) return;

        for (GranitDungeonLayout.EmitterNest nest : GranitDungeonLayout.EMITTER_NESTS) {
            if (!run.activeEmitterHp.containsKey(nest.id())) continue;
            BlockPos pos = nest.pos();
            if (!level.isLoaded(pos)) continue;
            level.playSound(null, pos, ExampleMod.CONTAMINATION_PSI.get(),
                    SoundSource.BLOCKS, 0.75F, 0.90F + level.random.nextFloat() * 0.20F);
            level.playSound(null, pos, SoundEvents.BEACON_AMBIENT,
                    SoundSource.BLOCKS, 0.65F, 1.35F + level.random.nextFloat() * 0.15F);
        }
    }

    private static void applyFloorPsi(ServerLevel level, RunState run) {
        Set<String> aliveEmitters = run.activeEmitterHp.keySet();
        if (aliveEmitters.isEmpty()) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || GranitDungeonInstance.isTransitioning(player)) {
                continue;
            }
            GranitDungeonLayout.PsiExposure exposure = GranitDungeonLayout.psiExposureAt(
                    player.getX(), player.getY(), player.getZ(), aliveEmitters);
            if (exposure != null) {
                PlayerInfections.addPerSecond(player, InfectionType.PSI,
                        exposure.ratePerSecond(), exposure.tier());
            }
        }
    }

    private static boolean handleEmitterHit(ServerLevel level, BlockPos pos, ServerPlayer shooter, float damage) {
        // Only player gunfire / melee may damage psi-emitters; stray NPC rounds must never trigger destruction.
        if (shooter == null) {
            return false;
        }
        GranitDungeonLayout.EmitterNest nest = GranitDungeonLayout.emitterAt(pos);
        RunState run = activeRun;
        if (nest == null || run == null) {
            return true;
        }
        Float currentHp = run.activeEmitterHp.get(nest.id());
        if (currentHp == null) {
            return true;
        }
        float nextHp = currentHp - damage;
        if (nextHp > 0.0F) {
            run.activeEmitterHp.put(nest.id(), nextHp);
            return false;
        }
        run.activeEmitterHp.remove(nest.id());
        // World VFX/SFX (sparks, flash, glass break, coil shutdown) and immediate Psi HUD reversal
        // convey destruction diegetically; no action-bar counter is shown. When the final emitter on
        // this floor shatters, broadcast a deep resonant grid-collapse cue to players on that floor.
        if (GranitDungeonLayout.aliveEmittersOnLevel(nest.level(), run.activeEmitterHp.keySet()) == 0) {
            playFloorGridShutdownCue(level, nest.level());
        }
        return true;
    }

    private static void playFloorGridShutdownCue(ServerLevel level, int clearedFloor) {
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (!GranitDungeonLayout.isInsideDungeon(player.getX(), player.getY(), player.getZ())) continue;
            int playerFloor = GranitDungeonLayout.psiLevelAt(player.getX(), player.getY(), player.getZ());
            if (playerFloor == clearedFloor || GranitDungeonLayout.levelOfY(player.blockPosition().getY()) == clearedFloor) {
                level.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE,
                        SoundSource.AMBIENT, 1.05F, 0.48F);
            }
        }
    }

    public static String diagnosticSummary() {
        RunState run = activeRun;
        if (run == null) return "inactive";
        Set<String> alive = run.activeEmitterHp.keySet();
        return String.format("emitters L1=%d L2=%d L3=%d | floors=%s zomb=%d mut=%d anom=%d crates=%d",
                GranitDungeonLayout.aliveEmittersOnLevel(1, alive),
                GranitDungeonLayout.aliveEmittersOnLevel(2, alive),
                GranitDungeonLayout.aliveEmittersOnLevel(3, alive),
                run.spawnedLevels, run.spawnedZombified, run.spawnedMutants, run.spawnedAnomalies, run.filledCrates);
    }

    private static void rollEmitters(ServerLevel level, RunState run) {
        RandomSource random = level.random;
        for (int lvl = 1; lvl <= 3; lvl++) {
            final int targetLevel = lvl;
            List<GranitDungeonLayout.EmitterNest> pool = new ArrayList<>(
                    GranitDungeonLayout.EMITTER_NESTS.stream().filter(n -> n.level() == targetLevel).toList());
            shuffle(pool, random);
            int activeCount = switch (lvl) {
                case 1 -> GranitDungeonLayout.EMITTERS_MIN_L1
                        + random.nextInt(GranitDungeonLayout.EMITTERS_MAX_L1 - GranitDungeonLayout.EMITTERS_MIN_L1 + 1); // 2-3
                case 2 -> GranitDungeonLayout.EMITTERS_MIN_L2
                        + random.nextInt(GranitDungeonLayout.EMITTERS_MAX_L2 - GranitDungeonLayout.EMITTERS_MIN_L2 + 1); // 2-3
                default -> GranitDungeonLayout.EMITTERS_MIN_L3
                        + random.nextInt(GranitDungeonLayout.EMITTERS_MAX_L3 - GranitDungeonLayout.EMITTERS_MIN_L3 + 1); // 3-4
            };
            activeCount = Math.min(activeCount, pool.size());
            for (int i = 0; i < pool.size(); i++) {
                GranitDungeonLayout.EmitterNest nest = pool.get(i);
                boolean on = i < activeCount;
                if (on) {
                    run.activeEmitterHp.put(nest.id(), GranitDungeonLayout.EMITTER_MAX_HP);
                }
                PsyEmitterBlock.setActive(level, nest.pos(), on);
            }
        }
    }

    /** Pre-selects randomized mutant spawn slots for all 3 floors without instantiating entities yet. */
    private static void planAllFloorsMutants(RandomSource random, RunState run) {
        for (int lvl = 1; lvl <= 3; lvl++) {
            final int targetLevel = lvl;
            List<GranitDungeonLayout.SpawnSlot> mRegular = new ArrayList<>();
            List<GranitDungeonLayout.SpawnSlot> mApex = new ArrayList<>();
            for (GranitDungeonLayout.SpawnSlot slot : GranitDungeonLayout.MUTANT_SLOTS) {
                if (slot.level() != targetLevel) continue;
                if ("apex".equals(slot.role())) {
                    mApex.add(slot);
                } else {
                    mRegular.add(slot);
                }
            }
            shuffle(mRegular, random);
            int mCount = switch (lvl) {
                case 1 -> 3 + random.nextInt(2); // 3-4 of 4 slots
                case 2 -> 4 + random.nextInt(3); // 4-6 of 6 slots
                default -> 4 + random.nextInt(2); // 4-5 of 5 slots
            };
            mCount = Math.min(mCount, mRegular.size());
            run.plannedMutants.put(lvl, List.copyOf(mRegular.subList(0, mCount)));

            List<GranitDungeonLayout.SpawnSlot> chosenApex = new ArrayList<>();
            for (GranitDungeonLayout.SpawnSlot apex : mApex) {
                if (random.nextDouble() <= 0.45D) {
                    chosenApex.add(apex);
                }
            }
            run.plannedApex.put(lvl, List.copyOf(chosenApex));
        }
    }

    /**
     * Plans randomized zombified horde positions across all 3 levels by BFS flood-filling real
     * 3x3-clear floor tiles from each floor's verified seed slots, guaranteeing genuine run-to-run
     * variety across rooms and corridors while steering clear of active anomalies and mutants.
     */
    private static void planAllFloorsZombified(ServerLevel level, RunState run) {
        RandomSource random = level.random;
        for (int lvl = 1; lvl <= 3; lvl++) {
            final int targetLevel = lvl;
            int targetCount = switch (lvl) {
                case 1 -> GranitDungeonLayout.ZOMBIFIED_MIN_L1
                        + random.nextInt(GranitDungeonLayout.ZOMBIFIED_MAX_L1 - GranitDungeonLayout.ZOMBIFIED_MIN_L1 + 1);
                case 2 -> GranitDungeonLayout.ZOMBIFIED_MIN_L2
                        + random.nextInt(GranitDungeonLayout.ZOMBIFIED_MAX_L2 - GranitDungeonLayout.ZOMBIFIED_MIN_L2 + 1);
                default -> GranitDungeonLayout.ZOMBIFIED_MIN_L3
                        + random.nextInt(GranitDungeonLayout.ZOMBIFIED_MAX_L3 - GranitDungeonLayout.ZOMBIFIED_MIN_L3 + 1);
            };

            List<BlockPos> anomalies = run.activeAnomaliesByLevel.getOrDefault(lvl, List.of());
            List<BlockPos> mutants = new ArrayList<>();
            for (GranitDungeonLayout.SpawnSlot s : run.plannedMutants.getOrDefault(lvl, List.of())) {
                mutants.add(s.pos());
            }
            for (GranitDungeonLayout.SpawnSlot s : run.plannedApex.getOrDefault(lvl, List.of())) {
                mutants.add(s.pos());
            }
            List<BlockPos> emitters = GranitDungeonLayout.EMITTER_NESTS.stream()
                    .filter(e -> e.level() == targetLevel)
                    .map(GranitDungeonLayout.EmitterNest::pos)
                    .toList();

            List<BlockPos> candidates = discoverWalkableZombifiedCandidates(level, lvl);
            List<BlockPos> fallbackSeeds = GranitDungeonLayout.ZOMBIFIED_SLOTS.stream()
                    .filter(s -> s.level() == targetLevel)
                    .map(GranitDungeonLayout.SpawnSlot::pos)
                    .toList();

            List<GranitDungeonLayout.SpawnSlot> chosen = GranitDungeonLayout.pickRandomZombifiedSpots(
                    lvl, candidates, fallbackSeeds, anomalies, mutants, emitters, targetCount,
                    new java.util.Random(random.nextLong()));
            run.plannedZombified.put(lvl, chosen);
        }
    }

    /**
     * Multi-source horizontal BFS from verified floor anchors across the loaded dungeon chunks.
     * Collects every genuinely reachable 3x3-clear floor tile on {@code floor} so zombified never
     * spawn inside sealed voids, glass enclosures, stairs, entry airlocks or tiny safe booths.
     */
    private static List<BlockPos> discoverWalkableZombifiedCandidates(ServerLevel level, int floor) {
        GranitDungeonLayout.Box3D bounds = boundsForLevel(floor);
        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        for (GranitDungeonLayout.SpawnSlot seed : GranitDungeonLayout.ZOMBIFIED_SLOTS) {
            if (seed.level() != floor) continue;
            BlockPos p = seed.pos();
            if (isWalkableFloorCell(level, p) && visited.add(p)) {
                queue.add(p);
            }
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            for (int[] d : dirs) {
                BlockPos next = cur.offset(d[0], 0, d[1]);
                if (!bounds.contains(next) || visited.contains(next)) continue;
                if (isWalkableFloorCell(level, next)) {
                    visited.add(next);
                    queue.add(next);
                }
            }
        }
        List<BlockPos> clear = new ArrayList<>();
        for (BlockPos p : visited) {
            if (GranitDungeonLayout.isZombifiedSpawnAllowed(floor, p) && is3x3ClearFloor(level, p)) {
                clear.add(p);
            }
        }
        return clear;
    }

    private static boolean isSolidFullFloor(ServerLevel level, BlockPos floorPos) {
        BlockState state = level.getBlockState(floorPos);
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof StairBlock
                || state.getBlock() instanceof SlabBlock
                || state.getBlock() instanceof DoorBlock
                || state.getBlock() instanceof TrapDoorBlock) {
            return false;
        }
        return state.isCollisionShapeFullBlock(level, floorPos);
    }

    private static boolean isOpenAirCell(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean isWalkableFloorCell(ServerLevel level, BlockPos pos) {
        return isSolidFullFloor(level, pos.below())
                && isOpenAirCell(level, pos)
                && isOpenAirCell(level, pos.above());
    }

    private static boolean is3x3ClearFloor(ServerLevel level, BlockPos center) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos p = center.offset(dx, 0, dz);
                if (!isWalkableFloorCell(level, p)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Materializes Level II / III encounters lazily as any player descends the stair shafts. */
    private static void ensureFloorMobsForPlayers(ServerLevel level, RunState run) {
        boolean wantL2 = false;
        boolean wantL3 = false;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (!GranitDungeonLayout.isInsideDungeon(player.getX(), player.getY(), player.getZ())) continue;
            double y = player.getY();
            if (y <= LEVEL2_WAKE_Y) wantL2 = true;
            if (y <= LEVEL3_WAKE_Y) wantL3 = true;
        }
        if ((wantL2 && !run.spawnedLevels.contains(2)) || (wantL3 && !run.spawnedLevels.contains(3))) {
            RaidEncounterChunks chunks = new RaidEncounterChunks(level);
            try {
                chunks.load(-5869, 1812, 80);
                if (wantL2 && !run.spawnedLevels.contains(2)) {
                    spawnFloorMobs(level, run, 2);
                }
                if (wantL3 && !run.spawnedLevels.contains(3)) {
                    spawnFloorMobs(level, run, 3);
                }
            } finally {
                chunks.close();
            }
        }
    }

    private static void spawnFloorMobs(ServerLevel level, RunState run, int floor) {
        if (!run.spawnedLevels.add(floor)) {
            return;
        }
        RandomSource random = level.random;
        List<BlockPos> floorAnomalies = run.activeAnomaliesByLevel.getOrDefault(floor, List.of());

        for (GranitDungeonLayout.SpawnSlot slot : run.plannedZombified.getOrDefault(floor, List.of())) {
            if (isNearAny(slot.pos(), floorAnomalies, MIN_MOB_ANOMALY_SPACING_SQR)) continue;
            AutoGunOperator mob = createZombified(level, slot, run.session);
            if (mob != null && level.addFreshEntity(mob)) {
                run.entityIds.add(mob.getUUID());
                run.spawnedZombified++;
            }
        }
        for (GranitDungeonLayout.SpawnSlot slot : run.plannedMutants.getOrDefault(floor, List.of())) {
            if (isNearAny(slot.pos(), floorAnomalies, MIN_MOB_ANOMALY_SPACING_SQR)) continue;
            if ("tushkan_pack".equals(slot.role())) {
                int packSize = 3 + random.nextInt(3);
                for (int n = 0; n < packSize; n++) {
                    BlockPos spawnPos = pickClearTushkanPos(level, slot.pos(), floorAnomalies, random);
                    spawnSingleMutant(level, "tushkan", spawnPos, boundsForLevel(floor), run);
                }
            } else {
                spawnSingleMutant(level, slot.role(), slot.pos(), boundsForLevel(floor), run);
            }
        }
        for (GranitDungeonLayout.SpawnSlot apex : run.plannedApex.getOrDefault(floor, List.of())) {
            if (isNearAny(apex.pos(), floorAnomalies, MIN_MOB_ANOMALY_SPACING_SQR)) continue;
            String kind = random.nextBoolean() ? "chimera" : "pseudogigant";
            spawnSingleMutant(level, kind, apex.pos(), boundsForLevel(floor), run);
        }
        LOGGER.info("[GranitDungeon] activated floor {} encounters (total zomb={}, mut={})",
                floor, run.spawnedZombified, run.spawnedMutants);
    }

    /** Resolves canonical {@link SquadRank} for a Granit zombified garrison slot. */
    public static SquadRank rankForZombified(GranitDungeonLayout.SpawnSlot slot) {
        if (slot == null) return SquadRank.NOVICE;
        return switch (slot.role()) {
            case "heavy" -> slot.level() >= 3 ? SquadRank.MASTER : SquadRank.VETERAN;
            case "medium" -> SquadRank.SKILLED;
            default -> SquadRank.NOVICE;
        };
    }

    private static AutoGunOperator createZombified(ServerLevel level, GranitDungeonLayout.SpawnSlot slot, UUID session) {
        RandomSource random = level.random;
        SquadRank rank = rankForZombified(slot);
        String templateId = rank.templateId();
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(templateId, Faction.ZOMBIFIED));
        if (npc == null || npc.getTemplate() == null) {
            return null;
        }
        BlockPos pos = slot.pos();
        npc.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
        TaczSimulationAdapter.applyRaidHealth(npc);
        RankedNpcEquipment.equip(npc, rank, Faction.ZOMBIFIED, level);
        FactionMembership.assign(npc, Faction.ZOMBIFIED);
        TaczSimulationAdapter.applyFactionMovement(npc, Faction.ZOMBIFIED);

        CompoundTag data = npc.getPersistentData();
        data.putString(NpcNames.RANK_KEY, rank.name());
        data.putString(SQUAD_RANK_KEY, rank.name());
        data.putString("project_y_squad_id", "granit_" + session + "_l" + slot.level());
        data.putInt(FLOOR_KEY, slot.level());
        data.putUUID(SESSION_KEY, session);
        data.put(NpcSupplies.KEY, NpcSupplies.prepare(npc, templateId, Faction.ZOMBIFIED, level));

        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot eq : EquipmentSlot.values()) {
            npc.setDropChance(eq, 0.0F);
        }
        npc.setCustomName(Component.literal(Faction.ZOMBIFIED.memberTitle() + " (" + rank.title() + ")"));
        npc.setCustomNameVisible(false);
        TaczSimulationAdapter.configureMovement(npc);
        npc.restrictTo(pos, 18);
        installDungeonShamble(npc, slot.level());
        npc.addTag(ENTITY_TAG);
        return npc;
    }

    /**
     * Re-attaches slow aimless dungeon shambling after {@link TaczSimulationAdapter#configureMovement}
     * strips vanilla stroll goals. Keeps zombified drifting organically through rooms on their floor
     * instead of standing like statues on fixed spawn coordinates, while avoiding anomalies & airlocks.
     */
    private static void installDungeonShamble(Mob mob, int floor) {
        if (!(mob instanceof PathfinderMob pathfinder)) return;
        boolean already = pathfinder.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof DungeonShambleGoal);
        if (!already) {
            pathfinder.goalSelector.addGoal(6, new DungeonShambleGoal(pathfinder, floor));
        }
    }

    private static final class DungeonShambleGoal extends WaterAvoidingRandomStrollGoal {
        private final int floor;

        DungeonShambleGoal(PathfinderMob mob, int floor) {
            super(mob, 0.72D);
            this.floor = floor;
            this.setInterval(35);
        }

        @Override
        public boolean canUse() {
            if (mob.getTarget() != null
                    || !NpcBrain.allowsPatrol(mob)
                    || CombatAwareness.isInvestigating(mob)
                    || CombatAwareness.isAlert(mob)) {
                return false;
            }
            return super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return mob.getTarget() == null
                    && NpcBrain.allowsPatrol(mob)
                    && !CombatAwareness.isInvestigating(mob)
                    && !CombatAwareness.isAlert(mob)
                    && super.canContinueToUse();
        }

        @Override
        protected Vec3 getPosition() {
            for (int attempt = 0; attempt < 6; attempt++) {
                Vec3 candidate = super.getPosition();
                if (candidate == null) return null;
                BlockPos targetPos = BlockPos.containing(candidate);
                if (!GranitDungeonLayout.isZombifiedSpawnAllowed(floor, targetPos)) continue;
                if (mob.level() instanceof ServerLevel sl
                        && AnomalyManager.insideAnomalyZone(sl, targetPos, 1)) {
                    continue;
                }
                return candidate;
            }
            return null;
        }
    }

    private static BlockPos pickClearTushkanPos(ServerLevel level, BlockPos base,
                                                List<BlockPos> floorAnomalies, RandomSource random) {
        for (int attempt = 0; attempt < 8; attempt++) {
            BlockPos candidate = base.offset(random.nextInt(3) - 1, 0, random.nextInt(3) - 1);
            if (level.getBlockState(candidate).isAir()
                    && !level.getBlockState(candidate.below()).isAir()
                    && !isNearAny(candidate, floorAnomalies, 3.0D * 3.0D)) {
                return candidate;
            }
        }
        return base;
    }

    private static boolean isNearAny(BlockPos pos, List<BlockPos> others, double minDistSqr) {
        for (BlockPos other : others) {
            double dx = pos.getX() - other.getX();
            double dz = pos.getZ() - other.getZ();
            if (dx * dx + dz * dz < minDistSqr) {
                return true;
            }
        }
        return false;
    }

    private static void spawnSingleMutant(ServerLevel level, String kindId, BlockPos pos,
                                          GranitDungeonLayout.Box3D floorBounds, RunState run) {
        MutantContent.Kind kind = MutantContent.KINDS.stream()
                .filter(k -> k.id().equals(kindId))
                .findFirst().orElse(null);
        if (kind == null) return;
        MutantEntity mob = kind.type().get().create(level);
        if (mob == null) return;
        mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, level.random.nextFloat() * 360.0F, 0.0F);
        mob.setPersistenceRequired();
        mob.restrictTo(pos, 14);
        TaczSimulationAdapter.configureMovement(mob);
        mob.addTag(ENTITY_TAG);
        // Bind underground 3D floor territory via BOUNDED_TAG (NOT UndergroundMutantDirector.TAG),
        // so NII Agroprom's session guard never discards Granit dungeon mutants on EntityJoinLevelEvent.
        UndergroundMutantDirector.bindTerritory(mob, new UndergroundMutantRules.Bounds(
                floorBounds.minX(), floorBounds.maxX(),
                floorBounds.minY(), floorBounds.maxY(),
                floorBounds.minZ(), floorBounds.maxZ()), pos);
        mob.getPersistentData().putUUID(SESSION_KEY, run.session);
        mob.setCustomName(Component.translatable(mob.getType().getDescriptionId()));
        mob.setCustomNameVisible(false);

        if (level.addFreshEntity(mob)) {
            run.entityIds.add(mob.getUUID());
            run.spawnedMutants++;
        }
    }

    private static void spawnStaticAnomalies(ServerLevel level, RunState run) {
        RandomSource random = level.random;
        String dim = level.dimension().location().toString();
        List<AnomalyInstance> fields = new ArrayList<>();
        for (int lvl = 1; lvl <= 3; lvl++) {
            final int targetLevel = lvl;
            List<GranitDungeonLayout.AnomalySlot> pool = new ArrayList<>(
                    GranitDungeonLayout.STATIC_ANOMALY_SLOTS.stream().filter(s -> s.level() == targetLevel).toList());
            shuffle(pool, random);
            int targetCount = switch (lvl) {
                case 1 -> 7 + random.nextInt(3); // 7-9
                case 2 -> 10 + random.nextInt(4); // 10-13
                default -> 12 + random.nextInt(4); // 12-15
            };
            targetCount = Math.min(targetCount, pool.size());
            InfectionTier tier = switch (lvl) {
                case 1 -> InfectionTier.TIER_1;
                case 2 -> InfectionTier.TIER_2;
                default -> InfectionTier.TIER_3;
            };
            List<BlockPos> reservedMobs = new ArrayList<>();
            for (GranitDungeonLayout.SpawnSlot s : run.plannedMutants.getOrDefault(lvl, List.of())) {
                reservedMobs.add(s.pos());
            }
            for (GranitDungeonLayout.SpawnSlot s : run.plannedApex.getOrDefault(lvl, List.of())) {
                reservedMobs.add(s.pos());
            }
            List<BlockPos> chosenOnLevel = new ArrayList<>(targetCount);
            for (GranitDungeonLayout.AnomalySlot slot : pool) {
                if (chosenOnLevel.size() >= targetCount) break;
                BlockPos p = slot.pos();
                if (isNearAny(p, chosenOnLevel, MIN_ANOMALY_SPACING_SQR)
                        || isNearAny(p, reservedMobs, MIN_MOB_ANOMALY_SPACING_SQR)) {
                    continue;
                }
                String typeId = slot.allowedTypes().get(random.nextInt(slot.allowedTypes().size()));
                AnomalyType type = AnomalyType.fromId(typeId);
                if (type == null) {
                    LOGGER.warn("[GranitDungeon] ignoring unknown anomaly type '{}' at slot {}", typeId, slot.id());
                    continue;
                }
                chosenOnLevel.add(p);
                ZoneRegion region = new ZoneRegion(
                        "granit_" + slot.id(),
                        "anomaly_" + type.id(),
                        dim,
                        new BlockPos(p.getX() - 1, p.getY(), p.getZ() - 1),
                        new BlockPos(p.getX() + 1, p.getY() + 1, p.getZ() + 1)
                );
                fields.add(new AnomalyInstance(region, type, tier));
            }
            run.activeAnomaliesByLevel.put(lvl, List.copyOf(chosenOnLevel));
        }
        run.spawnedAnomalies = fields.size();
        EventAnomalyFields.put(level, ANOMALY_OWNER, fields);
    }

    private static void purgeStrayEntities(ServerLevel level) {
        GranitDungeonLayout.Box3D b = GranitDungeonLayout.DUNGEON_BOUNDS;
        AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0D, b.maxY() + 1.0D, b.maxZ() + 1.0D);
        for (Entity entity : level.getEntities((Entity) null, box, e -> !(e instanceof ServerPlayer))) {
            if (entity.getTags().contains(ENTITY_TAG)
                    || entity instanceof MutantEntity
                    || entity instanceof AutoGunOperator
                    || entity instanceof CorpseEntity) {
                entity.discard();
            }
        }
    }

    private static GranitDungeonLayout.Box3D boundsForLevel(int level) {
        return switch (level) {
            case 1 -> GranitDungeonLayout.LEVEL1_BOUNDS;
            case 2 -> GranitDungeonLayout.LEVEL2_BOUNDS;
            default -> GranitDungeonLayout.LEVEL3_BOUNDS;
        };
    }

    private static <T> void shuffle(List<T> list, RandomSource random) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            Collections.swap(list, i, j);
        }
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (!entity.getTags().contains(ENTITY_TAG)) return;
        RunState run = activeRun;
        CompoundTag data = entity.getPersistentData();
        if (run == null || !data.hasUUID(SESSION_KEY) || !run.session.equals(data.getUUID(SESSION_KEY))) {
            entity.discard();
            event.setCanceled(true);
            return;
        }
        if (entity instanceof Mob mob) {
            TaczSimulationAdapter.configureMovement(mob);
            if (mob instanceof AutoGunOperator) {
                int floor = data.contains(FLOOR_KEY)
                        ? data.getInt(FLOOR_KEY)
                        : GranitDungeonLayout.levelOfY(mob.blockPosition().getY());
                installDungeonShamble(mob, floor);
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        activeRun = null;
    }
}
