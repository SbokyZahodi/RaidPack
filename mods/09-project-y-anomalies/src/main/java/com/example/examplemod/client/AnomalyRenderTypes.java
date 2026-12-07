package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.platform.GlStateManager;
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
 * steam) keeps alpha blending. Procedural geometry uses custom core shaders
 * in the final world pass, after external shader-pack composition.
 *
 * <p>Extends {@link RenderStateShard} for protected access to the vanilla
 * composite-state shards — the standard Forge way to declare custom types.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AnomalyRenderTypes extends RenderStateShard {
    private static ShaderInstance flowShader;
    private static ShaderInstance energyShader;
    private static ShaderInstance ribbonShader;
    private static ShaderInstance kisselShader;
    private static ShaderInstance singularityShader;
    private static ShaderInstance steamShader;
    private static ShaderInstance fireShader;
    private static ShaderInstance heatShader;
    private static ShaderInstance emberShader;
    private static ShaderInstance volumeShader;
    private static ShaderInstance volumeScreenShader;

    private static final TransparencyStateShard ADDITIVE_ALPHA_TRANSPARENCY = new TransparencyStateShard(
            "projecty_additive_alpha",
            () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            },
            () -> {
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            });

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_flow"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> flowShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_energy"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> energyShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_ribbon"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> ribbonShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_kissel"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> kisselShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_singularity"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> singularityShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "anomaly_steam"), DefaultVertexFormat.POSITION_COLOR_TEX),
                shader -> steamShader = shader);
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
        for (ShaderInstance shader : new ShaderInstance[]{flowShader, energyShader, ribbonShader,
                kisselShader, singularityShader, steamShader, fireShader, heatShader, emberShader,
                volumeShader, volumeScreenShader}) {
            if (shader != null) setUniform(shader, "FlowTime", seconds);
        }
    }

    static float brightness(AnomalyType type) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        return AnomalyPresentation.nightBrightness(type, level == null ? 1.0F
                : AnomalyPresentation.daylight(level.getDayTime(), 1.0F));
    }

    static void setBrightness(float brightness) {
        for (ShaderInstance shader : new ShaderInstance[]{flowShader, energyShader, ribbonShader,
                kisselShader, singularityShader, steamShader, fireShader,
                heatShader, emberShader, volumeShader, volumeScreenShader}) {
            if (shader != null) setUniform(shader, "NightBrightness", brightness);
        }
    }

    static boolean volumeReady() {
        return volumeShader != null;
    }

    private static final RenderType FIELD = RenderType.create("projecty_anomaly_field",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> flowShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Procedural material drawn after the external shader pipeline finishes. */
    public static RenderType field() { return FIELD; }

    private static final RenderType ENERGY = RenderType.create("projecty_anomaly_energy",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> energyShader))
                    .setTransparencyState(ADDITIVE_ALPHA_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Additive luminous plasma arcs, coronas and glowing droplets. */
    static RenderType energy() { return ENERGY; }

    private static final RenderType RIBBON = RenderType.create("projecty_anomaly_ribbon",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> ribbonShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Directional wind/dust ribbons and 3D tumbling debris shards. */
    static RenderType ribbon() { return RIBBON; }

    private static final RenderType KISSEL = RenderType.create("projecty_anomaly_kissel",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> kisselShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Cellular bioluminescent acid surface for Kissel pools. */
    static RenderType kissel() { return KISSEL; }

    private static final RenderType SINGULARITY = RenderType.create("projecty_anomaly_singularity",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> singularityShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Event horizon core and tilted accretion disk for Blackhole anomalies. */
    static RenderType singularity() { return SINGULARITY; }

    private static final RenderType STEAM = RenderType.create("projecty_anomaly_steam",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> steamShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    static RenderType steam() { return STEAM; }

    private static final RenderType FIRE = RenderType.create("projecty_anomaly_fire",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> fireShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    public static RenderType fire() { return FIRE; }

    private static final RenderType HEAT = RenderType.create("projecty_anomaly_heat",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> heatShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    /** Near-transparent hot-air shimmer for the lighter idle state. */
    public static RenderType heat() { return HEAT; }

    private static final RenderType EMBER = RenderType.create("projecty_anomaly_ember",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> emberShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(MAIN_TARGET)
                    .createCompositeState(false));

    public static RenderType ember() { return EMBER; }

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
                    .setCullState(CULL)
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
        setUniform(shader, "NightBrightness", brightness(type));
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
