package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.example.examplemod.ExampleMod;
import net.minecraft.client.renderer.ShaderInstance;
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
 * steam) keeps {@code entityTranslucent}. Line geometry (bolts, rings) uses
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
    }

    private static final RenderType FIELD = RenderType.create("projecty_anomaly_field",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 65536, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> flowShader))
                    // ONE + ONE ignores alpha, including fully transparent ribbon edges.
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    /** Alpha-composited volume detail; transparent edges contribute no color. */
    public static RenderType field() { return FIELD; }

    private static final RenderType FIRE = RenderType.create("projecty_anomaly_fire",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 32768, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> fireShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    public static RenderType fire() { return FIRE; }

    private static final RenderType HEAT = RenderType.create("projecty_anomaly_heat",
            DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> heatShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));

    /** Near-transparent hot-air shimmer for the lighter idle state. */
    public static RenderType heat() { return HEAT; }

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
