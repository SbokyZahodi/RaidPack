package com.example.examplemod.compat.oculus;

import com.google.common.collect.ImmutableSet;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.fml.ModList;
import org.joml.Vector2f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/** Hysteria 1.2.1 gbuffer contract. Pack-owned targets are resized/freed by Oculus. */
public final class HysteriaGrassPipeline {
    private static Method manager, currentPipeline, packName, unlock;
    private static Class<?> pipelineType;
    private static Field targetsField, resolverField, packField, cachedVector;
    private static Object checkedPipeline;
    private static Binding binding;
    static {
        if (ModList.get().isLoaded("oculus")) {
            try {
                Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
                manager = iris.getMethod("getPipelineManager");
                packName = iris.getMethod("getCurrentPackName");
                currentPipeline = Class.forName("net.irisshaders.iris.pipeline.PipelineManager").getMethod("getPipelineNullable");
                pipelineType = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline");
                targetsField = field(pipelineType, "renderTargets");
                resolverField = field(pipelineType, "resolver");
                packField = field(pipelineType, "pack");
                cachedVector = field(Class.forName("net.irisshaders.iris.uniforms.custom.cached.VectorCachedUniform"), "cached");
                unlock = Class.forName("net.irisshaders.iris.gl.blending.DepthColorStorage").getMethod("unlockDepthColor");
            } catch (ReflectiveOperationException | LinkageError exception) {
                manager = null;
                LogUtils.getLogger().warn("Project Y native grass compatibility is unavailable", exception);
            }
        }
    }
    private HysteriaGrassPipeline() { }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** No GL mutation: safe while deciding which Forge stage should draw this frame. */
    public static boolean available() {
        if (manager == null) return false;
        try {
            Object pipeline = currentPipeline.invoke(manager.invoke(null));
            if (pipeline == checkedPipeline) return binding != null;
            checkedPipeline = pipeline;
            binding = null;
            String name = (String) packName.invoke(null);
            if (!pipelineType.isInstance(pipeline) || name == null || !name.toLowerCase(Locale.ROOT).startsWith("hysteria")) return false;
            binding = new Binding(pipeline);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LogUtils.getLogger().warn("Project Y cannot use this Hysteria gbuffer; retaining the late grass pass", exception);
            return false;
        }
    }

    /** Apply after ShaderInstance.apply(), which otherwise locks writes for custom core shaders. */
    public static void begin() {
        try { binding.begin(); }
        catch (ReflectiveOperationException exception) { throw new IllegalStateException("Cannot bind Hysteria grass targets", exception); }
    }

    public static void uniforms(ShaderInstance shader) {
        try {
            Vector2f jitter = binding.taa ? (Vector2f) cachedVector.get(binding.jitter) : null;
            shader.getUniform("RasterOffset").set(jitter == null ? 0 : jitter.x * (binding.taau ? 1 : .66f),
                    jitter == null ? 0 : jitter.y * (binding.taau ? 1 : .66f));
            shader.getUniform("RasterScale").set(binding.scale);
        } catch (IllegalAccessException exception) { throw new IllegalStateException("Cannot read Hysteria jitter", exception); }
    }

    private static final class Binding {
        final Object targets, pipeline, jitter;
        final Method depthTexture, createFramebuffer, destroyFramebuffer, framebufferId;
        final boolean taa, taau;
        final float scale;
        Object framebuffer;
        int depth = -1;

        Binding(Object pipeline) throws ReflectiveOperationException {
            this.pipeline = pipeline;
            Object resolver = resolverField.get(pipeline);
            Class<?> idType = Class.forName("net.irisshaders.iris.shaderpack.loading.ProgramId");
            Object source = resolver.getClass().getMethod("resolveNullable", idType).invoke(resolver, idType.getField("TerrainCutout").get(null));
            @SuppressWarnings("unchecked")
            var fragment = (java.util.Optional<String>) source.getClass().getMethod("getFragmentSource").invoke(source);
            if (fragment.isEmpty() || !fragment.get().contains("gbuffer_data_0.x") || !fragment.get().contains("pack_unorm_2x8"))
                throw new IllegalStateException("Unrecognized Hysteria material layout");
            targets = targetsField.get(pipeline);
            Class<?> targetType = targets.getClass();
            depthTexture = targetType.getMethod("getDepthTexture");
            createFramebuffer = targetType.getMethod("createGbufferFramebuffer", ImmutableSet.class, int[].class);
            Class<?> fbType = Class.forName("net.irisshaders.iris.gl.framebuffer.GlFramebuffer");
            destroyFramebuffer = targetType.getMethod("destroyFramebuffer", fbType);
            framebufferId = fbType.getMethod("getId");
            Object pack = packField.get(pipeline);
            Object options = pack.getClass().getMethod("getShaderPackOptions").invoke(pack);
            Object values = options.getClass().getMethod("getOptionValues").invoke(options);
            Class<?> valueType = Class.forName("net.irisshaders.iris.shaderpack.option.values.OptionValues");
            Method bool = valueType.getMethod("getBooleanValueOrDefault", String.class);
            taa = (boolean) bool.invoke(values, "TAA");
            taau = (boolean) bool.invoke(values, "TAAU");
            scale = taa && taau ? Float.parseFloat((String) valueType.getMethod("getStringValueOrDefault", String.class)
                    .invoke(values, "TAAU_RENDER_SCALE")) : 1f;
            if (!(scale >= .5f && scale <= 1)) throw new IllegalStateException("Invalid Hysteria render scale");
            Object uniforms = pipelineType.getMethod("getCustomUniforms").invoke(pipeline);
            jitter = uniforms.getClass().getMethod("getVariable", String.class).invoke(uniforms, "taa_offset");
            if (taa && !(cachedVector.get(jitter) instanceof Vector2f)) throw new IllegalStateException("Missing Hysteria jitter");
        }

        void begin() throws ReflectiveOperationException {
            int nextDepth = (int) depthTexture.invoke(targets);
            boolean recreated = framebuffer == null || depth != nextDepth;
            if (recreated) {
                if (framebuffer != null) destroyFramebuffer.invoke(targets, framebuffer);
                Object flipped = pipelineType.getMethod("getFlippedAfterPrepare").invoke(pipeline);
                framebuffer = createFramebuffer.invoke(targets, flipped, new int[]{1, 2});
                depth = nextDepth;
            }
            unlock.invoke(null);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, (int) framebufferId.invoke(framebuffer));
            if (recreated && GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Hysteria grass framebuffer is incomplete");
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend(); // Packed materials must never be alpha blended.
        }
    }
}
