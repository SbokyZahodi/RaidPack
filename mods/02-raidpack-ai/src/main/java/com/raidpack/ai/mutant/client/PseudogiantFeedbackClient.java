package com.raidpack.ai.mutant.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.ai.mutant.PseudogiantFeedbackPacket;
import com.raidpack.ai.mutant.PseudogiantRules;
import com.raidpack.client.CombatShakeClient;
import com.raidpack.client.HeadImpactClient;
import com.raidpack.client.PlayerDeathClient;
import com.raidpack.combat.CombatImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Client-side seismic presentation for pseudogiants: ground shockwave rumble,
 * heavy charging footsteps that shake the camera nearby, and concussion feedback.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class PseudogiantFeedbackClient {
    private static final float RUMBLE_DECAY = 0.84F;
    private static final float PULSE_DECAY = 0.72F;
    private static final Map<Integer, Long> LAST_STEP_TICK = new HashMap<>();

    private static float rumble;
    private static float prevRumble;
    private static float stepPulse;
    private static float prevStepPulse;
    private static float phase;
    private static float prevPhase;

    private PseudogiantFeedbackClient() {}

    public static void accept(PseudogiantFeedbackPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        double dx = mc.player.getX() - packet.x();
        double dy = mc.player.getY() - packet.y();
        double dz = mc.player.getZ() - packet.z();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float intensity = PseudogiantRules.shakeIntensity(dist, packet.radius(), packet.strength());
        if (intensity > 0.01F) {
            rumble = Math.min(1.5F, Math.max(rumble, intensity) + intensity * 0.35F);
        }
        if (packet.concussion() > 0.04F) {
            HeadImpactClient.addHit(packet.concussion());
            CombatImpact.Punch punch = CombatImpact.punch(
                    (float) (packet.x() - mc.player.getX()),
                    (float) (packet.z() - mc.player.getZ()),
                    mc.player.getYRot(),
                    Math.min(1.0F, packet.concussion()));
            CombatShakeClient.addPunch(punch);
        }
        if (dist <= packet.radius() + 6.0D) {
            float volScale = (float) Mth.clamp(1.0D - dist / (packet.radius() + 6.0D), 0.12D, 1.0D);
            switch (packet.kind()) {
                case PseudogiantFeedbackPacket.KIND_SLAM -> {
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE,
                            1.55F * volScale, 0.50F + mc.level.random.nextFloat() * 0.08F, false);
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.RAVAGER_STUNNED, SoundSource.HOSTILE,
                            0.95F * volScale, 0.52F, false);
                }
                case PseudogiantFeedbackPacket.KIND_WALL_CRASH -> {
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE,
                            1.25F * volScale, 0.48F, false);
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE,
                            0.75F * volScale, 0.45F, false);
                }
                case PseudogiantFeedbackPacket.KIND_TRAMPLE -> {
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.IRON_GOLEM_DAMAGE, SoundSource.HOSTILE,
                            1.15F * volScale, 0.55F, false);
                }
                case PseudogiantFeedbackPacket.KIND_ROAR -> {
                    mc.level.playLocalSound(packet.x(), packet.y(), packet.z(),
                            SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE,
                            0.90F * volScale, 0.54F, false);
                }
                case PseudogiantFeedbackPacket.KIND_PSY_HOWL -> {
                    if (intensity > 0.05F) {
                        MutantPsyClient.pulsePsy(Math.min(0.85F, intensity));
                    }
                }
                default -> { }
            }
        }
    }

    public static void reset() {
        rumble = prevRumble = 0.0F;
        stepPulse = prevStepPulse = 0.0F;
        phase = prevPhase = 0.0F;
        LAST_STEP_TICK.clear();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }
        if (mc.isPaused()) return;
        prevRumble = rumble;
        prevStepPulse = stepPulse;
        prevPhase = phase;
        rumble *= RUMBLE_DECAY;
        stepPulse *= PULSE_DECAY;
        if (rumble < 0.004F) rumble = 0.0F;
        if (stepPulse < 0.004F) stepPulse = 0.0F;
        if (rumble > 0.0F || stepPulse > 0.0F) {
            phase += 1.0F;
        } else {
            phase = 0.0F;
        }

        // Heavy footsteps from nearby charging/running pseudogiants shake the ground rhythmically.
        long now = mc.level.getGameTime();
        double range = PseudogiantRules.STEP_SHAKE_RANGE;
        AABB box = mc.player.getBoundingBox().inflate(range, 8.0D, range);
        for (MutantEntity mutant : mc.level.getEntitiesOfClass(MutantEntity.class, box)) {
            if (!mutant.isAlive() || mutant.hasCorpse() || !mutant.onGround()) continue;
            if (!"pseudogigant".equals(MutantContent.kind(mutant.getType()).id())) continue;
            float speed = mutant.motionSpeed(1.0F);
            if (speed < 0.19F) continue;
            int interval = speed >= 0.30F ? 7 : 10;
            long prev = LAST_STEP_TICK.getOrDefault(mutant.getId(), Long.MIN_VALUE);
            if (now - prev < interval) continue;
            LAST_STEP_TICK.put(mutant.getId(), now);
            double dist = mc.player.distanceTo(mutant);
            float base = speed >= 0.30F ? 0.55F : 0.32F;
            float stepShake = PseudogiantRules.shakeIntensity(dist, range, base);
            if (stepShake > 0.015F) {
                stepPulse = Math.min(0.85F, Math.max(stepPulse, stepShake));
                float vol = (float) Mth.clamp((1.0D - dist / range) * (speed >= 0.30F ? 1.10D : 0.72D), 0.08D, 1.15D);
                mc.level.playLocalSound(mutant.getX(), mutant.getY(), mutant.getZ(),
                        SoundEvents.RAVAGER_STEP, SoundSource.HOSTILE,
                        vol, 0.52F + mc.level.random.nextFloat() * 0.08F, false);
            }
        }
        if ((now & 63L) == 0L && !LAST_STEP_TICK.isEmpty()) {
            LAST_STEP_TICK.entrySet().removeIf(e -> now - e.getValue() > 120L);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (PlayerDeathClient.isDying()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        float partial = (float) event.getPartialTick();
        float r = Mth.lerp(partial, prevRumble, rumble);
        float s = Mth.lerp(partial, prevStepPulse, stepPulse);
        if (r + s < 0.004F) return;
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0.01F) return;
        double t = Mth.lerp(partial, prevPhase, phase);
        float pitch = (float) (Math.sin(t * 2.45D) * r * 3.2D + Math.sin(t * 2.9D) * s * 1.4D);
        float yaw = (float) (Math.cos(t * 1.95D) * r * 2.0D + Math.cos(t * 2.3D) * s * 0.65D);
        float roll = (float) (Math.sin(t * 2.15D + 0.9D) * r * 2.6D + Math.sin(t * 2.6D) * s * 0.85D);
        event.setPitch(event.getPitch() + Mth.clamp(pitch, -5.5F, 5.5F) * scale);
        event.setYaw(event.getYaw() + Mth.clamp(yaw, -3.5F, 3.5F) * scale);
        event.setRoll(event.getRoll() + Mth.clamp(roll, -4.5F, 4.5F) * scale);
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (PlayerDeathClient.isDying()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || !event.usedConfiguredFov()) return;
        float partial = (float) event.getPartialTick();
        float r = Mth.lerp(partial, prevRumble, rumble);
        if (r < 0.02F) return;
        float scale = mc.options.screenEffectScale().get().floatValue();
        event.setFOV(event.getFOV() + r * 2.2F * scale);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }
}
