package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Distinct contact reactions, bounded when several fields overlap. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyShakeClient {
    private AnomalyShakeClient() { }
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        float partial = (float) event.getPartialTick();
        double t = (mc.level.getGameTime() % 24000) + partial;
        float pitch = 0, yaw = 0, roll = 0;
        for (AnomalyType type : AnomalyType.values()) {
            float hit = AnomalyOverlayRenderer.impact(type, partial);
            float pressure = AnomalyOverlayRenderer.exposure(type, partial);
            float power = hit * hit * AnomalyPresentation.profile(type).shake();
            switch (type) {
                case ELECTRA -> {
                    pitch += power * Math.sin(t * 3.1) * 3.5;
                    yaw += power * Math.cos(t * 2.7) * 2.4;
                    roll += power * Math.sin(t * 3.7) * 2.0;
                }
                case TRAMPOLINE -> pitch -= power * 4.5;
                case CAROUSEL, BLACKHOLE -> {
                    roll += (power * 2.8 + pressure * 0.65) * Math.sin(t * 0.22);
                    yaw += power * Math.sin(t * 0.37) * 1.8;
                    pitch += power * Math.cos(t * 0.29);
                }
                case LIGHTER -> pitch += power * 3.2 + pressure * 0.15 * Math.sin(t * 1.3);
                case KISSEL, STEAM -> {
                    pitch += power * Math.sin(t * 0.9) * 1.6;
                    roll += pressure * Math.sin(t * 0.12) * 0.3;
                }
            }
        }
        float scale = mc.options.screenEffectScale().get().floatValue();
        float[] extra = new float[3];
        com.raidpack.client.roaming.RoamingAnomalyFeedbackClient.addCameraAngles(t, partial, scale, extra);
        event.setPitch(event.getPitch() + Mth.clamp(pitch, -4, 4) * scale + extra[0]);
        event.setYaw(event.getYaw() + Mth.clamp(yaw, -3, 3) * scale + extra[1]);
        event.setRoll(event.getRoll() + Mth.clamp(roll, -3, 3) * scale + extra[2]);
    }
    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || !event.usedConfiguredFov()) return;
        float amount = 0;
        for (AnomalyType type : AnomalyType.values()) {
            float hit = AnomalyOverlayRenderer.impact(type, (float) event.getPartialTick());
            float candidate = hit * hit * AnomalyPresentation.profile(type).fov();
            if (Math.abs(candidate) > Math.abs(amount)) amount = candidate;
        }
        float screenScale = mc.options.screenEffectScale().get().floatValue();
        float roamingFov = com.raidpack.client.roaming.RoamingAnomalyFeedbackClient.fovOffset(
                (float) event.getPartialTick(), screenScale);
        event.setFOV(event.getFOV() + amount * screenScale + roamingFov);
    }
}