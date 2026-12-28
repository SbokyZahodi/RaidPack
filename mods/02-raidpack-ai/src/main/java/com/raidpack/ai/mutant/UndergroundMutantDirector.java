package com.raidpack.ai.mutant;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.world.RaidEncounterChunks;
import com.raidpack.world.RaidLocations;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Raid-scoped director that populates underground laboratories with contained
 * snorks and bloodsuckers. Every spawned mutant is bound to an explicit 3D
 * underground territory box so surface gunfights and stairs never draw them
 * out onto the surface, and all spawned mutants are cleaned up when the raid ends.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class UndergroundMutantDirector {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Session-ownership tag for NII Agroprom underground lab mutants managed by this director. */
    public static final String TAG = "project_y_underground_mutant";
    /**
     * Reusable underground-containment capability tag for mutants owned by other subterranean
     * directors (e.g. Granit underground instance). Grants 3D floor-box containment, floor-isolated
     * noise hearing and underground anomaly-zone pathing without tying lifecycle to NII's session.
     */
    public static final String BOUNDED_TAG = "project_y_underground_bounded";
    private static final String SESSION_KEY = "py_ug_session";
    private static final String MIN_X_KEY = "py_ug_min_x";
    private static final String MAX_X_KEY = "py_ug_max_x";
    private static final String MIN_Y_KEY = "py_ug_min_y";
    private static final String MAX_Y_KEY = "py_ug_max_y";
    private static final String MIN_Z_KEY = "py_ug_min_z";
    private static final String MAX_Z_KEY = "py_ug_max_z";
    private static final String HOME_X_KEY = "py_ug_home_x";
    private static final String HOME_Y_KEY = "py_ug_home_y";
    private static final String HOME_Z_KEY = "py_ug_home_z";

    /** Upper tier of NII Agroprom underground lab (strictly below north entrance top stairs). */
    public static final UndergroundMutantRules.Bounds NII_UPPER_BOUNDS =
            new UndergroundMutantRules.Bounds(-5193, -5145, 60, 65, 2327, 2378);
    /** Lower tier of NII Agroprom underground lab (strictly below all 4 surface shafts). */
    public static final UndergroundMutantRules.Bounds NII_LOWER_BOUNDS =
            new UndergroundMutantRules.Bounds(-5315, -5155, 48, 55, 2392, 2604);

    public record SpawnSpec(String kindId, BlockPos pos, UndergroundMutantRules.Bounds bounds) { }

    /** Verified open-floor spawn points inside NII Agroprom underground lab, away from anomalies. */
    private static final List<SpawnSpec> AGROPROM_LAB_SPAWNS = List.of(
            // Upper tier: 2 snorks patrolling the ring hall & pump room
            new SpawnSpec("snork", new BlockPos(-5175, 62, 2356), NII_UPPER_BOUNDS),
            new SpawnSpec("snork", new BlockPos(-5163, 62, 2348), NII_UPPER_BOUNDS),
            // Lower tier: 4 snorks + 2 bloodsuckers across substation, containment hall, storage, tunnel, quarantine & KPP
            new SpawnSpec("snork", new BlockPos(-5278, 49, 2416), NII_LOWER_BOUNDS),
            new SpawnSpec("krovosos", new BlockPos(-5285, 49, 2450), NII_LOWER_BOUNDS),
            new SpawnSpec("snork", new BlockPos(-5290, 49, 2475), NII_LOWER_BOUNDS),
            new SpawnSpec("snork", new BlockPos(-5228, 49, 2467), NII_LOWER_BOUNDS),
            new SpawnSpec("snork", new BlockPos(-5279, 49, 2536), NII_LOWER_BOUNDS),
            new SpawnSpec("krovosos", new BlockPos(-5255, 49, 2585), NII_LOWER_BOUNDS)
    );

    private static UndergroundMutantDirector current;

    private final ServerLevel level;
    private final UUID session = UUID.randomUUID();
    private final Set<UUID> entityIds = new HashSet<>();
    private final RaidEncounterChunks chunks;

    private UndergroundMutantDirector(ServerLevel level) {
        this.level = level;
        this.chunks = new RaidEncounterChunks(level);
    }

    public static boolean isUnderground(MutantEntity mutant) {
        return mutant != null && (mutant.getTags().contains(TAG) || mutant.getTags().contains(BOUNDED_TAG));
    }

    /**
     * Binds an externally managed subterranean mutant (e.g. Granit dungeon) to an explicit 3D
     * territory box without claiming NII session ownership via {@link #TAG}.
     */
    public static void bindTerritory(MutantEntity mob, UndergroundMutantRules.Bounds bounds, BlockPos home) {
        if (mob == null || bounds == null || home == null) {
            return;
        }
        mob.addTag(BOUNDED_TAG);
        writeTerritory(mob.getPersistentData(), bounds, home);
    }

    private static void writeTerritory(CompoundTag data, UndergroundMutantRules.Bounds bounds, BlockPos home) {
        data.putInt(MIN_X_KEY, bounds.minX());
        data.putInt(MAX_X_KEY, bounds.maxX());
        data.putInt(MIN_Y_KEY, bounds.minY());
        data.putInt(MAX_Y_KEY, bounds.maxY());
        data.putInt(MIN_Z_KEY, bounds.minZ());
        data.putInt(MAX_Z_KEY, bounds.maxZ());
        data.putInt(HOME_X_KEY, home.getX());
        data.putInt(HOME_Y_KEY, home.getY());
        data.putInt(HOME_Z_KEY, home.getZ());
    }

    public static UndergroundMutantRules.Bounds boundsOf(MutantEntity mutant) {
        if (!isUnderground(mutant)) {
            return null;
        }
        CompoundTag data = mutant.getPersistentData();
        if (!data.contains(MIN_X_KEY) || !data.contains(MAX_Y_KEY)) {
            return null;
        }
        return new UndergroundMutantRules.Bounds(
                data.getInt(MIN_X_KEY), data.getInt(MAX_X_KEY),
                data.getInt(MIN_Y_KEY), data.getInt(MAX_Y_KEY),
                data.getInt(MIN_Z_KEY), data.getInt(MAX_Z_KEY));
    }

    public static BlockPos homeOf(MutantEntity mutant) {
        if (!isUnderground(mutant)) {
            return null;
        }
        CompoundTag data = mutant.getPersistentData();
        if (!data.contains(HOME_X_KEY)) {
            return mutant.blockPosition();
        }
        return new BlockPos(data.getInt(HOME_X_KEY), data.getInt(HOME_Y_KEY), data.getInt(HOME_Z_KEY));
    }

    public static boolean allowsNoise(MutantEntity mutant, Vec3 noise) {
        UndergroundMutantRules.Bounds bounds = boundsOf(mutant);
        return bounds == null || (noise != null && UndergroundMutantRules.allowsThreat(bounds, noise.x, noise.y, noise.z));
    }

    /** Called during raid deploy once the player has entered the location. */
    public static void onRaidStarted(ServerPlayer player) {
        finish();
        if (player == null || !AgropromRaid.isActive(player)) {
            return;
        }
        RaidLocations.Location location = AgropromRaid.location(player);
        if (!"agroprom".equals(location.id())) {
            return;
        }
        ServerLevel level = player.serverLevel();
        UndergroundMutantDirector director = new UndergroundMutantDirector(level);
        current = director;
        director.spawnAll(AGROPROM_LAB_SPAWNS);
    }

    public static void finish() {
        UndergroundMutantDirector director = current;
        current = null;
        if (director != null) {
            director.cleanup();
        }
    }

    private void spawnAll(List<SpawnSpec> specs) {
        int spawned = 0;
        for (SpawnSpec spec : specs) {
            chunks.load(spec.pos().getX(), spec.pos().getZ(), 16);
            MutantEntity mob = spawnOne(spec);
            if (mob != null) {
                entityIds.add(mob.getUUID());
                spawned++;
            }
        }
        // Release spawn chunk tickets right after placement: entities have setPersistenceRequired()
        // and activate naturally whenever the player approaches or enters the underground lab.
        chunks.close();
        LOGGER.info("[RaidPack][underground_mutants] spawned {}/{} NII lab mutants for session {}",
                spawned, specs.size(), session);
    }

    private MutantEntity spawnOne(SpawnSpec spec) {
        MutantContent.Kind kind = MutantContent.KINDS.stream()
                .filter(k -> k.id().equals(spec.kindId()))
                .findFirst()
                .orElse(null);
        if (kind == null) {
            return null;
        }
        EntityType<MutantEntity> type = kind.type().get();
        MutantEntity mob = type.create(level);
        if (mob == null) {
            return null;
        }
        BlockPos pos = spec.pos();
        mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D,
                level.random.nextFloat() * 360.0F, 0.0F);
        mob.setPersistenceRequired();
        mob.restrictTo(pos, 14);
        TaczSimulationAdapter.configureMovement(mob);
        mob.addTag(TAG);

        CompoundTag data = mob.getPersistentData();
        data.putUUID(SESSION_KEY, session);
        writeTerritory(data, spec.bounds(), pos);

        mob.setCustomName(Component.translatable(mob.getType().getDescriptionId()));
        mob.setCustomNameVisible(false);

        if (!level.addFreshEntity(mob)) {
            return null;
        }
        return mob;
    }

    private void cleanup() {
        for (UUID id : entityIds) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                entity.discard();
            }
        }
        entityIds.clear();
        chunks.close();
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!entity.getTags().contains(TAG)) {
            return;
        }
        UUID activeSession = current != null ? current.session : null;
        CompoundTag data = entity.getPersistentData();
        if (activeSession == null || !data.hasUUID(SESSION_KEY)
                || !activeSession.equals(data.getUUID(SESSION_KEY))) {
            entity.discard();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        finish();
    }
}
