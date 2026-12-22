package com.raidpack.anomalies.roaming;

import com.raidpack.network.RoamingAnomalyEventPacket;
import com.raidpack.network.RoamingAnomalySyncPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Framework-free regression checks for the shared roaming predator anomaly core:
 * surface conductivity, footstep vibration sensing, billiard-ball wall reflection,
 * wall sliding, type/phase resolution, and network packet round-trips.
 */
public final class RoamingAnomalyCoreTest {
    private RoamingAnomalyCoreTest() {
    }

    public static void main(String[] args) {
        testTypeResolution();
        testSurfaceClassification();
        testFootstepSignalRules();
        testHorizontalReflectionAndSlide();
        testGroundDropFallback();
        testSyncAndEventPackets();
        System.out.println("RoamingAnomalyCoreTest passed.");
    }

    private static void testTypeResolution() {
        check(RoamingAnomalyType.fromId("katun") == RoamingAnomalyType.KATUN, "katun id");
        check(RoamingAnomalyType.fromId("ball_lightning") == RoamingAnomalyType.BALL_LIGHTNING, "ball_lightning id");
        check(RoamingAnomalyType.fromId("mole") == RoamingAnomalyType.MOLE, "mole id");
        check(RoamingAnomalyType.fromId("vortex") == RoamingAnomalyType.VORTEX, "vortex id");
        check(RoamingAnomalyType.resolveRegionType("roaming_katun") == RoamingAnomalyType.KATUN, "roaming region");
        check(RoamingAnomalyType.resolveRegionType("predator_mole") == RoamingAnomalyType.MOLE, "predator region");
        check(RoamingAnomalyType.resolveRegionType("anomaly_electra") == null, "static anomaly must not resolve");
    }

    private static void testSurfaceClassification() {
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:grass_block")
                == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH, "grass must be soft");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:dirt")
                == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH, "dirt must be soft");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:sand")
                == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH, "sand must be soft");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:gravel")
                == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH, "gravel must be soft");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:mud")
                == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH, "mud must be soft");

        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:stone")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "stone must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:oak_planks")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "planks must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:gray_concrete")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "concrete must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("framedblocks:framed_slope")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "framed roof/slope must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("raidpack:asphalt_road")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "asphalt must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:snow")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "STALKER asphalt snow block must be hard");
        check(RoamingAnomalyPhysics.classifyBlockId("minecraft:clay")
                == RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, "STALKER damp concrete clay block must be hard");
    }

    private static void testFootstepSignalRules() {
        // Still on soft ground => zero signal
        check(PlayerMovementTracker.computeFootstepSignal(
                0.0D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH) == 0.0F,
                "Standing still must emit 0 footsteps");
        // Sprinting on stone/planks => zero signal
        check(PlayerMovementTracker.computeFootstepSignal(
                0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.HARD_COVER) == 0.0F,
                "Running on hard cover must emit 0 footsteps");
        // Airborne over dirt => zero signal
        check(PlayerMovementTracker.computeFootstepSignal(
                0.28D, false, true, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH) == 0.0F,
                "Airborne must emit 0 footsteps");
        // Walking on soft ground => strong readable signal
        float walk = PlayerMovementTracker.computeFootstepSignal(
                0.215D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        float sprint = PlayerMovementTracker.computeFootstepSignal(
                0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        float land = PlayerMovementTracker.computeFootstepSignal(
                0.0D, true, false, false, true, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        check(walk > 0.65F && walk <= 1.0F, "Walking on dirt should be clearly sensed, got " + walk);
        check(sprint >= walk && sprint >= 0.85F, "Sprinting should be stronger than walking");
        check(land == 1.0F, "Landing impact on dirt should spike to 1.0");
    }

    private static void testHorizontalReflectionAndSlide() {
        // 45-degree billiard bounce off a wall with normal (-1, 0, 0)
        Vec3 in = new Vec3(0.5D, 0.0D, 0.5D);
        Vec3 normal = new Vec3(-1.0D, 0.0D, 0.0D);
        Vec3 out = RoamingAnomalyPhysics.reflectHorizontal(in, normal, 0.96D);
        check(Math.abs(out.x - (-0.48D)) < 1.0E-6D, "Reflected X should invert");
        check(Math.abs(out.z - 0.48D) < 1.0E-6D, "Reflected Z should preserve tangential sign");

        Vec3 slide = RoamingAnomalyPhysics.slideHorizontal(in, normal);
        check(Math.abs(slide.x) < 1.0E-6D && Math.abs(slide.z - 0.5D) < 1.0E-6D,
                "Wall slide should project out normal component");
    }

    private static void testGroundDropFallback() {
        // Off a roof at Y=78 over a courtyard at Y=64 (14-block drop beyond AnomalyGround.SEARCH=4).
        double dropped = RoamingAnomalyPhysics.descendToSupport(78.0D, -64, 64,
                y -> y == 63 ? 1.0D : Double.NEGATIVE_INFINITY);
        check(Math.abs(dropped - 64.0D) < 1.0E-6D,
                "Airborne roaming anomaly should descend to courtyard at Y=64, got " + dropped);

        // Slab support at Y=70.5
        double slab = RoamingAnomalyPhysics.descendToSupport(78.0D, -64, 64,
                y -> y == 70 ? 0.5D : Double.NEGATIVE_INFINITY);
        check(Math.abs(slab - 70.5D) < 1.0E-6D,
                "Should respect partial collision top, got " + slab);

        // Empty void within maxDrop keeps refY safely.
        double fallback = RoamingAnomalyPhysics.descendToSupport(78.0D, -64, 8,
                y -> Double.NEGATIVE_INFINITY);
        check(Math.abs(fallback - 78.0D) < 1.0E-6D,
                "Empty column within maxDrop should keep refY, got " + fallback);
    }

    private static void testSyncAndEventPackets() {
        RoamingAnomalySyncPacket.Entry entry = new RoamingAnomalySyncPacket.Entry(
                42, RoamingAnomalyType.KATUN.ordinal(),
                100.5D, 65.25D, -210.75D,
                0.35F, 0.0F, -0.22F,
                1.35F, RoamingPhase.HUNT.ordinal(),
                18, 42, 0.88F, 0.64F, 2, 777, 123456789L);
        RoamingAnomalySyncPacket sync = new RoamingAnomalySyncPacket("minecraft:overworld", 98765L, List.of(entry));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        RoamingAnomalySyncPacket.encode(sync, buf);
        RoamingAnomalySyncPacket decoded = RoamingAnomalySyncPacket.decode(buf);
        check("minecraft:overworld".equals(decoded.dimensionId()), "sync dim");
        check(decoded.serverGameTime() == 98765L, "sync gameTime");
        check(decoded.entries().size() == 1, "sync size");
        RoamingAnomalySyncPacket.Entry d = decoded.entries().get(0);
        check(d.id() == 42 && d.typeOrdinal() == RoamingAnomalyType.KATUN.ordinal()
                && d.phaseOrdinal() == RoamingPhase.HUNT.ordinal()
                && d.auxCounter() == 2 && d.targetEntityId() == 777
                && Math.abs(d.secondaryMetric() - 0.64F) < 1.0E-5F, "sync entry fields");

        RoamingAnomalyEventPacket evt = new RoamingAnomalyEventPacket(
                42, RoamingAnomalyType.VORTEX.ordinal(), RoamingEventKind.THROW.ordinal(),
                12.5D, 70.0D, -4.25D, 0.8F, 0.4F, -0.4F, 1.0F);
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        RoamingAnomalyEventPacket.encode(evt, buf2);
        RoamingAnomalyEventPacket decodedEvt = RoamingAnomalyEventPacket.decode(buf2);
        check(decodedEvt.anomalyId() == 42
                && decodedEvt.typeOrdinal() == RoamingAnomalyType.VORTEX.ordinal()
                && decodedEvt.eventOrdinal() == RoamingEventKind.THROW.ordinal()
                && Math.abs(decodedEvt.strength() - 1.0F) < 1.0E-5F, "event packet fields");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Check failed: " + message);
        }
    }
}
