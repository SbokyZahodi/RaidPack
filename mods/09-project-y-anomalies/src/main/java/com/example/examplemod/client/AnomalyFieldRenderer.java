package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.List;

/**
 * Draws anomaly fields in world space using the billboard textures imported
 * from the reference client. Fields are derived from the client region cache,
 * so no additional synchronization is needed beyond the existing zone sync.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyFieldRenderer {
    private static final double MAX_RENDER_DISTANCE_SQR = 128.0D * 128.0D;
    private static final int KISSEL_FRAMES = 32;
    private static final int KISSEL_FRAME_TICKS = 2;

    private AnomalyFieldRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        List<AnomalyInstance> instances = AnomalyClientStore.getInstances();
        List<AnomalyClientStore.Trigger> triggers = AnomalyClientStore.getTriggers();
        if (instances.isEmpty() && triggers.isEmpty()) {
            return;
        }
        String dimensionId = minecraft.level.dimension().location().toString();
        Vec3 cameraPosition = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = minecraft.renderBuffers().bufferSource();
        long gameTime = minecraft.level.getGameTime();
        float partialTick = event.getPartialTick();

        for (AnomalyInstance instance : instances) {
            if (!instance.dimensionId().equals(dimensionId)) {
                continue;
            }
            Vec3 center = instance.center();
            if (center.distanceToSqr(cameraPosition) > MAX_RENDER_DISTANCE_SQR) {
                continue;
            }
            drawField(buffer, poseStack, instance, center, cameraPosition, gameTime, partialTick);
        }

        if (!triggers.isEmpty()) {
            drawTriggers(buffer, poseStack, triggers, cameraPosition, gameTime, dimensionId);
        }
        buffer.endBatch();
    }

    private static void drawField(MultiBufferSource.BufferSource buffer, PoseStack poseStack,
                                  AnomalyInstance instance, Vec3 center, Vec3 cameraPosition,
                                  long gameTime, float partialTick) {
        AnomalyType type = instance.type();
        float size = Mth.clamp(instance.horizontalSize(), 2.0F, 10.0F);
        float baseY = instance.region().min().getY();
        float centerY = (float) center.y;
        switch (type.renderKind()) {
            case VERTICAL -> {
                float flicker = 0.75F + 0.25F * Mth.sin((gameTime + partialTick) * 0.35F);
                drawBillboard(buffer, poseStack, texture("electra_idle"), center, cameraPosition,
                        size, size, (int) (210 * flicker), 255, 255, 255, 0.0F);
                drawBillboard(buffer, poseStack, texture("electra_idle"), center, cameraPosition,
                        size * 0.7F, size * 0.7F, (int) (140 * flicker), 190, 240, 255, 90.0F);
            }
            case SPIN -> {
                float rotation = (gameTime + partialTick) * 6.0F;
                drawBillboard(buffer, poseStack, texture("electra_idle"), center, cameraPosition,
                        size, size, 190, 255, 235, 200, rotation);
            }
            case POOL -> {
                int frame = (int) ((gameTime / KISSEL_FRAME_TICKS) % KISSEL_FRAMES);
                float v0 = frame / (float) KISSEL_FRAMES;
                float v1 = (frame + 1) / (float) KISSEL_FRAMES;
                drawPool(buffer, poseStack, texture("kissel_strip"), instance,
                        cameraPosition, 220, 225, 255, 255, 0.0F, v0, v1);
            }
            case POOL_PULSE -> {
                float pulse = 0.7F + 0.3F * Mth.sin((gameTime + partialTick) * 0.1F);
                drawPool(buffer, poseStack, texture("trampoline_idle"), instance,
                        cameraPosition, (int) (170 * pulse), 255, 255, 255, 0.0F, 0.0F, 1.0F);
            }
            case STEAM -> {
                for (int index = -1; index <= 1; index++) {
                    float offset = index * size / 3.0F;
                    ResourceLocation texture = texture((gameTime / 20 + index) % 2 == 0 ? "steam1" : "steam2");
                    float rise = ((gameTime % 40) + partialTick) / 40.0F;
                    Vec3 position = new Vec3(center.x + offset, baseY + rise * 1.5D, center.z + offset * 0.5D);
                    drawBillboard(buffer, poseStack, texture, position, cameraPosition,
                            size * 0.5F, size * 0.8F, 110, 255, 255, 255, 0.0F);
                }
            }
            case EYE -> {
                float rotation = (gameTime + partialTick) * 2.0F;
                drawBillboard(buffer, poseStack, texture("funnel_eye"), center, cameraPosition,
                        size, size, 235, 255, 255, 255, rotation);
            }
            case FIRE -> {
                ResourceLocation texture = texture("fire" + (1 + (int) ((gameTime / 5) % 4)));
                float flicker = 0.8F + 0.2F * Mth.sin((gameTime + partialTick) * 0.9F);
                drawBillboard(buffer, poseStack, texture, center, cameraPosition,
                        size * 0.8F, size * 0.9F, (int) (230 * flicker), 255, 255, 255, 0.0F);
            }
            case BUBBLE -> {
                float pulse = 0.9F + 0.1F * Mth.sin((gameTime + partialTick) * 0.15F);
                drawBillboard(buffer, poseStack, texture("bubble"), center, cameraPosition,
                        size * pulse, size * pulse, 200, 190, 210, 255, (gameTime + partialTick) * 0.5F);
            }
        }
    }

    private static void drawTriggers(MultiBufferSource.BufferSource buffer, PoseStack poseStack,
                                     List<AnomalyClientStore.Trigger> triggers, Vec3 cameraPosition,
                                     long gameTime, String dimensionId) {
        for (AnomalyClientStore.Trigger trigger : triggers) {
            if (trigger.expireGameTime() <= gameTime) {
                AnomalyClientStore.removeTrigger(trigger);
                continue;
            }
            Vec3 position = new Vec3(trigger.x(), trigger.y(), trigger.z());
            if (position.distanceToSqr(cameraPosition) > MAX_RENDER_DISTANCE_SQR) {
                continue;
            }
            float progress = (trigger.expireGameTime() - gameTime) / 15.0F;
            float scale = 1.0F + 2.0F * (1.0F - progress);
            int alpha = (int) (220 * progress);
            ResourceLocation texture = texture(textureName(trigger.type()));
            drawBillboard(buffer, poseStack, texture, position, cameraPosition,
                    scale, scale, alpha, 255, 255, 255, 0.0F);
        }
    }

    private static String textureName(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> "electra_active";
            case KISSEL, BLACKHOLE -> "bubble";
            case CAROUSEL -> "electra_idle";
            case TRAMPOLINE -> "trampoline_idle";
            case STEAM -> "steam1";
            case FUNNEL -> "funnel_eye";
            case LIGHTER -> "fire1";
        };
    }

    /** Upright camera-facing quad anchored at the given position (bottom center). */
    private static void drawBillboard(MultiBufferSource.BufferSource buffer, PoseStack poseStack,
                                      ResourceLocation texture, Vec3 position, Vec3 cameraPosition,
                                      float size, float height, int alpha, int red, int green, int blue,
                                      float rotationDegrees) {
        if (alpha <= 0) {
            return;
        }
        float cameraYaw = Minecraft.getInstance().gameRenderer.getMainCamera().getYRot();
        poseStack.pushPose();
        poseStack.translate(position.x - cameraPosition.x, position.y - cameraPosition.y,
                position.z - cameraPosition.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - cameraYaw));
        if (rotationDegrees != 0.0F) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(rotationDegrees));
        }
        float half = size / 2.0F;
        vertex(buffer, poseStack, texture, -half, 0.0F, 0.0F, red, green, blue, alpha, 0.0F, 1.0F);
        vertex(buffer, poseStack, texture, half, 0.0F, 0.0F, red, green, blue, alpha, 1.0F, 1.0F);
        vertex(buffer, poseStack, texture, half, height, 0.0F, red, green, blue, alpha, 1.0F, 0.0F);
        vertex(buffer, poseStack, texture, -half, height, 0.0F, red, green, blue, alpha, 0.0F, 0.0F);
        poseStack.popPose();
    }

    /** Horizontal quad covering the region footprint at the region floor. */
    private static void drawPool(MultiBufferSource.BufferSource buffer, PoseStack poseStack,
                                 ResourceLocation texture, AnomalyInstance instance, Vec3 cameraPosition,
                                 int alpha, int red, int green, int blue, float rotationDegrees,
                                 float v0, float v1) {
        if (alpha <= 0) {
            return;
        }
        Vec3 center = instance.center();
        float halfX = instance.region().sizeX() / 2.0F;
        float halfZ = instance.region().sizeZ() / 2.0F;
        float y = instance.region().min().getY() + 0.05F;
        poseStack.pushPose();
        poseStack.translate(center.x - cameraPosition.x, y - cameraPosition.y,
                center.z - cameraPosition.z);
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        if (rotationDegrees != 0.0F) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(rotationDegrees));
        }
        vertex(buffer, poseStack, texture, -halfX, -halfZ, 0.0F, red, green, blue, alpha, 0.0F, v1);
        vertex(buffer, poseStack, texture, halfX, -halfZ, 0.0F, red, green, blue, alpha, 1.0F, v1);
        vertex(buffer, poseStack, texture, halfX, halfZ, 0.0F, red, green, blue, alpha, 1.0F, v0);
        vertex(buffer, poseStack, texture, -halfX, halfZ, 0.0F, red, green, blue, alpha, 0.0F, v0);
        poseStack.popPose();
    }

    private static void vertex(MultiBufferSource.BufferSource buffer, PoseStack poseStack,
                               ResourceLocation texture, float x, float y, float z,
                               int red, int green, int blue, int alpha, float u, float v) {
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityTranslucent(texture));
        Vector3f normal = poseStack.last().normal().transform(new Vector3f(0.0F, 1.0F, 0.0F));
        consumer.vertex(poseStack.last().pose(), x, y, z)
                .color(red, green, blue, alpha)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(normal.x(), normal.y(), normal.z())
                .endVertex();
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/anomaly/" + name + ".png");
    }
}
