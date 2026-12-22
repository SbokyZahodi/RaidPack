package com.raidpack.client.roaming;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Bounded camera shake, FOV pull, and subtle peripheral flash feedback driven by
 * nearby roaming predators and their instantaneous events. Respects vanilla's
 * screenEffectScale setting and never obscures the aiming center.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RoamingAnomalyFeedbackClient {
    private static float shakeCurr;
    private static float shakePrev;
    private static float fovCurr;
    private static float fovPrev;
    private static float flashCurr;
    private static float flashPrev;
    private static int flashRgb = 0xDCEFFF;
    private static float tremorCurr;
    private static float tremorPrev;

    private RoamingAnomalyFeedbackClient() {
    }

    static void onEvent(RoamingAnomalyClientStore.ClientRoamingEvent event, double distance) {
        if (!Double.isFinite(distance) || distance > 18.0D) {
            return;
        }
        float falloff = (float) Math.pow(Math.max(0.0D, 1.0D - distance / 18.0D), 2.0D) * event.strength();
        if (falloff <= 0.01F) {
            return;
        }
        switch (event.kind()) {
            case STRIKE, ERUPT, THROW -> {
                shakeCurr = Math.min(1.0F, Math.max(shakeCurr, falloff * 0.95F));
                flashCurr = Math.min(1.0F, Math.max(flashCurr, falloff * 0.72F));
                flashRgb = colorFor(event.type());
                fovCurr = event.type() == RoamingAnomalyType.VORTEX ? -3.2F * falloff : 2.8F * falloff;
            }
            case BOUNCE -> {
                shakeCurr = Math.min(1.0F, Math.max(shakeCurr, falloff * 0.45F));
            }
            case DISCHARGE -> {
                shakeCurr = Math.min(1.0F, Math.max(shakeCurr, falloff * 0.55F));
                flashCurr = Math.min(1.0F, Math.max(flashCurr, falloff * 0.50F));
                flashRgb = 0xC8E8FF;
            }
            case TELEGRAPH_PULSE -> {
                shakeCurr = Math.min(1.0F, Math.max(shakeCurr, falloff * 0.22F));
            }
            default -> {
            }
        }
    }

    private static int colorFor(RoamingAnomalyType type) {
        return switch (type) {
            case KATUN -> 0xCFE2EA;
            case BALL_LIGHTNING -> 0xB8E2FF;
            case MOLE -> 0x6E5742;
            case VORTEX -> 0xC6B9A3;
        };
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        shakePrev = shakeCurr;
        fovPrev = fovCurr;
        flashPrev = flashCurr;
        tremorPrev = tremorCurr;

        shakeCurr = Math.max(0.0F, shakeCurr - 0.095F);
        flashCurr = Math.max(0.0F, flashCurr - 0.16F);

        // Compute continuous proximity tension (Vortex pull FOV/sway, Mole subterranean ground tremor, Katun close rush).
        Vec3 playerPos = mc.player.position();
        float wantedTremor = 0.0F;
        float wantedFov = 0.0F;
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            double dist = state.lerpPos(1.0F).distanceTo(playerPos);
            if (dist > 14.0D) {
                continue;
            }
            float prox = (float) Math.pow(Math.max(0.0D, 1.0D - dist / 14.0D), 1.6D);
            if (state.type() == RoamingAnomalyType.MOLE
                    && (state.phase() == RoamingPhase.HUNT || state.phase() == RoamingPhase.TELEGRAPH)) {
                wantedTremor = Math.max(wantedTremor, prox * (0.45F + 0.55F * state.intensity()));
            } else if (state.type() == RoamingAnomalyType.VORTEX
                    && state.targetEntityId() == mc.player.getId()
                    && state.secondaryMetric() > 0.05F) {
                float tension = state.secondaryMetric();
                wantedTremor = Math.max(wantedTremor, tension * 0.55F);
                wantedFov = Math.min(wantedFov, -5.5F * tension);
            } else if (state.type() == RoamingAnomalyType.KATUN && state.phase() == RoamingPhase.HUNT && dist < 8.0D) {
                wantedTremor = Math.max(wantedTremor, prox * 0.40F);
            }
        }
        tremorCurr += (wantedTremor - tremorCurr) * 0.25F;
        fovCurr += (wantedFov - fovCurr) * 0.22F;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        shakeCurr = shakePrev = 0.0F;
        fovCurr = fovPrev = 0.0F;
        flashCurr = flashPrev = 0.0F;
        tremorCurr = tremorPrev = 0.0F;
    }

    /** Returns [pitchDelta, yawDelta, rollDelta] in degrees (pre-clamped, scaled by screenEffectScale). */
    public static void addCameraAngles(double time, float partial, float screenScale, float[] outPitchYawRoll) {
        if (screenScale <= 0.0F) {
            return;
        }
        float shake = Mth.lerp(partial, shakePrev, shakeCurr);
        float tremor = Mth.lerp(partial, tremorPrev, tremorCurr);
        float p = 0.0F, y = 0.0F, r = 0.0F;
        if (shake > 0.005F) {
            float s = shake * shake;
            p += (float) (Math.sin(time * 2.9D) * 2.6D * s);
            y += (float) (Math.cos(time * 2.4D) * 1.9D * s);
            r += (float) (Math.sin(time * 3.3D) * 2.1D * s);
        }
        if (tremor > 0.01F) {
            p += (float) (Math.sin(time * 3.8D) * 0.85D * tremor);
            r += (float) (Math.cos(time * 2.9D) * 0.90D * tremor);
        }
        outPitchYawRoll[0] += Mth.clamp(p, -3.5F, 3.5F) * screenScale;
        outPitchYawRoll[1] += Mth.clamp(y, -2.8F, 2.8F) * screenScale;
        outPitchYawRoll[2] += Mth.clamp(r, -2.8F, 2.8F) * screenScale;
    }

    public static float fovOffset(float partial, float screenScale) {
        if (screenScale <= 0.0F) {
            return 0.0F;
        }
        return Mth.lerp(partial, fovPrev, fovCurr) * screenScale;
    }

    public static void renderFlashOverlay(GuiGraphics graphics, int width, int height,
                                          float partial, float screenScale) {
        if (screenScale <= 0.0F) {
            return;
        }
        float flash = Mth.lerp(partial, flashPrev, flashCurr) * screenScale;
        if (flash > 0.015F) {
            int alpha = (int) (72.0F * flash * flash);
            if (alpha > 0) {
                graphics.fill(0, 0, width, height, (alpha << 24) | (flashRgb & 0xFFFFFF));
            }
        }
    }
}
