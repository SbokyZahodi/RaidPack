package com.raidpack.client.roaming;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.roaming.MoleBehavior;
import com.raidpack.anomalies.roaming.RoamingAnomalyPhysics;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Oculus/Hysteria-native solid 3D earth-block renderer for <b>Крот (Mole)</b>.
 *
 * <p>Runs in {@link RenderLevelStageEvent.Stage#AFTER_SOLID_BLOCKS} (the same stage used by
 * Project Y's 3D world props) so every heaving turf slab, upturned soil mass, flying dirt clod,
 * field rock, and plowed furrow berm receives full depth writing, real terrain textures sampled
 * from the actual ground beneath the Mole, exact biome grass tinting, world lightmap shading,
 * shadows, and fog — with zero translucent jelly/alpha-sorting artifacts.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MoleSolidRenderer {
    private static final double MAX_RENDER_DIST_SQR = 68.0D * 68.0D;
    private static final double DETAIL_LOD_DIST_SQR = 34.0D * 34.0D;

    private record EarthPalette(
            BlockState surface,
            BlockState subsoil,
            BlockState darkCore,
            BlockState stone,
            BlockPos samplePos
    ) {
    }

    private MoleSolidRenderer() {
    }

    @SubscribeEvent
    public static void onRenderSolidStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        String dimension = level.dimension().location().toString();
        boolean hasMole = false;
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (state.type() == RoamingAnomalyType.MOLE && state.dimensionId().equals(dimension)) {
                hasMole = true;
                break;
            }
        }
        boolean hasMoleEvent = false;
        long tick = level.getGameTime();
        for (RoamingAnomalyClientStore.ClientRoamingEvent ev : RoamingAnomalyClientStore.events()) {
            if (ev.type() == RoamingAnomalyType.MOLE && ev.expireTick() > tick
                    && (ev.kind() == RoamingEventKind.ERUPT || ev.kind() == RoamingEventKind.TELEGRAPH_PULSE)) {
                hasMoleEvent = true;
                break;
            }
        }
        if (!hasMole && !hasMoleEvent) {
            return;
        }

        float partial = event.getPartialTick();
        double time = (tick % 24000L) + partial;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack poses = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        ModelBlockRenderer modelRenderer = dispatcher.getModelRenderer();
        VertexConsumer cutoutConsumer = buffers.getBuffer(RenderType.cutout());

        boolean drewAny = false;
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (state.type() != RoamingAnomalyType.MOLE || !state.dimensionId().equals(dimension)) {
                continue;
            }
            Vec3 pos = state.lerpPos(partial);
            double distSqr = pos.distanceToSqr(camera);
            if (distSqr > MAX_RENDER_DIST_SQR) {
                continue;
            }
            boolean nearLod = distSqr <= DETAIL_LOD_DIST_SQR;
            renderMoleSolid(mc, level, dispatcher, modelRenderer, cutoutConsumer,
                    poses, camera, state, pos, time, partial, nearLod);
            drewAny = true;
        }

        if (hasMoleEvent) {
            for (RoamingAnomalyClientStore.ClientRoamingEvent ev : RoamingAnomalyClientStore.events()) {
                if (ev.type() != RoamingAnomalyType.MOLE || ev.expireTick() <= tick) {
                    continue;
                }
                if (ev.kind() != RoamingEventKind.ERUPT && ev.kind() != RoamingEventKind.TELEGRAPH_PULSE) {
                    continue;
                }
                if (ev.pos().distanceToSqr(camera) > MAX_RENDER_DIST_SQR) {
                    continue;
                }
                float age = ev.age(tick, partial);
                renderMoleEventSolid(mc, level, dispatcher, modelRenderer, cutoutConsumer,
                        poses, camera, ev, age);
                drewAny = true;
            }
        }

        if (drewAny) {
            buffers.endBatch(RenderType.cutout());
        }
    }

    private static void renderMoleSolid(Minecraft mc, ClientLevel level,
                                        BlockRenderDispatcher dispatcher,
                                        ModelBlockRenderer modelRenderer,
                                        VertexConsumer consumer,
                                        PoseStack poses, Vec3 camera,
                                        RoamingAnomalyClientStore.ClientRoamingState state,
                                        Vec3 pos, double time, float partial, boolean nearLod) {
        float intensity = state.lerpIntensity(partial);
        float moundHeight = Mth.clamp(state.lerpSecondary(partial), 0.12F, 1.0F);
        RoamingPhase phase = state.phase();
        boolean churning = phase == RoamingPhase.SEARCH
                && (state.auxCounter() > 0 || state.phaseTicks() < MoleBehavior.SEARCH_CHURN_TICKS);
        float radius = Math.max(0.85F, state.radius());
        long seed = state.seed();
        double tSec = time * 0.05D;

        Vec3 fwd = resolveHeading(state, seed);
        double fwdX = fwd.x;
        double fwdZ = fwd.z;
        double rightX = -fwdZ;
        double rightZ = fwdX;
        float headingDeg = (float) Math.toDegrees(Math.atan2(-fwdX, fwdZ));

        double centerGround = sampleClampedGround(level, pos.x, pos.z, pos.y);
        EarthPalette palette = sampleEarthPalette(level, pos.x, centerGround, pos.z);
        int centerLight = sampleSafeLight(level, pos.x, centerGround + 0.55D, pos.z);

        // 1. Plowed furrow berms & scattered clods trailing behind the Mole.
        renderTrailBerms(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                state, palette, pos, radius, seed, nearLod);

        // 2. Sculpted 3D heaving earth ridge (interlocking upturned turf & soil blocks).
        double waveSpeed = phase == RoamingPhase.HUNT ? 11.0D : churning ? 13.5D : 3.4D;
        double peakH = 0.24D + 0.92D * moundHeight + (phase == RoamingPhase.HUNT ? 0.16D * intensity : 0.0D);
        double ridgeLen = radius * (1.18D + 0.22D * moundHeight);
        double ridgeWid = radius * (0.82D + 0.14D * moundHeight);
        double vigor = phase == RoamingPhase.HUNT ? 1.0D : churning ? 0.85D : phase == RoamingPhase.TELEGRAPH ? 0.65D : 0.25D;

        // Core dorsal & prow masses (solid overlapping upturned chunks that ripple forward).
        int coreCount = nearLod ? 22 : 13;
        for (int i = 0; i < coreCount; i++) {
            double h1 = hash01(seed, i * 17 + 3);
            double h2 = hash01(seed, i * 31 + 11);
            double h3 = hash01(seed, i * 47 + 23);
            double h4 = hash01(seed, i * 61 + 41);

            // Distribute along an elongated plow shape: denser and taller toward the leading prow.
            double alongNorm; // -1 (tail) .. +1 (prow)
            double sideNorm;  // -1 (left) .. +1 (right)
            if (i < 6) {
                // Dorsal spine chunks along centerline
                alongNorm = -0.68D + (i / 5.0D) * 1.48D;
                sideNorm = (h1 - 0.5D) * 0.34D;
            } else if (i < 13) {
                // Leading prow bow-wave & upper flanks
                double f = (i - 6) / 6.0D;
                double ang = (f - 0.5D) * Math.PI * 1.12D;
                alongNorm = 0.20D + Math.cos(ang) * 0.78D;
                sideNorm = Math.sin(ang) * 0.88D;
            } else {
                // Rear/flank fractured earth skirt anchoring ridge seamlessly to terrain
                double f = (i - 13) / (double) Math.max(1, coreCount - 13);
                double ang = f * Math.PI * 2.0D + h1 * 0.4D;
                alongNorm = Math.cos(ang) * 0.92D - 0.10D;
                sideNorm = Math.sin(ang) * 0.95D;
            }

            double localFwd = alongNorm * ridgeLen;
            double localSide = sideNorm * ridgeWid;
            double wx = pos.x + fwdX * localFwd + rightX * localSide;
            double wz = pos.z + fwdZ * localFwd + rightZ * localSide;
            double gY = sampleClampedGround(level, wx, wz, centerGround);

            double radial = Math.min(1.0D, Math.hypot(alongNorm * 0.88D, sideNorm * 0.92D));
            double profile = Math.max(0.10D, Math.cos(radial * Math.PI * 0.48D));
            double prowBoost = 1.0D + 0.24D * Math.max(0.0D, alongNorm);
            double wave = Math.sin(alongNorm * 3.4D - tSec * waveSpeed + h2 * 1.8D);
            double churnBounce = churning ? Math.sin(tSec * 16.0D + i * 1.9D) * 0.12D : 0.0D;
            double chunkLift = peakH * profile * prowBoost * (0.86D + 0.18D * wave) + churnBounce;

            // Size: larger chunky earth masses in the core, smaller wedged slabs at the flanks.
            float baseScale = (float) ((0.44D + 0.26D * (1.0D - radial) + 0.12D * h3) * (0.68D + 0.36D * moundHeight));
            float sx = baseScale * (0.95F + 0.35F * (float) h1);
            float sy = baseScale * (0.58F + 0.52F * (float) profile);
            float sz = baseScale * (0.95F + 0.35F * (float) h4);

            // Pitch blocks outward away from the ridge axis so it looks like split earth thrusting up!
            float pitchDeg = (float) ((alongNorm * 24.0D + wave * 12.0D * vigor) + (h2 - 0.5D) * 18.0D);
            float rollDeg = (float) ((-sideNorm * 30.0D) + (h3 - 0.5D) * 22.0D);
            float yawDeg = headingDeg + (float) ((h4 - 0.5D) * 38.0D);

            // Material selection: outer/upper slabs show real upturned turf/surface, inner core dark wet soil & stones.
            BlockState blockState;
            if (i % 7 == 0) {
                blockState = palette.stone();
            } else if (i < 6) {
                blockState = (i % 2 == 0) ? palette.subsoil() : palette.surface();
            } else if (radial > 0.58D) {
                blockState = (i % 3 == 0) ? palette.subsoil() : palette.surface();
            } else {
                blockState = (i % 2 == 0) ? palette.darkCore() : palette.subsoil();
            }

            // Sink bottom half into the ground so chunks erupt out of the soil with zero floating gap!
            double wy = gY + Math.max(0.02D, chunkLift) - sy * 0.42D;
            drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                    blockState, palette.samplePos(), wx, wy, wz, sx, sy, sz,
                    yawDeg, pitchDeg, rollDeg, centerLight);
        }

        // 3. Ballistic 3D tumbling dirt clods & pebbles bursting off the prow (or churning radially in SEARCH).
        int clodCount;
        double arcHeight;
        double spreadDist;
        double cycleRate;
        if (phase == RoamingPhase.HUNT || phase == RoamingPhase.STRIKE) {
            clodCount = nearLod ? 18 : 9;
            arcHeight = 0.78D + 0.45D * intensity;
            spreadDist = radius * 1.45D;
            cycleRate = 1.75D;
        } else if (phase == RoamingPhase.TELEGRAPH) {
            clodCount = nearLod ? 12 : 6;
            arcHeight = 0.62D;
            spreadDist = radius * 1.08D;
            cycleRate = 1.40D;
        } else if (churning) {
            clodCount = nearLod ? 14 : 7;
            arcHeight = 0.58D;
            spreadDist = radius * 1.18D;
            cycleRate = 1.50D;
        } else {
            clodCount = nearLod ? 5 : 2;
            arcHeight = 0.24D;
            spreadDist = radius * 0.75D;
            cycleRate = 0.75D;
        }

        for (int i = 0; i < clodCount; i++) {
            double h1 = hash01(seed, i * 29 + 101);
            double h2 = hash01(seed, i * 53 + 211);
            double h3 = hash01(seed, i * 71 + 307);

            double raw = tSec * cycleRate + h1 + i / (double) clodCount;
            double life = raw - Math.floor(raw);
            if (life < 0.04D || life > 0.96D) {
                continue;
            }

            double startFwd;
            double startSide;
            double dirX;
            double dirZ;
            if (churning) {
                double a = i * 2.399963D + Math.floor(raw) * 1.7D;
                dirX = Math.cos(a);
                dirZ = Math.sin(a);
                startFwd = dirX * radius * 0.25D;
                startSide = dirZ * radius * 0.25D;
            } else {
                double fan = (h2 - 0.5D) * 2.10D;
                double cf = Math.cos(fan);
                double sf = Math.sin(fan);
                dirX = fwdX * cf + rightX * sf;
                dirZ = fwdZ * cf + rightZ * sf;
                startFwd = radius * (0.38D + 0.42D * h3);
                startSide = (h2 - 0.5D) * radius * 0.65D;
            }

            double dist = spreadDist * (0.30D + 0.70D * h3) * life;
            double wx = pos.x + (churning ? startFwd : fwdX * startFwd + rightX * startSide) + dirX * dist;
            double wz = pos.z + (churning ? startSide : fwdZ * startFwd + rightZ * startSide) + dirZ * dist;
            double peak = arcHeight * (0.55D + 0.65D * h2);
            double wy = centerGround + 0.18D * moundHeight + peak * (4.0D * life * (1.0D - life));

            float env = (float) Math.sin(Math.PI * life);
            float sz = (float) ((0.11D + 0.13D * h3) * (0.55D + 0.45D * env));
            float spin = (float) ((life * 320.0D + h1 * 360.0D));
            BlockState clodState = (i % 4 == 0) ? palette.stone()
                    : (i % 3 == 0) ? palette.darkCore() : palette.subsoil();

            drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                    clodState, palette.samplePos(), wx, wy, wz,
                    sz * 1.15F, sz * 0.85F, sz, spin, spin * 0.72F, spin * 0.48F, centerLight);
        }
    }

    private static void renderTrailBerms(Minecraft mc, ClientLevel level,
                                         BlockRenderDispatcher dispatcher,
                                         ModelBlockRenderer modelRenderer,
                                         VertexConsumer consumer,
                                         PoseStack poses, Vec3 camera,
                                         RoamingAnomalyClientStore.ClientRoamingState state,
                                         EarthPalette palette, Vec3 headPos,
                                         float radius, long seed, boolean nearLod) {
        int count = state.trailSize();
        if (count < 2) {
            return;
        }
        int step = nearLod ? 1 : 2;
        double bermOffset = Math.max(0.42D, radius * 0.46D);

        for (int i = 1; i < count; i += step) {
            Vec3 prev = state.trailPoint(i - 1);
            Vec3 curr = state.trailPoint(i);
            if (curr.distanceToSqr(headPos) < 0.75D * 0.75D) {
                continue;
            }
            double dx = curr.x - prev.x;
            double dz = curr.z - prev.z;
            double segLen = Math.hypot(dx, dz);
            if (segLen < 0.08D || segLen > 4.5D) {
                continue;
            }
            float ageFrac = i / (float) Math.max(1, count - 1); // 0 = oldest, 1 = freshest
            float lifeScale = ageFrac * ageFrac;
            if (lifeScale < 0.08F) {
                continue;
            }

            double px = -dz / segLen;
            double pz = dx / segLen;
            float yawDeg = (float) Math.toDegrees(Math.atan2(-dx, dz));
            double g = sampleClampedGround(level, curr.x, curr.z, curr.y);
            int light = sampleSafeLight(level, curr.x, g + 0.35D, curr.z);

            // Left and right upturned dark earth berms flanking the freshly torn furrow.
            for (int side = -1; side <= 1; side += 2) {
                double h = hash01(seed ^ (i * 1931L), side + 5);
                double bx = curr.x + px * side * (bermOffset + (h - 0.5D) * 0.14D);
                double bz = curr.z + pz * side * (bermOffset + (h - 0.5D) * 0.14D);
                double bg = sampleClampedGround(level, bx, bz, g);
                float sx = (0.30F + 0.14F * (float) h) * (0.45F + 0.55F * lifeScale);
                float sy = (0.14F + 0.14F * lifeScale) * (0.85F + 0.30F * (float) h);
                float sz = (0.44F + 0.18F * (float) h) * (0.55F + 0.45F * lifeScale);
                BlockState bermBlock = ((i + side) % 3 == 0) ? palette.darkCore() : palette.subsoil();
                drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                        bermBlock, palette.samplePos(), bx, bg + sy * 0.22D, bz,
                        sx, sy, sz, yawDeg + (float) ((h - 0.5D) * 24.0D),
                        (float) ((h - 0.5D) * 14.0D), side * 24.0F, light);
            }

            // Dark churned centerline soil rubble inside the furrow on fresher segments.
            if (nearLod && (i & 1) == 0 && ageFrac > 0.35F) {
                double h = hash01(seed ^ (i * 7331L), 11);
                float rSize = (0.18F + 0.10F * (float) h) * lifeScale;
                drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                        palette.darkCore(), palette.samplePos(),
                        curr.x + (h - 0.5D) * 0.18D, g + rSize * 0.12D, curr.z + (h - 0.5D) * 0.18D,
                        rSize * 1.4F, rSize * 0.45F, rSize * 1.4F,
                        yawDeg + (float) (h * 90.0D), 6.0F, -8.0F, light);
            }
        }
    }

    private static void renderMoleEventSolid(Minecraft mc, ClientLevel level,
                                             BlockRenderDispatcher dispatcher,
                                             ModelBlockRenderer modelRenderer,
                                             VertexConsumer consumer,
                                             PoseStack poses, Vec3 camera,
                                             RoamingAnomalyClientStore.ClientRoamingEvent event,
                                             float age) {
        float clamped = Mth.clamp(age, 0.0F, 1.0F);
        float power = 1.0F - clamped;
        if (power <= 0.02F) {
            return;
        }
        Vec3 origin = event.pos();
        double gY = sampleClampedGround(level, origin.x, origin.z, origin.y);
        EarthPalette palette = sampleEarthPalette(level, origin.x, gY, origin.z);
        int light = sampleSafeLight(level, origin.x, gY + 1.0D, origin.z);
        long seed = event.anomalyId() * 7919L + event.createdTick() * 31L;

        Vec3 dir = event.dir();
        double dLen = Math.hypot(dir.x, dir.z);
        double fwdX = dLen > 1.0E-4D ? dir.x / dLen : 1.0D;
        double fwdZ = dLen > 1.0E-4D ? dir.z / dLen : 0.0D;
        double rightX = -fwdZ;
        double rightZ = fwdX;
        float headingDeg = (float) Math.toDegrees(Math.atan2(-fwdX, fwdZ));

        if (event.kind() == RoamingEventKind.ERUPT) {
            float easeOut = 1.0F - power * power;
            // Arching wall of real upturned terrain blocks breaking like an earth wave!
            for (int i = 0; i < 12; i++) {
                double frac = (i / 11.0D) - 0.5D;
                double side = frac * 2.2D;
                double advance = (0.30D + 1.55D * easeOut) * (1.0D - Math.abs(frac) * 0.42D);
                double crestY = 0.15D + (1.75D - Math.abs(frac) * 0.55D)
                        * Math.sin(Math.PI * Math.min(1.0D, clamped * 1.12D));
                double wx = origin.x + fwdX * advance + rightX * side;
                double wz = origin.z + fwdZ * advance + rightZ * side;
                float size = (0.42F + 0.18F * (1.0F - Math.abs((float) frac))) * (0.45F + 0.55F * power);
                BlockState state = (i % 3 == 0) ? palette.surface() : palette.subsoil();
                drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                        state, palette.samplePos(), wx, gY + Math.max(0.02D, crestY), wz,
                        size * 1.15F, size * 0.85F, size,
                        headingDeg, 32.0F + clamped * 95.0F, (float) frac * 40.0F, light);
            }

            // 24 soaring ballistic 3D soil clods & stones bursting upward and crashing down.
            for (int i = 0; i < 24; i++) {
                double h1 = hash01(seed, i * 19 + 1);
                double h2 = hash01(seed, i * 37 + 7);
                double h3 = hash01(seed, i * 67 + 13);
                double ang = (h1 - 0.5D) * 2.6D;
                double ca = Math.cos(ang), sa = Math.sin(ang);
                double vx = (fwdX * ca + rightX * sa) * (0.95D + 2.25D * h2);
                double vz = (fwdZ * ca + rightZ * sa) * (0.95D + 2.25D * h2);
                double wx = origin.x + vx * easeOut;
                double wz = origin.z + vz * easeOut;
                double peakY = 1.25D + 1.85D * h3;
                double wy = gY + Math.max(0.04D, 0.12D + peakY * (4.0D * clamped * (1.0D - clamped * 0.90D)));
                float size = (float) ((0.14D + 0.18D * h2) * (0.40D + 0.60D * power));
                float spin = clamped * (320.0F + 260.0F * (float) h1);
                BlockState state = (i % 4 == 0) ? palette.stone()
                        : (i % 3 == 0) ? palette.darkCore() : palette.subsoil();
                drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                        state, palette.samplePos(), wx, wy, wz,
                        size * 1.1F, size * 0.9F, size, spin, spin * 0.8F, spin * 0.6F, light);
            }
        } else if (event.kind() == RoamingEventKind.TELEGRAPH_PULSE) {
            float ease = 1.0F - power * power;
            for (int i = 0; i < 10; i++) {
                double h1 = hash01(seed, i * 23 + 5);
                double h2 = hash01(seed, i * 43 + 9);
                double spread = (h1 - 0.5D) * 1.45D;
                double dx = fwdX * Math.cos(spread) + rightX * Math.sin(spread);
                double dz = fwdZ * Math.cos(spread) + rightZ * Math.sin(spread);
                double dist = (0.35D + 1.25D * h2) * ease;
                double wy = gY + 0.14D + (0.65D + 0.55D * h2) * (4.0D * clamped * (1.0D - clamped));
                float size = (float) ((0.14D + 0.12D * h2) * (0.45D + 0.55D * power));
                float spin = clamped * 280.0F + (float) (h1 * 180.0D);
                BlockState state = (i % 3 == 0) ? palette.surface() : palette.subsoil();
                drawSolidChunk(mc, level, dispatcher, modelRenderer, consumer, poses, camera,
                        state, palette.samplePos(), origin.x + dx * dist, wy, origin.z + dz * dist,
                        size, size * 0.85F, size, spin, spin * 0.7F, 20.0F, light);
            }
        }
    }

    private static void drawSolidChunk(Minecraft mc, ClientLevel level,
                                       BlockRenderDispatcher dispatcher,
                                       ModelBlockRenderer modelRenderer,
                                       VertexConsumer consumer,
                                       PoseStack poses, Vec3 camera,
                                       BlockState state, BlockPos tintPos,
                                       double wx, double wy, double wz,
                                       float sx, float sy, float sz,
                                       float yawDeg, float pitchDeg, float rollDeg,
                                       int packedLight) {
        if (sx <= 0.02F || sy <= 0.02F || sz <= 0.02F) {
            return;
        }
        BakedModel model = dispatcher.getBlockModel(state);
        if (model == null) {
            return;
        }
        int tint = mc.getBlockColors().getColor(state, level, tintPos, 0);
        float r = tint < 0 ? 1.0F : ((tint >> 16) & 255) / 255.0F;
        float g = tint < 0 ? 1.0F : ((tint >> 8) & 255) / 255.0F;
        float b = tint < 0 ? 1.0F : (tint & 255) / 255.0F;

        poses.pushPose();
        try {
            poses.translate(wx - camera.x, wy - camera.y, wz - camera.z);
            poses.mulPose(Axis.YP.rotationDegrees(yawDeg));
            poses.mulPose(Axis.XP.rotationDegrees(pitchDeg));
            poses.mulPose(Axis.ZP.rotationDegrees(rollDeg));
            poses.scale(sx, sy, sz);
            poses.translate(-0.5D, -0.5D, -0.5D);
            modelRenderer.renderModel(poses.last(), consumer, state, model,
                    r, g, b, packedLight, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.cutout());
        } finally {
            poses.popPose();
        }
    }

    /** Samples the actual soft-earth terrain block beneath the Mole so upturned chunks match local Zone ground. */
    private static EarthPalette sampleEarthPalette(ClientLevel level, double x, double groundY, double z) {
        BlockPos pos = BlockPos.containing(x, groundY - 0.14D, z);
        if (!level.hasChunkAt(pos)) {
            return new EarthPalette(Blocks.COARSE_DIRT.defaultBlockState(),
                    Blocks.DIRT.defaultBlockState(),
                    Blocks.MUD.defaultBlockState(),
                    Blocks.COBBLESTONE.defaultBlockState(), pos);
        }
        BlockState below = level.getBlockState(pos);
        if (below.isAir()) {
            pos = pos.below();
            below = level.getBlockState(pos);
        }
        boolean soft = RoamingAnomalyPhysics.classifyBlockState(below) == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH;
        BlockState surface = soft && below.isSolidRender(level, pos)
                ? below
                : Blocks.COARSE_DIRT.defaultBlockState();
        BlockState subsoil;
        BlockState darkCore;
        BlockState stone;
        if (below.is(Blocks.SAND) || below.is(Blocks.RED_SAND)) {
            subsoil = below;
            darkCore = Blocks.COARSE_DIRT.defaultBlockState();
            stone = Blocks.GRAVEL.defaultBlockState();
        } else if (below.is(Blocks.MUD) || below.is(Blocks.MUDDY_MANGROVE_ROOTS)) {
            subsoil = Blocks.MUD.defaultBlockState();
            darkCore = Blocks.MUD.defaultBlockState();
            stone = Blocks.COARSE_DIRT.defaultBlockState();
        } else if (below.is(Blocks.GRAVEL)) {
            subsoil = Blocks.GRAVEL.defaultBlockState();
            darkCore = Blocks.COARSE_DIRT.defaultBlockState();
            stone = Blocks.COBBLESTONE.defaultBlockState();
        } else {
            subsoil = Blocks.COARSE_DIRT.defaultBlockState();
            darkCore = Blocks.MUD.defaultBlockState();
            stone = Blocks.COBBLESTONE.defaultBlockState();
        }
        return new EarthPalette(surface, subsoil, darkCore, stone, pos);
    }

    private static int sampleSafeLight(ClientLevel level, double x, double y, double z) {
        BlockPos pos = BlockPos.containing(x, y, z);
        if (!level.hasChunkAt(pos)) {
            return 0x00F000F0;
        }
        return LevelRenderer.getLightColor(level, pos);
    }

    private static Vec3 resolveHeading(RoamingAnomalyClientStore.ClientRoamingState state, long seed) {
        Vec3 vel = state.vel();
        double velLen = Math.hypot(vel.x, vel.z);
        if (velLen > 0.012D) {
            return new Vec3(vel.x / velLen, 0.0D, vel.z / velLen);
        }
        if (state.trailSize() >= 2) {
            Vec3 newest = state.trailPoint(state.trailSize() - 1);
            Vec3 older = state.trailPoint(Math.max(0, state.trailSize() - 3));
            double dx = newest.x - older.x;
            double dz = newest.z - older.z;
            double d = Math.hypot(dx, dz);
            if (d > 0.02D) {
                return new Vec3(dx / d, 0.0D, dz / d);
            }
        }
        double a = (Math.floorMod(seed, 3600L) / 3600.0D) * Math.PI * 2.0D;
        return new Vec3(Math.cos(a), 0.0D, Math.sin(a));
    }

    private static double sampleClampedGround(ClientLevel level, double x, double z, double refY) {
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
}
