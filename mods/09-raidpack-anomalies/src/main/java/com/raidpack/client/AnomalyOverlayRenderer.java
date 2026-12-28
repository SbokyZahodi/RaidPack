package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.client.hudshader.HudContaminationExposure;
import com.raidpack.client.hudshader.HudShaderSystem;
import com.raidpack.infection.InfectionType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** One animated peripheral veil below the HUD; the aiming area stays clear. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyOverlayRenderer {
    /** Earlier dosimeter clicks outside floating radiation pockets since they use subtle visuals. */
    private static final double RAD_POCKET_WARNING_DISTANCE = 6.0D;
    private static final AnomalyType[] TYPES = AnomalyType.values();
    private static final float[] strength = new float[TYPES.length];
    private static final float[] previous = new float[TYPES.length];
    private static final float[] impact = new float[TYPES.length];
    private static final float[] previousImpact = new float[TYPES.length];
    private static float flashStrength, previousFlash;
    private static int flashRgb;
    private static AnomalyType flashType;
    private AnomalyOverlayRenderer() { }

    public static void flashHit(AnomalyType type, float amount) {
        if (amount <= 0) return;
        int i = type.ordinal();
        // Multiple victims can emit packets in the same tick: take the maximum.
        impact[i] = Math.max(impact[i], amount);
        previousImpact[i] = Math.max(previousImpact[i], amount);
        float flash = AnomalyPresentation.profile(type).flash() * amount;
        if (flash >= flashStrength) {
            flashRgb = AnomalyPresentation.profile(type).flashColor();
            flashType = type;
            flashStrength = previousFlash = flash;
        }
    }
    static float impact(AnomalyType type, float partial) {
        return Mth.lerp(partial, previousImpact[type.ordinal()], impact[type.ordinal()]);
    }
    static float exposure(AnomalyType type, float partial) {
        return Mth.lerp(partial, previous[type.ordinal()], strength[type.ordinal()]);
    }
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            java.util.Arrays.fill(strength, 0);
            java.util.Arrays.fill(previous, 0);
            java.util.Arrays.fill(impact, 0);
            java.util.Arrays.fill(previousImpact, 0);
            flashStrength = previousFlash = 0;
            flashType = null;
            HudContaminationExposure.publish(null, false, false, false);
            ContaminationProximity.reset();
            return;
        }
        if (mc.isPaused()) return;
        boolean[] inside = new boolean[TYPES.length];
        String dimension = mc.level.dimension().location().toString();
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (AnomalyGround.touches(field, mc.level, mc.player.getBoundingBox())) inside[field.type().ordinal()] = true;
        }
        float bioProximity = 0.0F, thermalProximity = 0.0F, radiationProximity = 0.0F;
        boolean dynamicBioContact = false, dynamicThermalContact = false, dynamicRadiationContact = false;
        for (AnomalyInstance zone : AnomalyClientStore.getExposureZones()) {
            if (zone.region().containsHazard(dimension, mc.player.blockPosition())) {
                inside[zone.type().ordinal()] = true;
            }
            double dist = zone.region().hazardDistanceWithin(dimension, px, py, pz,
                    ContaminationProximity.WARNING_DISTANCE);
            float proximity = ContaminationProximity.proximityForDistance(dist);
            if (proximity > 0.0F) {
                InfectionType channel = zone.type().infectionType();
                if (channel == InfectionType.BIO) bioProximity = Math.max(bioProximity, proximity);
                else if (channel == InfectionType.THERMAL) thermalProximity = Math.max(thermalProximity, proximity);
                else if (channel == InfectionType.RADIATION) radiationProximity = Math.max(radiationProximity, proximity);
            }
        }
        for (AnomalyClientStore.DynamicExposure dynamic : AnomalyClientStore.getDynamicExposures()) {
            if (dynamic.contains(dimension, px, py, pz)) {
                if (dynamic.anomalyType() != null) {
                    inside[dynamic.anomalyType().ordinal()] = true;
                } else {
                    if (dynamic.infectionType() == InfectionType.BIO) dynamicBioContact = true;
                    else if (dynamic.infectionType() == InfectionType.THERMAL) dynamicThermalContact = true;
                    else if (dynamic.infectionType() == InfectionType.RADIATION) dynamicRadiationContact = true;
                }
            }
            double warnDist = dynamic.isRadiationPocket()
                    ? RAD_POCKET_WARNING_DISTANCE
                    : ContaminationProximity.WARNING_DISTANCE;
            double dist = dynamic.distanceWithin(dimension, px, py, pz, warnDist);
            float proximity = Double.isFinite(dist)
                    ? (dist <= 0.0D ? 1.0F : (float) Mth.clamp(1.0D - dist / warnDist, 0.0D, 1.0D))
                    : 0.0F;
            if (proximity > 0.0F) {
                InfectionType channel = dynamic.infectionType();
                if (channel == InfectionType.BIO) bioProximity = Math.max(bioProximity, proximity);
                else if (channel == InfectionType.THERMAL) thermalProximity = Math.max(thermalProximity, proximity);
                else if (channel == InfectionType.RADIATION) radiationProximity = Math.max(radiationProximity, proximity);
            }
        }
        if (mc.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            double granitBioDist = com.raidpack.extraction.granit.GranitDungeonLayout.bioDistanceWithin(
                    px, py, pz, ContaminationProximity.WARNING_DISTANCE);
            if (Double.isFinite(granitBioDist)) {
                bioProximity = Math.max(bioProximity, ContaminationProximity.proximityForDistance(granitBioDist));
                if (granitBioDist <= 0.0D) {
                    dynamicBioContact = true;
                }
            }
        }
        ContaminationProximity.publish(mc.level, bioProximity, thermalProximity, radiationProximity);
        boolean bioContact = dynamicBioContact;
        boolean thermalContact = dynamicThermalContact;
        boolean radiationContact = dynamicRadiationContact;
        boolean psiContact = false;
        for (AnomalyType type : TYPES) {
            int i = type.ordinal();
            if (inside[i]) {
                InfectionType channel = type.infectionType();
                bioContact |= channel == InfectionType.BIO;
                thermalContact |= channel == InfectionType.THERMAL;
                radiationContact |= channel == InfectionType.RADIATION;
                psiContact |= channel == InfectionType.PSI;
            }
            previous[i] = strength[i];
            strength[i] = Mth.clamp(strength[i] + (inside[i] ? 0.10F : -0.045F), 0, 1);
            previousImpact[i] = impact[i];
            impact[i] = Math.max(0, impact[i] - AnomalyPresentation.profile(type).decay());
        }
        HudContaminationExposure.publish(mc.level, bioContact, thermalContact, radiationContact, psiContact);
        previousFlash = flashStrength;
        flashStrength = Math.max(0, flashStrength - 0.27F);
    }
    @SubscribeEvent
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        float partial = event.getPartialTick(), amount = 0;
        AnomalyType dominant = null;
        for (AnomalyType type : TYPES) {
            // The shader owns these channels so the previous colored veil cannot double them.
            if (HudShaderSystem.handlesContamination(type.infectionType())) continue;
            float value = Math.max(exposure(type, partial), impact(type, partial));
            if (value > amount) { amount = value; dominant = type; }
        }
        GuiGraphics g = event.getGuiGraphics();
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        float effects = mc.options.screenEffectScale().get().floatValue();
        com.raidpack.client.roaming.RoamingAnomalyFeedbackClient.renderFlashOverlay(
                g, w, h, partial, effects);
        float flash = Mth.lerp(partial, previousFlash, flashStrength) * effects;
        if (flash > 0.01F && (flashType == null
                || !HudShaderSystem.handlesContamination(flashType.infectionType()))) {
            g.fill(0, 0, w, h, (int) (85 * flash * flash) << 24 | flashRgb);
        }
        if (dominant == null || effects <= 0) return;
        double time = (mc.level.getGameTime() % 24000 + partial) / 20.0;
        float hit = impact(dominant, partial);
        float pulse = (float) (0.90 + 0.10 * Math.sin(time * 3.2));
        int alpha = (int) ((64 * amount * pulse + 48 * hit) * effects);
        vignette(g, w, h, AnomalyPresentation.profile(dominant).color(), alpha, time, dominant);
    }
    /** Radial quads give continuous rounded falloff without stacking corner strips. */
    private static void vignette(GuiGraphics g, int w, int h, int rgb, int alpha,
                                 double time, AnomalyType type) {
        g.flush();
        VertexConsumer mesh = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        for (int lane = 0; lane < 96; lane++) {
            for (int corner = 0; corner < 4; corner++) {
                double a = (lane + (corner == 1 || corner == 2 ? 1 : 0)) * Math.PI * 2 / 96;
                double dx = Math.cos(a), dy = Math.sin(a);
                double outer = Math.min(w * 0.5 / Math.max(0.0001, Math.abs(dx)),
                        h * 0.5 / Math.max(0.0001, Math.abs(dy)));
                boolean inner = corner >= 2;
                double wave = Math.sin(a * 7 + time * 1.8) * Math.sin(a * 3 - time * 1.2);
                double inset = type == AnomalyType.STEAM || type == AnomalyType.KISSEL ? 0.57 : 0.66;
                double radius = inner ? outer * (inset + wave * 0.055) : outer;
                int opacity = inner ? 0 : (int) (alpha * (0.85 + wave * 0.15));
                mesh.vertex(pose, (float) (w * 0.5 + dx * radius), (float) (h * 0.5 + dy * radius), 0)
                        .color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, opacity).endVertex();
            }
        }
        g.flush();
    }
}
