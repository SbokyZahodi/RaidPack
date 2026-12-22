package com.raidpack.anomalies.roaming;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Per-tick server-side tracker of player movement speed, landing impact, and ground
 * surface conductivity. Provides reliable footstep vibration signals for ground-sensing
 * anomalies (such as Mole / Крот) without depending on client-side motion fields.
 */
public final class PlayerMovementTracker {
    /** Horizontal displacement per tick (blocks/tick) below which a player is treated as standing still. */
    public static final double STILL_SPEED_THRESHOLD = 0.018D;

    public record PlayerMotion(
            double horizontalSpeed,
            double verticalSpeed,
            boolean onGround,
            boolean sprinting,
            boolean crouching,
            boolean justLanded,
            RoamingAnomalyPhysics.SurfaceKind surface,
            float footstepSignal
    ) {
        public static final PlayerMotion STILL_HARD = new PlayerMotion(
                0.0D, 0.0D, true, false, false, false,
                RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, 0.0F);
    }

    private static final class Sample {
        String dimensionId;
        double x;
        double y;
        double z;
        boolean wasOnGround;
        float smoothedSignal;
        long lastTick;
        PlayerMotion current = PlayerMotion.STILL_HARD;
    }

    private final Map<UUID, Sample> samples = new HashMap<>();

    public void tickLevel(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            Sample sample = samples.computeIfAbsent(player.getUUID(), ignored -> {
                Sample created = new Sample();
                created.dimensionId = dimensionId;
                created.x = player.getX();
                created.y = player.getY();
                created.z = player.getZ();
                created.wasOnGround = player.onGround();
                created.lastTick = now;
                return created;
            });

            double horizSpeed = 0.0D;
            double vertSpeed = 0.0D;
            if (dimensionId.equals(sample.dimensionId) && now > sample.lastTick && now - sample.lastTick <= 5L) {
                double dt = Math.max(1L, now - sample.lastTick);
                double dx = player.getX() - sample.x;
                double dy = player.getY() - sample.y;
                double dz = player.getZ() - sample.z;
                // Ignore teleports (> 3 blocks in a single tick).
                if (dx * dx + dy * dy + dz * dz < 9.0D * dt * dt) {
                    horizSpeed = Math.hypot(dx, dz) / dt;
                    vertSpeed = dy / dt;
                }
            }

            boolean onGround = player.onGround();
            boolean justLanded = !sample.wasOnGround && onGround && vertSpeed < -0.14D;
            boolean sprinting = player.isSprinting();
            boolean crouching = player.isCrouching();
            RoamingAnomalyPhysics.SurfaceKind surface = RoamingAnomalyPhysics.classifyUnderEntity(level, player);

            float instantSignal = computeFootstepSignal(horizSpeed, onGround, sprinting, crouching, justLanded, surface);
            // Smooth rise slightly faster than decay so stopping feels immediately responsive (~0.35s).
            if (instantSignal >= sample.smoothedSignal) {
                sample.smoothedSignal = sample.smoothedSignal * 0.35F + instantSignal * 0.65F;
            } else {
                sample.smoothedSignal = Math.max(0.0F, sample.smoothedSignal * 0.68F + instantSignal * 0.32F);
                if (sample.smoothedSignal < 0.04F) {
                    sample.smoothedSignal = 0.0F;
                }
            }

            sample.dimensionId = dimensionId;
            sample.x = player.getX();
            sample.y = player.getY();
            sample.z = player.getZ();
            sample.wasOnGround = onGround;
            sample.lastTick = now;
            sample.current = new PlayerMotion(
                    horizSpeed, vertSpeed, onGround, sprinting, crouching, justLanded, surface,
                    sample.smoothedSignal);
        }

        // Prune disconnected players periodically.
        if ((now & 63L) == 0L) {
            Iterator<Map.Entry<UUID, Sample>> it = samples.entrySet().iterator();
            while (it.hasNext()) {
                if (now - it.next().getValue().lastTick > 200L) {
                    it.remove();
                }
            }
        }
    }

    public PlayerMotion motionOf(ServerPlayer player) {
        if (player == null) {
            return PlayerMotion.STILL_HARD;
        }
        Sample sample = samples.get(player.getUUID());
        return sample == null ? PlayerMotion.STILL_HARD : sample.current;
    }

    public void clear() {
        samples.clear();
    }

    /**
     * Pure footstep vibration calculation (unit-testable):
     * - Hard cover (stone, planks, roofs, metal), liquids, and mid-air transmit zero earth vibrations.
     * - Standing still and Shift-sneaking transmit zero vibrations.
     * - Normal walking, sprinting, or a standing landing on soft earth produces a loud signal.
     */
    public static float computeFootstepSignal(double horizontalSpeed, boolean onGround,
                                              boolean sprinting, boolean crouching,
                                              boolean justLanded,
                                              RoamingAnomalyPhysics.SurfaceKind surface) {
        if (surface != RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH) {
            return 0.0F;
        }
        if (!onGround) {
            return 0.0F;
        }
        // Shift-sneaking (crouching) is quiet: the Mole must not sense it while moving OR landing.
        if (crouching) {
            return 0.0F;
        }
        if (justLanded) {
            return 1.0F;
        }
        if (horizontalSpeed < STILL_SPEED_THRESHOLD) {
            return 0.0F;
        }
        // Normal MC walk ~0.215 blocks/tick, sprint ~0.28 blocks/tick, sneak ~0.065 blocks/tick.
        // Concave curve keeps burdened/diagonal/uneven walking reliably audible while preserving
        // the ~15.8m normal-walk range and 22m sprint range.
        double normalized = (horizontalSpeed - STILL_SPEED_THRESHOLD) / 0.22D;
        double clampedNorm = Math.max(0.0D, Math.min(1.0D, normalized));
        float base = (float) Math.pow(clampedNorm, 0.65D);
        if (sprinting) {
            base = Math.min(1.0F, Math.max(0.85F, base * 1.25F));
        }
        return Math.max(0.0F, Math.min(1.0F, base));
    }

    /** Helper for tests: horizontal displacement between two positions. */
    public static double horizontalDistance(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }
}
