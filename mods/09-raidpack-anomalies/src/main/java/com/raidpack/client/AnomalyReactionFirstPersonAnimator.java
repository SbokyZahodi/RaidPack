package com.raidpack.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyReactionMotion.FirstPersonArm;
import com.raidpack.anomalies.AnomalyReactionMotion.Frame;
import com.raidpack.anomalies.AnomalyReactionMotion.VfxPose;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * First-person reactive arms for anomaly hits (Electra taser spasm + branching arcs,
 * Zharka flame-slapping with live sleeve flames, Kissel acid-scraping with glowing green
 * residue, Carousel/Trampoline outstretched falling hands).
 *
 * <p>Uses the verified wrist-anchored convention shared with {@code MedicalFirstPersonAnimator}
 * ({@code YP -> ZP -> XP}, {@code rx < 0} tilting forearms back toward shoulders off-screen)
 * so hands point cleanly forward, sleeves exit smoothly through bottom-left/bottom-right,
 * and RaidPack armor sleeves / slim skins render intact.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyReactionFirstPersonAnimator {
    private static final String PLAYER_ANIMATOR_CLASS =
            "com.raidpack.anomalies.compat.AnomalyReactionPlayerAnimator";
    private static final RandomSource VFX_RANDOM = RandomSource.create(0x454C4543L);
    private static final float NEAR_SAFE_Z = -0.34F;

    private AnomalyReactionFirstPersonAnimator() {
    }

    /** True while an anomaly reaction owns the local player's first-person arms. */
    public static boolean ownsHands(LocalPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.isInvisible() || PlayerDeathClient.isDying()) {
            return false;
        }
        return AnomalyReactionClient.isActive(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (event.isCanceled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.getCameraEntity() != player
                || !mc.options.getCameraType().isFirstPerson()
                || PdaDeviceScene.ownsHands(player)
                || !ownsHands(player)) {
            return;
        }
        Frame frame = AnomalyReactionClient.sample(player, event.getPartialTick());
        if (frame == null || frame.body().weight() <= 0.008F) {
            return;
        }

        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) {
            return;
        }

        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        renderArm(pose, buffer, light, player, renderer, false, frame.leftHand());
        renderArm(pose, buffer, light, player, renderer, true, frame.rightHand());

        renderFirstPersonVfx(pose, buffer, frame);
    }

    private static void renderArm(PoseStack pose, MultiBufferSource buffer, int light,
                                  LocalPlayer player, PlayerRenderer renderer,
                                  boolean right, FirstPersonArm arm) {
        if (arm.y() <= -0.95F) {
            return;
        }
        pose.pushPose();
        try {
            // Camera-anchored wrist transform (matching MedicalFirstPersonAnimator / WatchArmScene):
            // Wrist tip sits at (arm.x, arm.y, arm.z); forearm extends back-downward toward shoulders.
            pose.last().pose().identity();
            pose.last().normal().identity();
            pose.translate(arm.x(), arm.y(), arm.z());
            pose.mulPose(Axis.YP.rotationDegrees(arm.ryDeg()));
            pose.mulPose(Axis.ZP.rotationDegrees(arm.rzDeg()));
            pose.mulPose(Axis.XP.rotationDegrees(arm.rxDeg()));
            pose.scale(0.84F, 1.48F, 0.84F);
            float wristX = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
            pose.translate(right ? wristX : -wristX, -12.0F / 16.0F, 0.0F);
            if (right) {
                renderer.renderRightHand(pose, buffer, light, player);
            } else {
                renderer.renderLeftHand(pose, buffer, light, player);
            }
        } finally {
            pose.popPose();
        }
    }

    /** Computes a camera-space point along the forearm (0 = wrist tip, 0.45 = mid sleeve), clamped safely in front of near plane. */
    private static Vec3 forearmPoint(FirstPersonArm arm, float downDist) {
        Matrix4f m = new Matrix4f()
                .translate(arm.x(), arm.y(), arm.z())
                .rotateY((float) Math.toRadians(arm.ryDeg()))
                .rotateZ((float) Math.toRadians(arm.rzDeg()))
                .rotateX((float) Math.toRadians(arm.rxDeg()));
        Vector3f pt = m.transformPosition(new Vector3f(0.0F, -downDist, 0.0F));
        float safeZ = Math.min(pt.z, NEAR_SAFE_Z);
        return new Vec3(pt.x, pt.y, safeZ);
    }

    /** Renders crisp near-safe 3D VFX (electric arcs, flames, glowing acid) directly onto the first-person arms. */
    private static void renderFirstPersonVfx(PoseStack pose, MultiBufferSource buffer, Frame frame) {
        VfxPose vfx = frame.vfx();
        boolean hasArc = vfx.arcIntensity() > 0.05F && AnomalyRenderTypes.energyReady();
        boolean hasAcid = (vfx.acidRightArm() > 0.05F || vfx.acidLeftArm() > 0.05F)
                && AnomalyRenderTypes.energyReady();
        if (!hasArc && !hasAcid) {
            return;
        }

        FirstPersonArm r = frame.rightHand();
        FirstPersonArm l = frame.leftHand();
        Vec3 rWrist = forearmPoint(r, 0.04F);
        Vec3 rMid = forearmPoint(r, 0.28F);
        Vec3 lWrist = forearmPoint(l, 0.04F);
        Vec3 lMid = forearmPoint(l, 0.28F);

        pose.pushPose();
        try {
            pose.last().pose().identity();
            pose.last().normal().identity();
            Matrix4f mat = pose.last().pose();

            if (hasArc) {
                float power = Math.min(1.0F, vfx.arcIntensity());
                long step = (long) Math.floor(frame.elapsedSeconds() * 20.0F);
                VFX_RANDOM.setSeed(step * 0x9E3779B97F4A7C15L);
                VertexConsumer energy = buffer.getBuffer(AnomalyRenderTypes.energy());
                drawFpBolt(energy, mat, lWrist, rWrist, power, 0.92F);
                drawFpBolt(energy, mat, rMid, rWrist, power * 0.85F, 0.72F);
                drawFpBolt(energy, mat, lMid, lWrist, power * 0.85F, 0.72F);
            }

            if (hasAcid) {
                VertexConsumer energy = buffer.getBuffer(AnomalyRenderTypes.energy());
                double t = frame.elapsedSeconds() * 12.0D;
                if (vfx.acidRightArm() > 0.05F && r.y() > -0.90F) {
                    drawFpAcid(energy, mat, rWrist, vfx.acidRightArm(), t, 0.6D);
                    drawFpAcid(energy, mat, rMid, vfx.acidRightArm() * 0.92F, t, 2.2D);
                }
                if (vfx.acidLeftArm() > 0.05F && l.y() > -0.90F) {
                    drawFpAcid(energy, mat, lWrist, vfx.acidLeftArm(), t, 3.8D);
                    drawFpAcid(energy, mat, lMid, vfx.acidLeftArm() * 0.92F, t, 5.1D);
                }
            }
        } finally {
            pose.popPose();
        }
    }

    private static void drawFpBolt(VertexConsumer energy, Matrix4f mat,
                                   Vec3 from, Vec3 to, float intensity, float scale) {
        List<Vec3> pts = AnomalyBoltMesh.generateBoltPoints(VFX_RANDOM, from, to, 3, 0.18D);
        int a1 = (int) (82.0F * intensity);
        int a2 = (int) (180.0F * intensity);
        int a3 = (int) (245.0F * intensity);
        AnomalyBoltMesh.drawRibbonPolyline3Pass(energy, mat, Vec3.ZERO, pts, false, true,
                0.015F * scale, 85, 165, 255, a1,
                0.0065F * scale, 155, 215, 255, a2,
                0.0026F * scale, 245, 252, 255, a3);
        // Add 1 crisp micro-branch off the main arc
        List<List<Vec3>> branches = AnomalyBoltMesh.generateBranchPolylines(VFX_RANDOM, pts, 1, 0.12D, 0.24D);
        for (List<Vec3> br : branches) {
            AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, mat, Vec3.ZERO, br, false, true,
                    0.008F * scale, 120, 195, 255, a2,
                    0.0025F * scale, 240, 250, 255, a3);
        }
        AnomalyBoltMesh.drawEnergyOrb(energy, mat, Vec3.ZERO, from, 0.022F * scale, 200, 238, 255, a2);
        AnomalyBoltMesh.drawEnergyOrb(energy, mat, Vec3.ZERO, to, 0.022F * scale, 200, 238, 255, a2);
    }

    private static void drawFpAcid(VertexConsumer energy, Matrix4f mat,
                                   Vec3 anchor, float intensity, double t, double phase) {
        float pulse = 0.90F + 0.12F * (float) Math.sin(t + phase);
        int alpha = (int) (175.0F * intensity);
        Vec3 pos = new Vec3(anchor.x, anchor.y + 0.035D, anchor.z);
        AnomalyBoltMesh.drawEnergyOrb(energy, mat, Vec3.ZERO, pos,
                0.055F * intensity * pulse, 178, 244, 68, alpha);
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                FirstPersonItemUseBridge.registerScene(
                        entity -> entity instanceof LocalPlayer local && ownsHands(local));
                FirstPersonItemUseBridge.registerBodySuppressor(
                        AnomalyReactionClient::shouldSuppressFirstPersonBody);
                if (!ModList.get().isLoaded("playeranimator")) {
                    return;
                }
                try {
                    Class.forName(PLAYER_ANIMATOR_CLASS).getMethod("register").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    LogUtils.getLogger().warn("RaidPack: unable to register anomaly reaction body pose", exception);
                }
            });
        }
    }
}
