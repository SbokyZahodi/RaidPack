package com.raidpack.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.anomalies.AnomalyReactionMotion.Frame;
import com.raidpack.anomalies.AnomalyReactionMotion.VfxPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Renders 3D on-model anomaly VFX (Electra electric arcs crawling across body limbs,
 * Zharka body flames, Kissel glowing acid nodes & fumes, Carousel swirling vortex ribbons,
 * Trampoline shockwave & wind streaks) inside {@link AnomalyFieldRenderer}'s Oculus-safe
 * post-composition world pass for both local and remote players.
 */
final class AnomalyPlayerVfxRenderer {
    private static final double MAX_RANGE_SQR = 48.0D * 48.0D;
    private static final RandomSource RANDOM = RandomSource.create(0x52454143L);
    private static final List<Vec3> SCRATCH_PATH = new ArrayList<>(20);

    private AnomalyPlayerVfxRenderer() {
    }

    static void renderAll(Minecraft mc, MultiBufferSource.BufferSource buffers,
                          PoseStack poses, Vec3 camera, float partial, double time) {
        if (mc.level == null || !AnomalyReactionClient.hasAnyActive()) {
            return;
        }
        AnomalyRenderTypes.setBrightness(1.0F);
        boolean drewAny = false;
        for (Map.Entry<Integer, AnomalyReactionMotion.State> entry : AnomalyReactionClient.states().entrySet()) {
            if (!entry.getValue().isActive()) {
                continue;
            }
            Entity entity = mc.level.getEntity(entry.getKey());
            if (!(entity instanceof AbstractClientPlayer player)
                    || !player.isAlive() || player.isInvisible()) {
                continue;
            }
            double px = Mth.lerp(partial, player.xo, player.getX());
            double py = Mth.lerp(partial, player.yo, player.getY());
            double pz = Mth.lerp(partial, player.zo, player.getZ());
            double dx = px - camera.x;
            double dy = py - camera.y;
            double dz = pz - camera.z;
            if (dx * dx + dy * dy + dz * dz > MAX_RANGE_SQR) {
                continue;
            }
            Frame frame = entry.getValue().sample(partial);
            if (frame == null) {
                continue;
            }
            boolean localFirstPerson = player == mc.getCameraEntity()
                    && mc.options.getCameraType().isFirstPerson();

            poses.pushPose();
            poses.translate(dx, dy, dz);
            Vec3 localCam = new Vec3(-dx, -dy, -dz);
            float bodyYawRad = (float) Math.toRadians(Mth.lerp(partial, player.yBodyRotO, player.yBodyRot));
            drawPlayerVfx(buffers, poses.last().pose(), localCam, frame, bodyYawRad, time,
                    player.getId(), localFirstPerson);
            poses.popPose();
            drewAny = true;
        }
        if (drewAny) {
            buffers.endBatch();
        }
    }

    private static void drawPlayerVfx(MultiBufferSource.BufferSource buffers, Matrix4f mat,
                                      Vec3 localCam, Frame frame, float bodyYawRad,
                                      double time, int entityId, boolean localFirstPerson) {
        VfxPose vfx = frame.vfx();
        double sinY = Math.sin(bodyYawRad);
        double cosY = Math.cos(bodyYawRad);
        // Minecraft body facing: forward = (-sin, 0, cos), right = (-cos, 0, -sin)
        double fwdX = -sinY, fwdZ = cosY;
        double rightX = -cosY, rightZ = -sinY;

        Vec3 headL = anchor(rightX, rightZ, fwdX, fwdZ, -0.24, 1.66, 0.08);
        Vec3 headR = anchor(rightX, rightZ, fwdX, fwdZ, 0.24, 1.66, 0.08);
        Vec3 chest = anchor(rightX, rightZ, fwdX, fwdZ, 0.0, 1.18, 0.18);
        Vec3 chestR = anchor(rightX, rightZ, fwdX, fwdZ, 0.16, 1.24, 0.17);
        Vec3 chestL = anchor(rightX, rightZ, fwdX, fwdZ, -0.16, 1.24, 0.17);
        Vec3 rShoulder = anchor(rightX, rightZ, fwdX, fwdZ, 0.36, 1.38, 0.06);
        Vec3 lShoulder = anchor(rightX, rightZ, fwdX, fwdZ, -0.36, 1.38, 0.06);
        Vec3 rArm = anchor(rightX, rightZ, fwdX, fwdZ, 0.34, 1.05, 0.28);
        Vec3 lArm = anchor(rightX, rightZ, fwdX, fwdZ, -0.34, 1.05, 0.28);
        Vec3 rHand = anchor(rightX, rightZ, fwdX, fwdZ, 0.22, 0.96, 0.42);
        Vec3 lHand = anchor(rightX, rightZ, fwdX, fwdZ, -0.22, 0.96, 0.42);
        Vec3 rKnee = anchor(rightX, rightZ, fwdX, fwdZ, 0.14, 0.44, 0.14);
        Vec3 lKnee = anchor(rightX, rightZ, fwdX, fwdZ, -0.14, 0.44, 0.14);
        Vec3 rFoot = anchor(rightX, rightZ, fwdX, fwdZ, 0.15, 0.06, 0.04);
        Vec3 lFoot = anchor(rightX, rightZ, fwdX, fwdZ, -0.15, 0.06, 0.04);

        // 1. ELECTRA: Live 3D electric arcs crawling across the character model
        if (vfx.arcIntensity() > 0.03F) {
            VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
            float power = Math.min(1.0F, vfx.arcIntensity());
            long step = (long) Math.floor(time * 1.1D);
            RANDOM.setSeed(step * 0x9E3779B97F4A7C15L ^ (entityId * 31337L));

            Vec3[][] pairs = localFirstPerson ? new Vec3[][]{
                    {rShoulder, chest}, {lShoulder, chest},
                    {chestR, rKnee}, {chestL, lKnee},
                    {rKnee, rFoot}, {lKnee, lFoot}
            } : new Vec3[][]{
                    {headL, lShoulder}, {headR, rShoulder},
                    {rShoulder, chest}, {chest, lArm},
                    {rShoulder, rHand}, {lShoulder, lHand},
                    {rHand, lHand}, {chestR, rKnee},
                    {chestL, lKnee}, {rFoot, lFoot}
            };

            int count = Math.max(1, Math.round(pairs.length * power));
            int aOuter = (int) (82.0F * power);
            int aMid = (int) (185.0F * power);
            int aCore = (int) (248.0F * power);
            for (int i = 0; i < count; i++) {
                Vec3[] pair = pairs[(i * 3 + (int) Math.floorMod(step, pairs.length)) % pairs.length];
                float wScale = i < 3 ? 1.0F : 0.72F;
                List<Vec3> bolt = AnomalyBoltMesh.generateBoltPoints(RANDOM, pair[0], pair[1], 3, 0.24D);
                AnomalyBoltMesh.drawRibbonPolyline3Pass(energy, mat, localCam, bolt, false, true,
                        0.036F * wScale, 85, 165, 255, aOuter,
                        0.016F * wScale, 155, 215, 255, aMid,
                        0.006F * wScale, 245, 252, 255, aCore);
                if (i < 3) {
                    List<List<Vec3>> branches = AnomalyBoltMesh.generateBranchPolylines(RANDOM, bolt, 1, 0.26D, 0.28D);
                    for (List<Vec3> br : branches) {
                        AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, mat, localCam, br, false, true,
                                0.015F * wScale, 120, 195, 255, aMid,
                                0.005F * wScale, 240, 250, 255, aCore);
                    }
                }
                AnomalyBoltMesh.drawEnergyOrb(energy, mat, localCam, pair[0], 0.042F * wScale, 200, 238, 255, aMid);
                AnomalyBoltMesh.drawEnergyOrb(energy, mat, localCam, pair[1], 0.042F * wScale, 200, 238, 255, aMid);
            }
        }

        // 2. KISSEL: Glowing green acid blotches & rising toxic fumes on sleeves, chest & boots
        if (vfx.acidRightArm() > 0.04F || vfx.acidChest() > 0.04F || vfx.acidLeftArm() > 0.04F) {
            VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
            VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
            if (vfx.acidRightArm() > 0.04F) {
                drawAcidNode(energy, ribbon, mat, localCam, rArm, vfx.acidRightArm(), time, 0.5D);
                drawAcidNode(energy, ribbon, mat, localCam, rHand, vfx.acidRightArm() * 0.9F, time, 1.8D);
            }
            if (vfx.acidChest() > 0.04F && !localFirstPerson) {
                drawAcidNode(energy, ribbon, mat, localCam, chest, vfx.acidChest(), time, 3.1D);
                drawAcidNode(energy, ribbon, mat, localCam, chestL, vfx.acidChest() * 0.8F, time, 4.4D);
            }
            if (vfx.acidLeftArm() > 0.04F) {
                drawAcidNode(energy, ribbon, mat, localCam, lArm, vfx.acidLeftArm(), time, 5.2D);
                drawAcidNode(energy, ribbon, mat, localCam, lHand, vfx.acidLeftArm() * 0.85F, time, 6.1D);
            }
        }

        // 4. CAROUSEL: Swirling helical dust ribbons (kept cleanly peripheral in 1st person so they never slice across the lens)
        if (vfx.vortexIntensity() > 0.04F) {
            VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
            float power = Math.min(1.0F, vfx.vortexIntensity());
            int alpha = (int) ((localFirstPerson ? 44.0F : 76.0F) * power);
            float width = localFirstPerson ? 0.020F : 0.036F;
            double baseRad = localFirstPerson ? 1.85D : 0.72D;
            double radGrow = localFirstPerson ? 0.65D : 0.48D;
            double maxH = localFirstPerson ? 1.25D : 2.00D;
            for (int lane = 0; lane < 4; lane++) {
                double baseAngle = lane * (Math.PI * 0.5D) + time * 0.26D;
                SCRATCH_PATH.clear();
                for (int s = 0; s <= 12; s++) {
                    double u = s / 12.0D;
                    double y = 0.08D + u * maxH;
                    double r = baseRad + u * radGrow + Math.sin(u * 5.0D + time * 0.2D + lane) * 0.09D;
                    double a = baseAngle + u * 4.6D;
                    SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, y, Math.sin(a) * r));
                }
                AnomalyBoltMesh.drawRibbonPolyline(ribbon, mat, localCam, SCRATCH_PATH,
                        width, 184, 174, 158, alpha, false, true);
            }
        }

        // 5. TRAMPOLINE & CAROUSEL FALL: Crisp peripheral air-rush streaks around the falling player
        if (vfx.windIntensity() > 0.08F) {
            VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
            float power = Math.min(1.0F, vfx.windIntensity());
            double baseR = localFirstPerson ? 1.45D : 0.62D;
            for (int i = 0; i < 8; i++) {
                double ang = i * 2.399963D + 0.5D;
                double r = baseR + (i % 3) * 0.24D;
                double cycle = (time * 0.16D + i * 0.37D) % 1.0D;
                double y0 = 0.15D + cycle * 1.75D;
                double y1 = y0 + 0.38D * power;
                int alpha = (int) (Math.sin(Math.PI * cycle) * (localFirstPerson ? 48.0D : 68.0D) * power);
                if (alpha <= 3) {
                    continue;
                }
                double x = Math.cos(ang) * r;
                double z = Math.sin(ang) * r;
                AnomalyBoltMesh.drawRibbonSegment(ribbon, mat, localCam,
                        new Vec3(x, y0, z), new Vec3(x, y1, z),
                        0.014F, 0.008F, 0.0F, 1.0F, 215, 228, 232, alpha, alpha / 3);
            }
        }
    }

    private static Vec3 anchor(double rightX, double rightZ, double fwdX, double fwdZ,
                               double right, double up, double fwd) {
        return new Vec3(rightX * right + fwdX * fwd, up, rightZ * right + fwdZ * fwd);
    }

    private static void drawAcidNode(VertexConsumer energy, VertexConsumer ribbon, Matrix4f mat,
                                     Vec3 cam, Vec3 center, float intensity, double time, double phase) {
        int alpha = (int) (185.0F * intensity);
        AnomalyBoltMesh.drawEnergyOrb(energy, mat, cam, center, 0.11F * (0.75F + 0.25F * intensity),
                172, 238, 66, alpha);
        double rise = (time * 0.06D + phase) % 1.0D;
        SCRATCH_PATH.clear();
        for (int s = 0; s <= 4; s++) {
            double u = s / 4.0D;
            double sx = Math.sin(u * 3.5D + time * 0.2D + phase) * 0.04D;
            double sz = Math.cos(u * 3.0D + time * 0.18D + phase) * 0.04D;
            SCRATCH_PATH.add(new Vec3(center.x + sx, center.y + rise * 0.12D + u * 0.26D, center.z + sz));
        }
        int fAlpha = (int) (Math.sin(Math.PI * rise) * 85.0D * intensity);
        if (fAlpha > 3) {
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, mat, cam, SCRATCH_PATH,
                    0.022F, 136, 208, 52, fAlpha, false, true);
        }
    }
}
