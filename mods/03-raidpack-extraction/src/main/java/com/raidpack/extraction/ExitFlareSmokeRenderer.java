package com.raidpack.extraction;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Late-pass procedural renderer for extraction flare smoke.
 * Runs at {@link RenderLevelStageEvent.Stage#AFTER_LEVEL} after Oculus/shaderpack
 * composition, reading world depth without writing to it so volumetric fog, clouds
 * and scenery behind the smoke remain completely intact.
 */
public final class ExitFlareSmokeRenderer extends RenderStateShard {
    private static final ResourceLocation SHADER_ID = new ResourceLocation(ExampleMod.MODID, "flare_smoke");
    private static final MultiBufferSource.BufferSource BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(32768));

    private static ShaderInstance flareSmokeShader;
    private static Matrix4f capturedView;
    private static Matrix4f capturedProjection;
    private static FrustumIntersection capturedFrustum;
    private static ClientLevel capturedLevel;
    private static float capturedFogEnd;
    private static float[] capturedFogColor;

    private static final RenderType SMOKE_TYPE = RenderType.create("projecty_flare_smoke",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> flareSmokeShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    private ExitFlareSmokeRenderer() {
        super("projecty_flare_smoke_root", () -> {}, () -> {});
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) throws IOException {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    SHADER_ID, DefaultVertexFormat.POSITION_COLOR_TEX),
                    shader -> flareSmokeShader = shader);
        }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class ForgeEvents {
        private ForgeEvents() {}

        @SubscribeEvent(priority = EventPriority.LOW)
        public static void onRenderLevelStage(RenderLevelStageEvent event) {
            Minecraft mc = Minecraft.getInstance();
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                // Forge's AFTER_LEVEL PoseStack already contains projection; capture world view and fog earlier.
                capturedView = new Matrix4f(event.getPoseStack().last().pose());
                capturedProjection = new Matrix4f(event.getProjectionMatrix());
                capturedFrustum = new FrustumIntersection(new Matrix4f(capturedProjection).mul(capturedView));
                capturedLevel = mc.level;
                capturedFogEnd = RenderSystem.getShaderFogEnd();
                float[] fog = RenderSystem.getShaderFogColor();
                capturedFogColor = fog != null && fog.length >= 3
                        ? new float[]{fog[0], fog[1], fog[2]} : null;
                return;
            }
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

            Matrix4f view = capturedView;
            Matrix4f projection = capturedProjection;
            FrustumIntersection frustum = capturedFrustum;
            float fogEnd = capturedFogEnd;
            float[] fogColor = capturedFogColor;
            capturedView = null;
            capturedProjection = null;
            capturedFrustum = null;
            capturedFogColor = null;

            if (mc.level == null || capturedLevel != mc.level || view == null || projection == null
                    || frustum == null || flareSmokeShader == null) {
                return;
            }

            List<BlockPos> flares = ExitFlareLightClient.activeFlares(mc.level);
            if (flares.isEmpty()) return;

            float partial = event.getPartialTick();
            float rain = mc.level.getRainLevel(partial);
            double maxRange = ExitFlareSmokeMesh.effectiveMaxRange(
                    mc.options.getEffectiveRenderDistance(), fogEnd, rain);
            if (maxRange <= 0.0) return;

            Vec3 camera = event.getCamera().getPosition();

            List<VisibleFlare> visible = new ArrayList<>(flares.size());
            for (BlockPos pos : flares) {
                if (!mc.level.hasChunkAt(pos)) continue;
                double ox = pos.getX() + 0.5D;
                double oy = pos.getY() + 0.14D;
                double oz = pos.getZ() + 0.5D;
                double rx = ox - camera.x;
                double ry = oy - camera.y;
                double rz = oz - camera.z;
                double distSq = rx * rx + ry * ry + rz * rz;
                if (distSq > maxRange * maxRange) continue;
                // Wide bounds cover the wind-bent 30-block plume so it never pops near screen edges.
                if (!frustum.testAab((float) (rx - 18.0), (float) (ry - 2.0), (float) (rz - 18.0),
                        (float) (rx + 18.0), (float) (ry + 40.0), (float) (rz + 18.0))) {
                    continue;
                }
                visible.add(new VisibleFlare(pos, ox, oy, oz, Math.sqrt(distSq)));
            }
            if (visible.isEmpty()) return;

            visible.sort(Comparator.comparingDouble(VisibleFlare::distance).reversed());

            double seconds = ((mc.level.getGameTime() % 24000L) + partial) / 20.0;
            float daylight = computeDaylight(mc.level, partial);
            float[] hazeRgb = resolveHazeRgb(fogColor, daylight, rain);

            try (FlareRenderPass ignored = new FlareRenderPass(mc, projection)) {
                setUniform(flareSmokeShader, "FlowTime", (float) seconds);
                setUniform(flareSmokeShader, "Daylight", daylight);

                PoseStack poses = new PoseStack();
                poses.last().pose().set(view);

                for (VisibleFlare flare : visible) {
                    float hazeBlend = ExitFlareSmokeMesh.hazeStrength(flare.distance(), maxRange, rain);
                    setUniform4(flareSmokeShader, "HazeColor", hazeRgb[0], hazeRgb[1], hazeRgb[2], hazeBlend);

                    poses.pushPose();
                    poses.translate(flare.ox() - camera.x, flare.oy() - camera.y, flare.oz() - camera.z);
                    VertexConsumer consumer = BUFFERS.getBuffer(SMOKE_TYPE);
                    long seed = flare.pos().asLong();
                    ExitFlareSmokeMesh.emit(consumer, poses.last().pose(),
                            camera.x - flare.ox(), camera.y - flare.oy(), camera.z - flare.oz(),
                            seconds, seed, maxRange);
                    BUFFERS.endBatch(SMOKE_TYPE);
                    poses.popPose();
                }
            }
        }
    }

    private record VisibleFlare(BlockPos pos, double ox, double oy, double oz, double distance) {
    }

    private static float computeDaylight(ClientLevel level, float partialTick) {
        double phase = (Math.floorMod(level.getDayTime(), 24000L) + partialTick - 6000.0) * Math.PI / 12000.0;
        float sun = (float) Math.max(0.0, Math.min(1.0, Math.cos(phase) * 2.0 + 0.5));
        float rain = level.getRainLevel(partialTick);
        return sun * (1.0F - rain * 0.22F);
    }

    private static float[] resolveHazeRgb(float[] fogColor, float daylight, float rain) {
        if (fogColor != null && fogColor.length >= 3
                && Float.isFinite(fogColor[0]) && Float.isFinite(fogColor[1]) && Float.isFinite(fogColor[2])) {
            float lum = fogColor[0] + fogColor[1] + fogColor[2];
            if (lum > 0.005F || daylight <= 0.1F) {
                return new float[]{
                        Math.max(0.0F, Math.min(1.0F, fogColor[0])),
                        Math.max(0.0F, Math.min(1.0F, fogColor[1])),
                        Math.max(0.0F, Math.min(1.0F, fogColor[2]))
                };
            }
        }
        return computeHazeRgb(daylight, rain);
    }

    private static float[] computeHazeRgb(float daylight, float rain) {
        float nightR = 0.08F, nightG = 0.09F, nightB = 0.12F;
        float dayR = 0.48F - rain * 0.08F;
        float dayG = 0.51F - rain * 0.08F;
        float dayB = 0.54F - rain * 0.07F;
        return new float[]{
                nightR + (dayR - nightR) * daylight,
                nightG + (dayG - nightG) * daylight,
                nightB + (dayB - nightB) * daylight
        };
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        var uniform = shader.getUniform(name);
        if (uniform != null) uniform.set(value);
    }

    private static void setUniform4(ShaderInstance shader, String name, float x, float y, float z, float w) {
        var uniform = shader.getUniform(name);
        if (uniform != null) uniform.set(x, y, z, w);
    }

    /** Preserves and restores GL/RenderSystem state around the late world pass. */
    private static final class FlareRenderPass implements AutoCloseable {
        private final int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        private final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        private final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        private final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        private final int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        private final int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        private final int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        private final int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        private final int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        private final int sceneTexture;
        private final int shaderTexture = RenderSystem.getShaderTexture(0);
        private final ShaderInstance shader = RenderSystem.getShader();
        private final float[] color = RenderSystem.getShaderColor().clone();
        private final Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        private final VertexSorting sorting = RenderSystem.getVertexSorting();
        private final int[] viewport = new int[4];
        private final int[] colorMask = new int[4];

        FlareRenderPass(Minecraft mc, Matrix4f worldProjection) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colorMask);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            sceneTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.setProjectionMatrix(new Matrix4f(worldProjection), VertexSorting.DISTANCE_TO_ORIGIN);
            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.pushPose();
            modelView.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.colorMask(true, true, true, true);
        }

        @Override
        public void close() {
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShaderTexture(0, shaderTexture);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(sceneTexture);
            RenderSystem.activeTexture(activeTexture);
            GlStateManager._bindTexture(texture);
            GlStateManager._glUseProgram(program);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthMask);
            RenderSystem.depthFunc(depthFunc);
            RenderSystem.colorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }
}
