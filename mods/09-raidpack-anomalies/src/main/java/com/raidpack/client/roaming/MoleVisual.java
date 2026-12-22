package com.raidpack.client.roaming;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.roaming.MoleBehavior;
import com.raidpack.anomalies.roaming.RoamingAnomalyPhysics;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import com.raidpack.client.AnomalyBoltMesh;
import com.raidpack.client.AnomalyRenderTypes;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Client-side atmospheric dust veil, real terrain-block debris particles, and
 * moving 3D audio loop modulator for <b>Крот (Mole)</b>.
 *
 * <p>The solid 3D heaving earth ridge, upturned turf slabs, ballistic dirt clods,
 * and plowed burrow berms are rendered with full depth-writing and real terrain
 * textures by {@link MoleSolidRenderer} in {@code AFTER_SOLID_BLOCKS}. This class
 * adds only restrained, low-hugging dark earthy dust mist, real crumbling
 * {@link ParticleTypes#BLOCK} terrain particles, and smooth audio modulation.</p>
 */
public final class MoleVisual implements RoamingVisualRenderer {

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.MOLE;
    }

    @Override
    public void renderBody(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                           MultiBufferSource.BufferSource buffers, PoseStack poses,
                           Vec3 camera, double time, long tick, float partial, float fade, float daylight) {
        if (fade <= 0.01F) {
            return;
        }
        RoamingPhase phase = state.phase();
        float moundHeight = Mth.clamp(state.lerpSecondary(partial), 0.12F, 1.0F);
        boolean churning = phase == RoamingPhase.SEARCH
                && (state.auxCounter() > 0 || state.phaseTicks() < MoleBehavior.SEARCH_CHURN_TICKS);

        // Keep ground dust subtle and grounded; almost invisible when calmly patrolling or subsided.
        float dustStrength = switch (phase) {
            case HUNT -> 0.85F;
            case STRIKE -> 1.00F;
            case TELEGRAPH -> 0.55F;
            case SEARCH -> churning ? 0.65F : 0.12F;
            case PATROL -> 0.22F;
            case COOLDOWN -> 0.16F;
        };
        if (dustStrength <= 0.10F) {
            return;
        }

        Vec3 pos = state.lerpPos(partial);
        double groundY = sampleClampedGround(level, pos.x, pos.z, pos.y);
        float radius = Math.max(0.85F, state.radius());
        long seed = state.seed();
        double tSec = time * 0.05D;

        VertexConsumer haze = buffers.getBuffer(AnomalyRenderTypes.haze());
        poses.pushPose();
        poses.translate(pos.x - camera.x, groundY - camera.y, pos.z - camera.z);
        Matrix4f localPose = poses.last().pose();
        Vec3 localCam = new Vec3(camera.x - pos.x, camera.y - groundY, camera.z - pos.z);

        int wisps = phase == RoamingPhase.HUNT || churning ? 7 : 4;
        for (int i = 0; i < wisps; i++) {
            double h1 = hash01(seed, i * 19 + 7);
            double h2 = hash01(seed, i * 37 + 13);
            double raw = tSec * (churning ? 0.95D : 0.75D) + h1 + i / (double) wisps;
            double life = raw - Math.floor(raw);
            double ang = i * 2.399963D + Math.floor(raw) * 1.1D;
            double dist = radius * (0.28D + 0.68D * life);
            double lx = Math.cos(ang) * dist;
            double lz = Math.sin(ang) * dist;
            double ly = 0.08D + (0.28D + 0.42D * moundHeight) * life;

            float env = (float) Math.sin(Math.PI * life);
            // Dark desaturated grey-umber Zone dust — never loud bright yellow/orange smoke.
            int alpha = clamp8((int) (54.0F * dustStrength * env * fade));
            if (alpha <= 3) {
                continue;
            }
            float w = (float) ((0.42D + 0.34D * h2) * (0.65D + 0.55D * life));
            emitDustBillboard(haze, localPose, localCam, lx, ly, lz, w, 66, 59, 51, alpha);
        }
        poses.popPose();
    }

    @Override
    public void renderEvent(RoamingAnomalyClientStore.ClientRoamingEvent event,
                            MultiBufferSource.BufferSource buffers, PoseStack poses,
                            Vec3 camera, double time, float age) {
        if (event.kind() != RoamingEventKind.ERUPT && event.kind() != RoamingEventKind.SUBSIDE) {
            return;
        }
        float clamped = Mth.clamp(age, 0.0F, 1.0F);
        float power = 1.0F - clamped;
        if (power <= 0.02F) {
            return;
        }
        VertexConsumer haze = buffers.getBuffer(AnomalyRenderTypes.haze());
        Matrix4f pose = poses.last().pose();
        long seed = event.anomalyId() * 7919L + event.createdTick() * 31L;

        int puffs = event.kind() == RoamingEventKind.ERUPT ? 12 : 6;
        float maxAlpha = event.kind() == RoamingEventKind.ERUPT ? 88.0F : 46.0F;
        for (int i = 0; i < puffs; i++) {
            double h1 = hash01(seed, i * 29 + 3);
            double h2 = hash01(seed, i * 53 + 17);
            double ang = i * (Math.PI * 2.0D / puffs) + h1 * 0.5D;
            double rad = (0.35D + (event.kind() == RoamingEventKind.ERUPT ? 1.85D : 1.05D) * clamped) * (0.65D + 0.45D * h2);
            double px = Math.cos(ang) * rad;
            double pz = Math.sin(ang) * rad;
            double py = 0.14D + (event.kind() == RoamingEventKind.ERUPT ? 1.25D : 0.35D) * clamped * (0.6D + 0.5D * h1);
            float size = (event.kind() == RoamingEventKind.ERUPT ? 0.65F : 0.42F) + 0.55F * clamped;
            int alpha = clamp8((int) (maxAlpha * power * power));
            if (alpha > 3) {
                emitDustBillboard(haze, pose, camera, px, py, pz, size, 64, 57, 49, alpha);
            }
        }
    }

    @Override
    public void tickParticles(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                              RandomSource random) {
        if (level == null) {
            return;
        }
        RoamingPhase phase = state.phase();
        boolean churning = phase == RoamingPhase.SEARCH
                && (state.auxCounter() > 0 || state.phaseTicks() < MoleBehavior.SEARCH_CHURN_TICKS);

        int count = switch (phase) {
            case HUNT, STRIKE -> 7;
            case TELEGRAPH -> 4;
            case SEARCH -> churning ? 5 : 1;
            case PATROL -> random.nextInt(2) == 0 ? 2 : 1;
            case COOLDOWN -> random.nextInt(3) == 0 ? 1 : 0;
        };
        if (count <= 0) {
            return;
        }

        Vec3 pos = state.lerpPos(1.0F);
        double groundY = sampleClampedGround(level, pos.x, pos.z, pos.y);
        BlockState groundBlock = sampleParticleBlock(level, pos.x, groundY, pos.z);
        BlockParticleOption dirtChip = new BlockParticleOption(ParticleTypes.BLOCK, groundBlock);
        BlockParticleOption darkChip = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COARSE_DIRT.defaultBlockState());
        float radius = Math.max(0.85F, state.radius());

        for (int i = 0; i < count; i++) {
            double ang = random.nextDouble() * Math.PI * 2.0D;
            double r = random.nextDouble() * radius * 0.92D;
            double px = pos.x + Math.cos(ang) * r;
            double pz = pos.z + Math.sin(ang) * r;
            double py = groundY + 0.12D + random.nextDouble() * 0.45D;
            double vx = (random.nextDouble() - 0.5D) * (phase == RoamingPhase.HUNT ? 0.22D : 0.12D);
            double vy = (phase == RoamingPhase.HUNT ? 0.20D : 0.12D) + random.nextDouble() * 0.16D;
            double vz = (random.nextDouble() - 0.5D) * (phase == RoamingPhase.HUNT ? 0.22D : 0.12D);
            level.addParticle((i & 1) == 0 ? dirtChip : darkChip, px, py, pz, vx, vy, vz);
        }
    }

    @Override
    public void onClientEvent(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingEvent event,
                              double distanceToPlayer) {
        if (level == null || distanceToPlayer > 48.0D) {
            return;
        }
        if (event.kind() != RoamingEventKind.ERUPT && event.kind() != RoamingEventKind.TELEGRAPH_PULSE) {
            return;
        }
        Vec3 pos = event.pos();
        double groundY = sampleClampedGround(level, pos.x, pos.z, pos.y);
        BlockState groundBlock = sampleParticleBlock(level, pos.x, groundY, pos.z);
        BlockParticleOption chip = new BlockParticleOption(ParticleTypes.BLOCK, groundBlock);
        BlockParticleOption soil = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COARSE_DIRT.defaultBlockState());
        RandomSource random = level.random;
        int burst = event.kind() == RoamingEventKind.ERUPT ? 36 : 14;
        for (int i = 0; i < burst; i++) {
            double ang = random.nextDouble() * Math.PI * 2.0D;
            double spd = (event.kind() == RoamingEventKind.ERUPT ? 0.18D : 0.08D) + random.nextDouble() * 0.24D;
            double vx = Math.cos(ang) * spd;
            double vz = Math.sin(ang) * spd;
            double vy = (event.kind() == RoamingEventKind.ERUPT ? 0.34D : 0.16D) + random.nextDouble() * 0.30D;
            level.addParticle((i % 3 == 0) ? chip : soil,
                    pos.x + (random.nextDouble() - 0.5D) * 0.9D,
                    groundY + 0.18D,
                    pos.z + (random.nextDouble() - 0.5D) * 0.9D,
                    vx, vy, vz);
        }
    }

    // =========================================================================
    // Moving 3D Audio Loop Modulation (pure static helpers for unit testing)
    // =========================================================================

    @Override
    public float primaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        double speed = Math.hypot(state.vel().x, state.vel().z);
        return computePrimaryLoopVolume(state.phase(), state.intensity(), state.secondaryMetric(), speed);
    }

    @Override
    public float primaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        double speed = Math.hypot(state.vel().x, state.vel().z);
        return computePrimaryLoopPitch(state.phase(), state.intensity(), state.secondaryMetric(), speed);
    }

    @Override
    public float secondaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computeSecondaryLoopVolume(state.phase(), state.intensity(), state.secondaryMetric(),
                state.auxCounter(), state.phaseTicks());
    }

    @Override
    public float secondaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computeSecondaryLoopPitch(state.phase(), state.intensity(), state.secondaryMetric());
    }

    /** Primary subterranean crawl loop volume in [0..1.5]. */
    public static float computePrimaryLoopVolume(RoamingPhase phase, float intensity,
                                                 float moundHeight, double horizontalSpeed) {
        float inten = clamp01(intensity);
        float mound = clamp01(moundHeight);
        float speedNorm = clamp01((float) (horizontalSpeed / MoleBehavior.HUNT_MAX_SPEED));
        return switch (phase) {
            case PATROL -> 0.30F + 0.20F * speedNorm + 0.08F * mound;
            case TELEGRAPH -> 0.65F + 0.26F * mound;
            case HUNT -> 0.95F + 0.24F * inten + 0.12F * speedNorm;
            case STRIKE -> 1.15F;
            case SEARCH -> 0.12F + 0.24F * mound;
            case COOLDOWN -> 0.22F + 0.14F * speedNorm;
        };
    }

    /** Primary subterranean crawl loop pitch in [0.55..1.85]. */
    public static float computePrimaryLoopPitch(RoamingPhase phase, float intensity,
                                                float moundHeight, double horizontalSpeed) {
        float inten = clamp01(intensity);
        float mound = clamp01(moundHeight);
        float speedNorm = clamp01((float) (horizontalSpeed / MoleBehavior.HUNT_MAX_SPEED));
        return switch (phase) {
            case PATROL -> 0.84F + 0.10F * speedNorm;
            case TELEGRAPH -> 0.94F + 0.14F * mound;
            case HUNT -> 1.02F + 0.14F * inten + 0.08F * speedNorm;
            case STRIKE -> 1.10F;
            case SEARCH -> 0.78F + 0.12F * mound;
            case COOLDOWN -> 0.80F + 0.08F * speedNorm;
        };
    }

    /**
     * Secondary agitated soil-churning loop volume (`predator_mole_churn`).
     * Peaks during SEARCH churning, drops to 0.0F as the Mole subsides, patrols, or cools down.
     */
    public static float computeSecondaryLoopVolume(RoamingPhase phase, float intensity,
                                                   float moundHeight, int auxCounter, int phaseTicks) {
        float inten = clamp01(intensity);
        float mound = clamp01(moundHeight);
        return switch (phase) {
            case SEARCH -> (auxCounter > 0 || phaseTicks < MoleBehavior.SEARCH_CHURN_TICKS)
                    ? (0.76F + 0.24F * mound)
                    : 0.0F;
            case TELEGRAPH -> 0.28F + 0.18F * mound;
            case HUNT -> 0.34F + 0.20F * inten;
            case STRIKE -> 0.26F;
            case PATROL, COOLDOWN -> 0.0F;
        };
    }

    /** Secondary agitated soil-churning loop pitch. */
    public static float computeSecondaryLoopPitch(RoamingPhase phase, float intensity, float moundHeight) {
        float inten = clamp01(intensity);
        float mound = clamp01(moundHeight);
        return switch (phase) {
            case SEARCH -> 0.92F + 0.14F * mound;
            case TELEGRAPH -> 0.98F + 0.10F * mound;
            case HUNT -> 1.04F + 0.12F * inten;
            default -> 0.94F;
        };
    }

    // =========================================================================
    // Low-level Dust Billboard & Sampling Helpers
    // =========================================================================

    private static void emitDustBillboard(VertexConsumer consumer, Matrix4f pose, Vec3 localCam,
                                          double cx, double cy, double cz, float radius,
                                          int r, int g, int b, int alpha) {
        double tx = localCam.x - cx;
        double ty = localCam.y - cy;
        double tz = localCam.z - cz;
        double rLenSq = tz * tz + tx * tx;
        double rx, rz;
        if (rLenSq < 1.0E-8D) {
            rx = 1.0D;
            rz = 0.0D;
        } else {
            double invR = 1.0D / Math.sqrt(rLenSq);
            rx = tz * invR;
            rz = -tx * invR;
        }
        double tLenSq = tx * tx + ty * ty + tz * tz;
        double ux = 0.0D, uy = 1.0D, uz = 0.0D;
        if (tLenSq >= 1.0E-8D) {
            double invT = 1.0D / Math.sqrt(tLenSq);
            double ntx = tx * invT, nty = ty * invT, ntz = tz * invT;
            double ox = nty * rz;
            double oy = ntz * rx - ntx * rz;
            double oz = -nty * rx;
            double oLenSq = ox * ox + oy * oy + oz * oz;
            if (oLenSq >= 1.0E-8D) {
                double invO = 1.0D / Math.sqrt(oLenSq);
                ux = ox * invO;
                uy = oy * invO;
                uz = oz * invO;
            }
        }
        double rwx = rx * radius, rwz = rz * radius;
        double uwx = ux * radius * 0.72D, uwy = uy * radius * 0.72D, uwz = uz * radius * 0.72D;
        AnomalyBoltMesh.vertex(consumer, pose, (float) (cx - rwx - uwx), (float) (cy - uwy), (float) (cz - rwz - uwz), r, g, b, alpha, 0.0F, 0.0F);
        AnomalyBoltMesh.vertex(consumer, pose, (float) (cx + rwx - uwx), (float) (cy - uwy), (float) (cz + rwz - uwz), r, g, b, alpha, 1.0F, 0.0F);
        AnomalyBoltMesh.vertex(consumer, pose, (float) (cx + rwx + uwx), (float) (cy + uwy), (float) (cz + rwz + uwz), r, g, b, alpha, 1.0F, 1.0F);
        AnomalyBoltMesh.vertex(consumer, pose, (float) (cx - rwx + uwx), (float) (cy + uwy), (float) (cz - rwz + uwz), r, g, b, alpha, 0.0F, 1.0F);
    }

    private static BlockState sampleParticleBlock(ClientLevel level, double x, double groundY, double z) {
        BlockPos pos = BlockPos.containing(x, groundY - 0.14D, z);
        if (!level.hasChunkAt(pos)) {
            return Blocks.COARSE_DIRT.defaultBlockState();
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            state = level.getBlockState(pos.below());
        }
        if (RoamingAnomalyPhysics.classifyBlockState(state) == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH
                && !state.isAir()) {
            return state;
        }
        return Blocks.COARSE_DIRT.defaultBlockState();
    }

    private static double sampleClampedGround(ClientLevel level, double x, double z, double refY) {
        if (level == null) {
            return refY;
        }
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return refY;
        }
        double g = AnomalyGround.surface(level, x, z, refY);
        return refY + Mth.clamp(g - refY, -1.5D, 1.5D);
    }

    private static double hash01(long seed, int salt) {
        long h = seed ^ (salt * 0x9E3779B97F4A7C15L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return (h & 0xFFFFFFL) / (double) 0x1000000L;
    }

    private static int clamp8(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(1.0F, v);
    }
}
