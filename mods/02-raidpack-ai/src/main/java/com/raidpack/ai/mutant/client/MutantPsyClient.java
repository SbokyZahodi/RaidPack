package com.raidpack.ai.mutant.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.ai.mutant.PackMutantRules;
import com.raidpack.client.MutantPsyBridge;
import com.raidpack.client.PlayerDeathClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client sensory feedback for pack mutants:
 * <ul>
 *   <li>Pseudodog psy-defense: aiming at a living visible pseudodog triggers triple-vision,
 *       gentle reticle drift and a subtle low psy-hum so sniping the alpha takes effort.</li>
 *   <li>Bayun cat drowsiness: 2+ circling cats close by induce subtle heavy-eyelid darkening
 *       and slow horizon sway until dispersed.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MutantPsyClient {
    private static float psy, prevPsy;
    private static float drowsy, prevDrowsy;
    private static float time, prevTime;
    private static float psyPulse;
    private static float[] driftScratch = new float[2];
    private static PsyHumSound humSound;

    private MutantPsyClient() {}

    /** Triggered locally when a nearby pseudodog lets out a combat rally howl. */
    public static void pulsePsy(float amount) {
        psyPulse = Math.min(1.0F, Math.max(psyPulse, amount));
    }

    public static void reset() {
        psy = prevPsy = 0.0F;
        drowsy = prevDrowsy = 0.0F;
        time = prevTime = 0.0F;
        psyPulse = 0.0F;
        if (humSound != null) {
            Minecraft.getInstance().getSoundManager().stop(humSound);
            humSound = null;
        }
        MutantPsyBridge.reset();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !player.isAlive() || player.isSpectator()
                || player.getAbilities().invulnerable) {
            reset();
            return;
        }
        if (mc.isPaused()) return;

        prevPsy = psy;
        prevDrowsy = drowsy;
        prevTime = time;
        psyPulse = Math.max(0.0F, psyPulse - 0.055F);

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        double scanRange = PackMutantRules.PSEUDODOG_PSY_MAX_RANGE;
        AABB box = player.getBoundingBox().inflate(scanRange, 10.0D, scanRange);

        float bestPsyTarget = psyPulse;
        int nearbyCats = 0;
        double nearestCatDist = Double.POSITIVE_INFINITY;

        for (MutantEntity mutant : mc.level.getEntitiesOfClass(MutantEntity.class, box)) {
            if (!mutant.isAlive() || mutant.hasCorpse()) continue;
            String kind = MutantContent.kind(mutant.getType()).id();
            if ("pseudodog".equals(kind)) {
                Vec3 center = mutant.position().add(0.0D, mutant.getBbHeight() * 0.62D, 0.0D);
                Vec3 to = center.subtract(eye);
                double dist = to.length();
                if (dist > 0.3D && dist <= scanRange) {
                    double cos = look.dot(to.scale(1.0D / dist));
                    float candidate = PackMutantRules.pseudodogAimPsyTarget(dist, cos);
                    if (candidate > bestPsyTarget && hasLineOfSight(mc, player, eye, center)) {
                        bestPsyTarget = candidate;
                    }
                }
            } else if ("cat".equals(kind) && (mutant.isRunning() || mutant.isAttacking()
                    || mutant.motionSpeed(1.0F) > 0.08F)) {
                double dist = player.distanceTo(mutant);
                if (dist <= PackMutantRules.CAT_BAYUN_RANGE) {
                    Vec3 center = mutant.position().add(0.0D, mutant.getBbHeight() * 0.55D, 0.0D);
                    if (hasLineOfSight(mc, player, eye, center)) {
                        nearbyCats++;
                        if (dist < nearestCatDist) nearestCatDist = dist;
                    }
                }
            }
        }

        float targetDrowsy = PackMutantRules.bayunDrowsyTarget(nearbyCats, nearestCatDist);
        psy += (bestPsyTarget - psy) * (bestPsyTarget > psy ? 0.24F : 0.14F);
        if (psy < 0.004F && bestPsyTarget == 0.0F) psy = 0.0F;
        drowsy += (targetDrowsy - drowsy) * (targetDrowsy > drowsy ? 0.06F : 0.12F);
        if (drowsy < 0.004F && targetDrowsy == 0.0F) drowsy = 0.0F;

        if (psy > 0.004F || drowsy > 0.004F) {
            time += 1.0F;
        } else {
            time = 0.0F;
        }

        // Gentle reticle drift when actively aiming at a pseudodog (only while in live gameplay).
        if (psy > 0.18F && mc.screen == null) {
            float scale = mc.options.screenEffectScale().get().floatValue();
            if (scale > 0.05F) {
                PackMutantRules.psyAimDrift(psy, time, driftScratch);
                player.setYRot(player.getYRot() + driftScratch[0] * scale);
                player.setXRot(Mth.clamp(player.getXRot() + driftScratch[1] * scale, -89.0F, 89.0F));
            }
        }

        if (psy > 0.14F) {
            if (humSound == null || humSound.isStopped()) {
                humSound = new PsyHumSound();
                mc.getSoundManager().play(humSound);
            }
        } else if (humSound != null && !humSound.isStopped() && psy < 0.04F) {
            mc.getSoundManager().stop(humSound);
            humSound = null;
        }

        MutantPsyBridge.publish(prevPsy, psy, prevDrowsy, drowsy, prevTime, time);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (PlayerDeathClient.isDying()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        float partial = (float) event.getPartialTick();
        float p = Mth.lerp(partial, prevPsy, psy);
        float d = Mth.lerp(partial, prevDrowsy, drowsy);
        if (p + d < 0.01F) return;
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0.01F) return;
        float t = Mth.lerp(partial, prevTime, time);
        float roll = (float) (Math.sin(t * 0.25D) * p * 1.45D + Math.sin(t * 0.11D) * d * 1.15D);
        float pitch = (float) (Math.cos(t * 0.31D) * p * 0.55D + Math.sin(t * 0.09D) * d * 0.45D);
        event.setRoll(event.getRoll() + roll * scale);
        event.setPitch(event.getPitch() + pitch * scale);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static boolean hasLineOfSight(Minecraft mc, LocalPlayer player, Vec3 from, Vec3 to) {
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS;
    }

    private static final class PsyHumSound extends AbstractTickableSoundInstance {
        PsyHumSound() {
            super(ExampleMod.COMBAT_EAR_RING.get(), SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = Attenuation.NONE;
            pitch = 0.62F;
            volume = 0.01F;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || !mc.player.isAlive() || psy < 0.03F) {
                stop();
                return;
            }
            volume = Mth.clamp(psy * 0.14F, 0.01F, 0.15F);
            pitch = 0.58F + 0.10F * (float) Math.sin(time * 0.22D);
        }
    }
}
