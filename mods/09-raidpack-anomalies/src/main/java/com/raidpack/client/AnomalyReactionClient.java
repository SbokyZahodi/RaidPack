package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyParticles;
import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.anomalies.AnomalyReactionMotion.Cue;
import com.raidpack.anomalies.AnomalyReactionMotion.Frame;
import com.raidpack.anomalies.AnomalyReactionMotion.Kind;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client-side per-player controller for anomaly hit reactions: ticks spring states
 * once per client tick, drives bounded camera response, and emits single-fire particles
 * at slap/fling/touchdown choreography cues.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyReactionClient {
    private static final Map<Integer, AnomalyReactionMotion.State> STATES = new HashMap<>();
    private static ClientLevel trackedLevel;

    private AnomalyReactionClient() {
    }

    /** Invoked on client thread from {@link com.raidpack.network.AnomalyReactionPacket}. */
    public static void onReaction(int entityId, String typeId, byte phaseCode) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        AnomalyType type = AnomalyType.fromId(typeId);
        Kind kind = Kind.fromAnomalyType(type);
        if (kind == null) {
            return;
        }
        Entity entity = mc.level.getEntity(entityId);
        if (!(entity instanceof AbstractClientPlayer player) || !player.isAlive()) {
            return;
        }
        if (player == mc.player && PlayerDeathClient.isDying()) {
            return;
        }
        trackedLevel = mc.level;
        STATES.computeIfAbsent(entityId, ignored -> new AnomalyReactionMotion.State())
                .trigger(kind, phaseCode);
    }

    public static boolean isActive(Player player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        AnomalyReactionMotion.State state = STATES.get(player.getId());
        return state != null && state.isActive();
    }

    public static boolean hasAnyActive() {
        return !STATES.isEmpty();
    }

    /** True while the local player's camera is spinning inside a Carousel vortex (suppresses stationary FPM torso). */
    public static boolean shouldSuppressFirstPersonBody() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive()) {
            return false;
        }
        AnomalyReactionMotion.State state = STATES.get(mc.player.getId());
        if (state == null || !state.isActive()) {
            return false;
        }
        if (state.kind() == Kind.CAROUSEL) {
            return true;
        }
        Frame frame = state.sample(1.0F);
        return frame != null && Math.abs(frame.camera().spinYawDeg()) > 1.0F;
    }

    public static Frame sample(Player player, float partialTick) {
        if (player == null || !player.isAlive()) {
            return null;
        }
        AnomalyReactionMotion.State state = STATES.get(player.getId());
        if (state == null || !state.isActive()) {
            return null;
        }
        return state.sample(partialTick);
    }

    static Map<Integer, AnomalyReactionMotion.State> states() {
        return STATES;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            clear();
            return;
        }
        if (trackedLevel != null && trackedLevel != mc.level) {
            clear();
        }
        if (mc.isPaused() || STATES.isEmpty()) {
            return;
        }

        Iterator<Map.Entry<Integer, AnomalyReactionMotion.State>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, AnomalyReactionMotion.State> entry = it.next();
            Entity entity = mc.level.getEntity(entry.getKey());
            if (!(entity instanceof AbstractClientPlayer player)
                    || !player.isAlive()
                    || player.isSpectator()
                    || (player == mc.player && PlayerDeathClient.isDying())) {
                entry.getValue().reset();
                it.remove();
                continue;
            }
            AnomalyReactionMotion.State state = entry.getValue();
            Cue cue = state.tick(player.onGround(), player.getDeltaMovement().y, player.isAlive());
            if (cue != Cue.NONE) {
                emitCueParticles(mc.level, player, cue);
            }
            emitAmbientParticles(mc.level, player, state);
            if (!state.isActive()) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || PlayerDeathClient.isDying()) {
            return;
        }
        Frame frame = sample(mc.player, (float) event.getPartialTick());
        if (frame == null || frame.camera().weight() <= 0.004F) {
            return;
        }
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0.0F) {
            return;
        }
        var cam = frame.camera();
        event.setPitch(event.getPitch() + Mth.clamp(cam.pitchDeg(), -6.5F, 6.5F) * scale);
        event.setYaw(event.getYaw() + Mth.clamp(cam.yawDeg(), -4.0F, 4.0F) * scale + cam.spinYawDeg());
        event.setRoll(event.getRoll() + Mth.clamp(cam.rollDeg(), -11.0F, 11.0F) * scale);
    }

    @SubscribeEvent
    public static void onFireScreenOverlay(RenderBlockScreenEffectEvent event) {
        if (event.getOverlayType() != RenderBlockScreenEffectEvent.OverlayType.FIRE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        AnomalyReactionMotion.State state = STATES.get(mc.player.getId());
        if (state != null && state.isActive() && state.kind() == Kind.ZHARKA) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    public static void clear() {
        STATES.clear();
        trackedLevel = null;
    }

    private static void emitCueParticles(ClientLevel level, AbstractClientPlayer player, Cue cue) {
        double yawRad = Math.toRadians(player.yBodyRot);
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        switch (cue) {
            case ZHARKA_SLAP_RIGHT_CHEST, ZHARKA_SLAP_LEFT_ARM, ZHARKA_SLAP_THIGHS -> {
                // Visual body-fire particles removed per user feedback; animation reads cleanly on its own.
            }
            case KISSEL_FLING_LEFT -> spawnBurst(level, AnomalyParticles.TOXIC,
                    px + fwdX * 0.35D - rightX * 0.32D, py + 1.05D, pz + fwdZ * 0.35D - rightZ * 0.32D,
                    7, -rightX * 0.14D + fwdX * 0.08D, 0.04D, -rightZ * 0.14D + fwdZ * 0.08D, 0.06D);
            case KISSEL_FLING_RIGHT -> spawnBurst(level, AnomalyParticles.TOXIC,
                    px + fwdX * 0.35D + rightX * 0.32D, py + 1.05D, pz + fwdZ * 0.35D + rightZ * 0.32D,
                    7, rightX * 0.14D + fwdX * 0.08D, 0.04D, rightZ * 0.14D + fwdZ * 0.08D, 0.06D);
            case KISSEL_FLING_BOTH -> {
                spawnBurst(level, AnomalyParticles.TOXIC,
                        px + fwdX * 0.35D + rightX * 0.30D, py + 0.95D, pz + fwdZ * 0.35D + rightZ * 0.30D,
                        5, rightX * 0.12D + fwdX * 0.08D, -0.02D, rightZ * 0.12D + fwdZ * 0.08D, 0.06D);
                spawnBurst(level, AnomalyParticles.TOXIC,
                        px + fwdX * 0.35D - rightX * 0.30D, py + 0.95D, pz + fwdZ * 0.35D - rightZ * 0.30D,
                        5, -rightX * 0.12D + fwdX * 0.08D, -0.02D, -rightZ * 0.12D + fwdZ * 0.08D, 0.06D);
            }
            case LANDING_DUST -> spawnBurst(level, AnomalyParticles.DUST,
                    px, py + 0.08D, pz, 10, 0.0D, 0.04D, 0.0D, 0.12D);
            default -> {
            }
        }
    }

    private static void emitAmbientParticles(ClientLevel level, AbstractClientPlayer player,
                                             AnomalyReactionMotion.State state) {
        Kind kind = state.kind();
        if (kind == null) {
            return;
        }
        int tick = state.ageTicks();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        if (kind == Kind.KISSEL && tick % 4 == 0 && tick < 44) {
            spawnBurst(level, AnomalyParticles.TOXIC, px, py + 0.95D, pz, 1, 0.0D, -0.03D, 0.0D, 0.04D);
        }
    }

    private static void spawnBurst(ClientLevel level, String particleName,
                                   double x, double y, double z, int count,
                                   double vx, double vy, double vz, double spread) {
        SimpleParticleType type = AnomalyParticles.get(particleName);
        if (type == null) {
            return;
        }
        var rng = level.random;
        for (int i = 0; i < count; i++) {
            level.addParticle(type,
                    x + (rng.nextDouble() - 0.5D) * 0.22D,
                    y + (rng.nextDouble() - 0.5D) * 0.22D,
                    z + (rng.nextDouble() - 0.5D) * 0.22D,
                    vx + (rng.nextDouble() - 0.5D) * spread,
                    vy + (rng.nextDouble() - 0.3D) * spread,
                    vz + (rng.nextDouble() - 0.5D) * spread);
        }
    }
}
