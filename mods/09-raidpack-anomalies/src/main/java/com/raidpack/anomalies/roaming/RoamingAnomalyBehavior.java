package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Behavior contract implemented independently by each roaming predator anomaly
 * (Katun, Ball Lightning, Mole, Vortex). Implementations should be stateless singletons
 * storing all per-instance runtime state on {@link RoamingAnomalyInstance}.
 */
public interface RoamingAnomalyBehavior {

    RoamingAnomalyType type();

    /** Called once when an instance is spawned into the world. */
    default void onSpawn(ServerLevel level, RoamingAnomalyInstance instance) {
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setIntensity(0.25F);
        instance.setSecondaryMetric(0.0F);
    }

    /**
     * Advances the predator's server-side simulation by one 20 Hz tick.
     * Responsible for target sensing, phase transitions, movement/collision,
     * contact effects, damage, events, and one-shot sounds.
     */
    void tick(ServerLevel level, RoamingAnomalyInstance instance, Context ctx);

    /** Server-side helper surface passed to behaviors on every tick. */
    interface Context {
        /** Valid target players in this dimension (alive, non-creative, non-spectator, outside safe zones). */
        List<ServerPlayer> validPlayers();

        /** Latest footstep/surface/speed reading for a player. */
        PlayerMovementTracker.PlayerMotion motionOf(ServerPlayer player);

        /** Finds a currently online valid target by UUID, or null if gone/invalid. */
        ServerPlayer findValidTarget(java.util.UUID uuid);

        /** Immediately broadcasts a one-shot visual/audio/camera event to nearby players. */
        void emitEvent(RoamingAnomalyInstance instance, RoamingEventKind kind,
                       Vec3 pos, Vec3 dir, float strength);

        /** Plays a positional one-shot sound registered in {@code AnomalySounds}. */
        void playSound(Vec3 pos, String soundId, float volume, float pitch);

        /** Triggers one of RaidPack's existing body/hand anomaly hit reactions (e.g. Electra shock, Carousel spin). */
        void triggerPlayerReaction(LivingEntity victim, AnomalyType reactionType, byte phaseCode);

        /** Emits custom RaidPack particles from the server to nearby players. */
        void spawnParticles(String particleId, Vec3 pos, int count,
                            double dx, double dy, double dz, double speed);
    }
}
