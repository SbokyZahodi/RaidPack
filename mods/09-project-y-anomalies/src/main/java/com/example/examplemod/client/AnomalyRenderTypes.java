package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.example.examplemod.ExampleMod;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.IOException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;

import java.util.HashMap;
import java.util.Map;

/**
 * Blend modes for anomaly VFX. The reference art is authored for additive
 * light (dark background, bright core): drawn with plain alpha blending it
 * shows the infamous black boxes, so every glow layer goes through
 * {@link #additive(ResourceLocation)} while true-translucency art (pools,
 * steam) keeps {@code entityTranslucent}. Line geometry (bolts and streaks) uses
 * vanilla {@link RenderType#lightning()}.
 *
 * <p>Extends {@link RenderStateShard} for protected access to the vanilla
 * composite-state shards — the standard Forge way to declare custom types.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AnomalyRenderTypes extends RenderStateShard {
    private static ShaderInstance flowShader;
    private static ShaderInstance fireShader;
    private static ShaderInstance heatShader;
    private static ShaderInstance emberShader;
    private static ShaderInstance volumeShader;
    private static ShaderInstance volumeScreenShader;
    private static volatile boolean shaderPackFallback;
    private static volatile boolean irisApiResolved;
    private static java.lang.reflect.Method shaderPackInUseMethod;
    private static Object irisApi;

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_flow"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> flowShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_fire"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> fireShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_heat"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> heatShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_ember"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> emberShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_volume"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> volumeShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_volume_screen"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> volumeScreenShader = shader);
    }

    public static void setTime(float seconds) {
        if (fireShader != null && fireShader.getUniform("FlowTime") != null) {
            fireShader.getUniform("FlowTime").set(seconds);
        }
        if (flowShader != null && flowShader.getUniform("FlowTime") != null) {
            flowShader.getUniform("FlowTime").set(seconds);
        }
        if (heatShader != null && heatShader.getUniform("FlowTime") != null) {
            heatShader.getUniform("FlowTime").set(seconds);
        }
        if (emberShader != null && emberShader.getUniform("FlowTime") != null) {
            emberShader.getUniform("FlowTime").set(seconds);
        }
        if (volumeShader != null && volumeShader.getUniform("FlowTime") != null) {
            volumeShader.getUniform("FlowTime").set(seconds);
        }
        if (volumeScreenShader != null && volumeScreenShader.getUniform("FlowTime") != null) {
            volumeScreenShader.getUniform("FlowTime").set(seconds);
        }
    }

    static boolean volumeReady() {
        return !shaderPackFallback && volumeShader != null;
    }

    /**
     * Iris replaces mod-provided core shaders while a shader pack is active.
     * Refresh this once per world-render pass so the geometry can use a
     * vanilla shader-compatible material instead of disappearing entirely.
     */
    public static void refreshShaderPackState() {
        shaderPackFallback = isShaderPackInUse();
    }

    /** Whether mesh writers must emit the POSITION_COLOR fallback format. */
    public static boolean usesShaderPackFallback() {
        return shaderPackFallback;
    }

    private static boolean isShaderPackInUse() {
        resolveIrisApi();
        if (irisApi == null || shaderPackInUseMethod == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(shaderPackInUseMethod.invoke(irisApi));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** Resolve Iris reflectively; Oculus/Iris stays an optional dependency. */
    private static void resolveIrisApi() {
        if (irisApiResolved) {
            return;
        }
        synchronized (AnomalyRenderTypes.class) {
            if (irisApiResolved) {
                return;
            }
            try {
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = apiClass.getMethod("getInstance").invoke(null);
                shaderPackInUseMethod = apiClass.getMethod("isShaderPackInUse");
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                irisApi = null;
                shaderPackInUseMethod = null;
            } finally {
                irisApiResolved = true;
            }
        }
    }

    /** Vanilla shader with the two-sided, non-depth-writing state our sheets require. */
    private static final RenderType SHADER_PACK_FALLBACK = RenderType.create("projecty_anomaly_compat",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LIGHTNING_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(WEATHER_TARGET)
                    .createCompositeState(false));

    private static final RenderType FIELD = RenderType.create("projecty_anomaly_field",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> flowShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    /** Field material, or the vanilla shader-pack-safe material when needed. */
    public static RenderType field() { return shaderPackFallback ? SHADER_PACK_FALLBACK : FIELD; }

    private static final RenderType FIRE = RenderType.create("projecty_anomaly_fire",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> fireShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    public static RenderType fire() { return shaderPackFallback ? SHADER_PACK_FALLBACK : FIRE; }

    private static final RenderType HEAT = RenderType.create("projecty_anomaly_heat",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> heatShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    /** Near-transparent hot-air shimmer for the lighter idle state. */
    public static RenderType heat() { return shaderPackFallback ? SHADER_PACK_FALLBACK : HEAT; }

    private static final RenderType EMBER = RenderType.create("projecty_anomaly_ember",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> emberShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    public static RenderType ember() { return shaderPackFallback ? SHADER_PACK_FALLBACK : EMBER; }

    private static final RenderType VOLUME = RenderType.create("projecty_anomaly_volume",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> volumeShader))
                    .setTextureState(new EmptyTextureStateShard(() -> {
                        if (AnomalySceneCapture.target() != null) {
                            RenderSystem.setShaderTexture(0, AnomalySceneCapture.target().getColorTextureId());
                        }
                    }, () -> {
                    }))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    static RenderType volume() {
        return VOLUME;
    }

    static void bindVolume(AnomalyType type, AnomalyVolumeParams.Shape shape, Vec3 camera,
                           float strength, float density, float mode) {
        bindVolume(volumeShader, type, shape, camera, strength, density, mode);
    }

    static void drawVolumeScreen(AnomalyType type, float strength, float density) {
        if (volumeScreenShader == null || AnomalySceneCapture.target() == null) {
            return;
        }
        bindVolume(volumeScreenShader, type, AnomalyVolumeParams.shape(type), Vec3.ZERO, strength, density, 1.0F);
        RenderSystem.setShader(() -> volumeScreenShader);
        RenderSystem.setShaderTexture(0, AnomalySceneCapture.target().getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableCull();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
        buffer.vertex(-1.0D, -1.0D, 0.0D).color(255, 255, 255, 255).uv(0.0F, 0.0F).endVertex();
        buffer.vertex(1.0D, -1.0D, 0.0D).color(255, 255, 255, 255).uv(1.0F, 0.0F).endVertex();
        buffer.vertex(1.0D, 1.0D, 0.0D).color(255, 255, 255, 255).uv(1.0F, 1.0F).endVertex();
        buffer.vertex(-1.0D, 1.0D, 0.0D).color(255, 255, 255, 255).uv(0.0F, 1.0F).endVertex();
        tesselator.end();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    private static void bindVolume(ShaderInstance shader, AnomalyType type, AnomalyVolumeParams.Shape shape,
                                   Vec3 camera, float strength, float density, float mode) {
        if (shader == null || AnomalySceneCapture.target() == null) {
            return;
        }
        shader.setSampler("Sampler0", AnomalySceneCapture.target());
        setUniform(shader, "OutSize", AnomalySceneCapture.width(), AnomalySceneCapture.height());
        setUniform(shader, "VolumeKind", (float) type.ordinal());
        setUniform(shader, "VolumeStrength", strength);
        setUniform(shader, "VolumeChromatic", AnomalyVolumeParams.chromatic(type));
        setUniform(shader, "VolumeDensity", density);
        setUniform(shader, "VolumeMode", mode);
        if (shader.getUniform("VolumeShape") != null) {
            shader.getUniform("VolumeShape").set(shape.rx(), shape.ry(), shape.rz(), shape.yCenter());
        }
        if (shader.getUniform("CameraPos") != null) {
            shader.getUniform("CameraPos").set((float) camera.x, (float) camera.y, (float) camera.z);
        }
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    private static void setUniform(ShaderInstance shader, String name, float x, float y) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(x, y);
        }
    }

    private static final Map<ResourceLocation, RenderType> ADDITIVE_CACHE = new HashMap<>();

    private AnomalyRenderTypes() {
        super("projecty_anomaly", () -> {
        }, () -> {
        });
    }

    /** Additive billboard type for one texture; instances are cached. */
    public static RenderType additive(ResourceLocation texture) {
        return ADDITIVE_CACHE.computeIfAbsent(texture, AnomalyRenderTypes::createAdditive);
    }

    private static RenderType createAdditive(ResourceLocation texture) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setTransparencyState(RenderStateShard.ADDITIVE_TRANSPARENCY)
                .setCullState(RenderStateShard.NO_CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(true);
        return RenderType.create("projecty_anomaly_additive",
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256,
                true, false, state);
    }
}
