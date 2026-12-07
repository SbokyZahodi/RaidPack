package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.BlackHoleCapturePacket;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Per-victim capture survives leaving the contact footprint, but never a world change. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BlackHoleCapture {
    public static final int CAPTURE_TICKS = 40;
    private record Capture(LivingEntity victim, ServerLevel level, AnomalyInstance field,
                           Vec3 entry, long started) { }
    private static final Map<UUID, Capture> ACTIVE = new HashMap<>();

    private BlackHoleCapture() { }

    public static void start(ServerLevel level, AnomalyInstance field, LivingEntity victim) {
        if (victim instanceof ServerPlayer player && (player.isCreative() || player.isSpectator())) return;
        if (ACTIVE.containsKey(victim.getUUID())) return;
        victim.stopRiding();
        ACTIVE.put(victim.getUUID(), new Capture(victim, level, field, victim.position(), level.getGameTime()));
        signal(victim, true);
    }

    /** A temporary event field cannot keep pulling or damage a victim after it disappears. */
    public static void cancel(ServerLevel level, List<AnomalyInstance> fields) {
        var it = ACTIVE.values().iterator();
        while (it.hasNext()) {
            Capture capture = it.next();
            if (capture.level != level || !fields.contains(capture.field)) continue;
            if (capture.victim.isAlive() && !capture.victim.isRemoved() && capture.victim.level() == level) {
                motion(capture.victim, Vec3.ZERO);
            }
            signal(capture.victim, false);
            it.remove();
        }
    }

    private static void signal(LivingEntity victim, boolean active) {
        if (victim instanceof ServerPlayer player) {
            ModNetworking.sendToPlayer(player, new BlackHoleCapturePacket(active));
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        var it = ACTIVE.values().iterator();
        while (it.hasNext()) {
            Capture capture = it.next();
            if (capture.level != level) continue;
            LivingEntity victim = capture.victim;
            if (!victim.isAlive() || victim.isRemoved() || victim.level() != level
                    || victim.isSpectator() || victim instanceof ServerPlayer player && player.isCreative()) {
                signal(victim, false);
                it.remove();
                continue;
            }
            long age = level.getGameTime() - capture.started;
            if (age >= CAPTURE_TICKS) {
                Vec3 destination = destination(capture);
                // Resolve the transfer before lethal damage so the death position is consistent.
                if (destination != null) victim.teleportTo(destination.x, destination.y, destination.z);
                motion(victim, Vec3.ZERO);
                victim.fallDistance = 0;
                victim.hurt(new AnomalyImpactDamage(level), capture.field.type().damage());
                signal(victim, false);
                it.remove();
                continue;
            }
            Vec3 center = capture.field.center();
            Vec3 delta = new Vec3(center.x - victim.getX(), 0, center.z - victim.getZ());
            double speed = Math.min(delta.length() * 0.35, 0.18 + age * 0.009);
            Vec3 pull = delta.lengthSqr() > 0.0001 ? delta.normalize().scale(speed) : Vec3.ZERO;
            Vec3 current = victim.getDeltaMovement();
            motion(victim, new Vec3(current.x * 0.25 + pull.x, Math.min(0, current.y), current.z * 0.25 + pull.z));
            victim.fallDistance = 0;
        }
    }

    private static void motion(LivingEntity victim, Vec3 velocity) {
        victim.setDeltaMovement(velocity);
        victim.hasImpulse = true;
        if (victim instanceof ServerPlayer player) player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    /** Search a randomized annulus around the original contact, never around the pulled position. */
    private static Vec3 destination(Capture capture) {
        ServerLevel level = capture.level;
        var hazards = AnomalyManager.hazardRegions(level).stream()
                .filter(region -> AnomalyType.resolve(region.type(), region.id()) != null).toList();
        var spawned = AnomalyZoneSpawner.activeInstances(level.dimension().location().toString());
        double offset = level.random.nextDouble() * Math.PI * 2;
        for (int ring = 0; ring <= 10; ring++) {
            double radius = 5 + ring * 0.5;
            for (int step = 0; step < 64; step++) {
                double angle = offset + step * Math.PI * 2 / 64;
                double x = capture.entry.x + Math.cos(angle) * radius;
                double z = capture.entry.z + Math.sin(angle) * radius;
                BlockPos column = BlockPos.containing(x, capture.entry.y, z);
                if (!level.hasChunkAt(column)) continue;
                double y = AnomalyGround.surface(level, x, z, capture.entry.y);
                Vec3 target = new Vec3(x, y + 0.02, z);
                double distance = target.distanceTo(capture.entry);
                if (distance < 5 || distance > 10) continue;
                AABB box = capture.victim.getBoundingBox().move(target.subtract(capture.victim.position()));
                BlockPos support = BlockPos.containing(x, y - 0.01, z);
                var state = level.getBlockState(support);
                if (!level.getWorldBorder().isWithinBounds(box)
                        || state.getCollisionShape(level, support).isEmpty()
                        || !level.getFluidState(support).isEmpty()
                        || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                        || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS)
                        || !level.noCollision(capture.victim, box) || level.containsAnyLiquid(box)
                        || level.getBlockStates(box).anyMatch(block -> block.is(Blocks.FIRE)
                                || block.is(Blocks.SOUL_FIRE) || block.is(Blocks.SWEET_BERRY_BUSH))) continue;
                if (AnomalyGround.touches(capture.field, level, box)) continue;
                boolean hazardous = hazards.stream().anyMatch(region -> AnomalyGround.touches(
                        new AnomalyInstance(region, AnomalyType.resolve(region.type(), region.id())), level, box));
                if (!hazardous && spawned.stream().noneMatch(field -> AnomalyGround.touches(field, level, box))) return target;
            }
        }
        // An enclosed site may have no valid landing. Never force a victim inside blocks.
        return null;
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { ACTIVE.clear(); }
}
