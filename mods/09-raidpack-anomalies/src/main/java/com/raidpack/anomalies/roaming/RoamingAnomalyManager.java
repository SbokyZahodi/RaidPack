package com.raidpack.anomalies.roaming;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.anomalies.AnomalyParticles;
import com.raidpack.anomalies.AnomalySounds;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.RoamingAnomalyEventPacket;
import com.raidpack.network.RoamingAnomalySyncPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Authoritative 20 Hz server manager for all roaming predator anomalies.
 * Drives player movement tracking, per-predator behavior ticks, smooth 10 Hz
 * snapshot replication, and immediate event broadcasts.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RoamingAnomalyManager {
    private static final int SYNC_INTERVAL_TICKS = 2;
    private static final double SYNC_RANGE_SQR = 112.0D * 112.0D;
    private static final double ACTIVE_SIM_RANGE_SQR = 96.0D * 96.0D;
    private static final double EVENT_RANGE_SQR = 72.0D * 72.0D;
    private static final int MAX_INSTANCES_PER_DIM = 48;

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<String, Map<Integer, RoamingAnomalyInstance>> BY_DIMENSION = new HashMap<>();
    private static final PlayerMovementTracker MOVEMENT_TRACKER = new PlayerMovementTracker();

    private RoamingAnomalyManager() {
    }

    /** Spawns a roaming predator at {@code pos} and notifies nearby clients immediately. */
    public static RoamingAnomalyInstance spawn(ServerLevel level, RoamingAnomalyType type,
                                               Vec3 pos, double leashRadius, String boundaryId,
                                               boolean persistent, long lifetimeTicks) {
        if (level == null || type == null || pos == null) {
            return null;
        }
        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.computeIfAbsent(dim, ignored -> new HashMap<>());
        if (map.size() >= MAX_INSTANCES_PER_DIM) {
            return null;
        }
        double ground = RoamingAnomalyPhysics.sampleGround(level, pos.x, pos.z, pos.y);
        Vec3 spawnPos = new Vec3(pos.x, ground + defaultHover(type), pos.z);
        int id = NEXT_ID.getAndIncrement();
        long seed = level.random.nextLong() ^ (id * 0x9E3779B97F4A7C15L);
        long expiresAt = (persistent || lifetimeTicks <= 0L)
                ? Long.MAX_VALUE
                : level.getGameTime() + lifetimeTicks;

        RoamingAnomalyInstance instance = new RoamingAnomalyInstance(
                id, type, dim, boundaryId, spawnPos, leashRadius, seed, persistent, expiresAt);
        RoamingAnomalyBehavior behavior = RoamingAnomalyBehaviors.get(type);
        if (behavior != null) {
            behavior.onSpawn(level, instance);
        }
        map.put(id, instance);
        syncDimension(level, map.values());
        return instance;
    }

    private static double defaultHover(RoamingAnomalyType type) {
        return switch (type) {
            case KATUN -> 1.15D;
            case BALL_LIGHTNING -> 1.35D;
            case MOLE -> 0.05D;
            case VORTEX -> 0.10D;
        };
    }

    /** Removes a specific roaming predator by id. */
    public static boolean remove(ServerLevel level, int id) {
        if (level == null) {
            return false;
        }
        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dim);
        if (map == null || map.remove(id) == null) {
            return false;
        }
        syncDimension(level, map.values());
        return true;
    }

    /** Removes the nearest roaming predator within {@code maxDistance} blocks. */
    public static RoamingAnomalyInstance removeNearest(ServerLevel level, Vec3 origin, double maxDistance) {
        RoamingAnomalyInstance nearest = findNearest(level, origin, maxDistance);
        if (nearest != null) {
            remove(level, nearest.id());
        }
        return nearest;
    }

    /** Finds the nearest roaming predator within {@code maxDistance} blocks. */
    public static RoamingAnomalyInstance findNearest(ServerLevel level, Vec3 origin, double maxDistance) {
        if (level == null || origin == null) {
            return null;
        }
        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dim);
        if (map == null || map.isEmpty()) {
            return null;
        }
        RoamingAnomalyInstance best = null;
        double bestDistSqr = maxDistance * maxDistance;
        for (RoamingAnomalyInstance inst : map.values()) {
            double d = inst.pos().distanceToSqr(origin);
            if (d <= bestDistSqr) {
                bestDistSqr = d;
                best = inst;
            }
        }
        return best;
    }

    /** Clears all roaming predators in a dimension (optionally filtering by non-persistent or boundaryId). */
    public static int clearDimension(ServerLevel level, boolean includePersistent, String boundaryFilter) {
        if (level == null) {
            return 0;
        }
        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dim);
        if (map == null || map.isEmpty()) {
            return 0;
        }
        int removed = 0;
        Iterator<RoamingAnomalyInstance> it = map.values().iterator();
        while (it.hasNext()) {
            RoamingAnomalyInstance inst = it.next();
            if (!includePersistent && inst.persistent()) {
                continue;
            }
            if (boundaryFilter != null && !boundaryFilter.isEmpty()
                    && !boundaryFilter.equals(inst.boundaryId())) {
                continue;
            }
            it.remove();
            removed++;
        }
        if (removed > 0) {
            syncDimension(level, map.values());
        }
        return removed;
    }

    public static List<RoamingAnomalyInstance> activeInDimension(String dimensionId) {
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dimensionId);
        if (map == null || map.isEmpty()) {
            return List.of();
        }
        return List.copyOf(map.values());
    }

    public static void sendToPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dim);
        Collection<RoamingAnomalyInstance> all = map == null ? Collections.emptyList() : map.values();
        ModNetworking.sendToPlayer(player, buildSyncPacket(dim, level.getGameTime(), player, all));
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) {
            return;
        }
        if (!(event.level instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        MOVEMENT_TRACKER.tickLevel(level);
        RoamingAnomalySpawner.tickLevel(level);

        String dim = level.dimension().location().toString();
        Map<Integer, RoamingAnomalyInstance> map = BY_DIMENSION.get(dim);
        if (map == null || map.isEmpty()) {
            return;
        }

        List<ServerPlayer> allPlayers = level.players();
        List<ServerPlayer> validPlayers = new ArrayList<>(allPlayers.size());
        Map<UUID, ServerPlayer> validByUuid = new HashMap<>(allPlayers.size() * 2);
        for (ServerPlayer player : allPlayers) {
            if (RoamingAnomalyPhysics.isValidTarget(level, player)) {
                validPlayers.add(player);
                validByUuid.put(player.getUUID(), player);
            }
        }

        RoamingAnomalyBehavior.Context ctx = createContext(level, validPlayers, validByUuid);
        boolean structureChanged = false;
        Iterator<RoamingAnomalyInstance> it = map.values().iterator();
        while (it.hasNext()) {
            RoamingAnomalyInstance instance = it.next();
            if (now >= instance.expiresAtTick()) {
                it.remove();
                structureChanged = true;
                continue;
            }
            // Only simulate when at least one player is within active simulation distance and chunk is loaded.
            if (!anyPlayerNear(allPlayers, instance.pos(), ACTIVE_SIM_RANGE_SQR)) {
                continue;
            }
            BlockPos chunkCheck = BlockPos.containing(instance.pos().x, instance.pos().y, instance.pos().z);
            if (!level.hasChunkAt(chunkCheck)) {
                continue;
            }
            RoamingAnomalyBehavior behavior = RoamingAnomalyBehaviors.get(instance.type());
            if (behavior != null) {
                instance.advancePhaseTick();
                behavior.tick(level, instance, ctx);
                instance.setLastTickedGameTime(now);
            }
        }

        if (structureChanged || (now % SYNC_INTERVAL_TICKS) == 0L) {
            syncDimension(level, map.values());
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendToPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendToPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BY_DIMENSION.clear();
        MOVEMENT_TRACKER.clear();
        RoamingAnomalySpawner.resetAll();
    }

    private static boolean anyPlayerNear(List<ServerPlayer> players, Vec3 pos, double rangeSqr) {
        for (ServerPlayer player : players) {
            if (player.position().distanceToSqr(pos) <= rangeSqr) {
                return true;
            }
        }
        return false;
    }

    private static void syncDimension(ServerLevel level, Collection<RoamingAnomalyInstance> all) {
        String dim = level.dimension().location().toString();
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            ModNetworking.sendToPlayer(player, buildSyncPacket(dim, now, player, all));
        }
    }

    private static RoamingAnomalySyncPacket buildSyncPacket(String dim, long gameTime, ServerPlayer player,
                                                            Collection<RoamingAnomalyInstance> all) {
        List<RoamingAnomalySyncPacket.Entry> entries = new ArrayList<>();
        Vec3 playerPos = player.position();
        for (RoamingAnomalyInstance inst : all) {
            if (inst.pos().distanceToSqr(playerPos) > SYNC_RANGE_SQR) {
                continue;
            }
            entries.add(new RoamingAnomalySyncPacket.Entry(
                    inst.id(),
                    inst.type().ordinal(),
                    inst.pos().x, inst.pos().y, inst.pos().z,
                    (float) inst.vel().x, (float) inst.vel().y, (float) inst.vel().z,
                    inst.radius(),
                    inst.phase().ordinal(),
                    inst.phaseTicks(),
                    inst.phaseDurationTicks(),
                    inst.intensity(),
                    inst.secondaryMetric(),
                    inst.auxCounter(),
                    inst.targetEntityId(),
                    inst.seed()));
        }
        return new RoamingAnomalySyncPacket(dim, gameTime, entries);
    }

    private static RoamingAnomalyBehavior.Context createContext(ServerLevel level,
                                                                List<ServerPlayer> validPlayers,
                                                                Map<UUID, ServerPlayer> validByUuid) {
        return new RoamingAnomalyBehavior.Context() {
            @Override
            public List<ServerPlayer> validPlayers() {
                return validPlayers;
            }

            @Override
            public PlayerMovementTracker.PlayerMotion motionOf(ServerPlayer player) {
                return MOVEMENT_TRACKER.motionOf(player);
            }

            @Override
            public ServerPlayer findValidTarget(UUID uuid) {
                return uuid == null ? null : validByUuid.get(uuid);
            }

            @Override
            public void emitEvent(RoamingAnomalyInstance instance, RoamingEventKind kind,
                                  Vec3 pos, Vec3 dir, float strength) {
                if (instance == null || kind == null || pos == null) {
                    return;
                }
                Vec3 safeDir = dir == null ? Vec3.ZERO : dir;
                RoamingAnomalyEventPacket packet = new RoamingAnomalyEventPacket(
                        instance.id(), instance.type().ordinal(), kind.ordinal(),
                        pos.x, pos.y, pos.z,
                        (float) safeDir.x, (float) safeDir.y, (float) safeDir.z,
                        Math.max(0.0F, Math.min(2.0F, strength)));
                for (ServerPlayer player : level.players()) {
                    if (player.position().distanceToSqr(pos) <= EVENT_RANGE_SQR) {
                        ModNetworking.sendToPlayer(player, packet);
                    }
                }
            }

            @Override
            public void playSound(Vec3 pos, String soundId, float volume, float pitch) {
                if (pos == null || soundId == null) {
                    return;
                }
                SoundEvent sound = AnomalySounds.get(soundId);
                if (sound == null) {
                    return;
                }
                level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.AMBIENT, volume, pitch);
            }

            @Override
            public void triggerPlayerReaction(LivingEntity victim, AnomalyType reactionType, byte phaseCode) {
                if (victim != null && reactionType != null) {
                    AnomalyManager.broadcastReaction(level, victim, reactionType, phaseCode);
                }
            }

            @Override
            public void spawnParticles(String particleId, Vec3 pos, int count,
                                       double dx, double dy, double dz, double speed) {
                SimpleParticleType particle = AnomalyParticles.get(particleId);
                if (particle != null && pos != null && count > 0) {
                    level.sendParticles(particle, pos.x, pos.y, pos.z, count, dx, dy, dz, speed);
                }
            }
        };
    }
}
