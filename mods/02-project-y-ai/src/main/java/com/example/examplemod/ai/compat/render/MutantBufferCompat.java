package com.example.examplemod.ai.compat.render;

import com.example.examplemod.ai.mutant.MutantVertexBatch;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Optional Oculus/Embeddium access; unknown consumers and layouts use normal vertex emission. */
public final class MutantBufferCompat {
    private static final MethodHandle FORMAT = field("f_85658_", VertexFormat.class);
    private static final MethodHandle MODE = field("f_85657_", VertexFormat.Mode.class);
    private static final MethodHandle UNWRAP = unwrapHandle();
    private static final Oculus OCULUS = oculus();
    private static boolean failed;

    private MutantBufferCompat() {}

    public static BufferBuilder builder(VertexConsumer consumer) {
        if (failed) return null;
        if (consumer instanceof BufferBuilder builder) return builder;
        if (UNWRAP == null || !UNWRAP.type().parameterType(0).isInstance(consumer)) return null;
        try { return (BufferBuilder) UNWRAP.invoke(consumer); }
        catch (Throwable error) { fail(error); return null; }
    }

    /** Only the two verified, complete entity layouts can bypass endVertex hooks. */
    public static int stride(BufferBuilder builder) {
        if (failed || FORMAT == null || MODE == null) return 0;
        try {
            if ((VertexFormat.Mode) MODE.invokeExact(builder) != VertexFormat.Mode.TRIANGLES) return 0;
            VertexFormat format = (VertexFormat) FORMAT.invokeExact(builder);
            if (format.equals(DefaultVertexFormat.NEW_ENTITY)) return MutantVertexBatch.ENTITY_STRIDE;
            if (OCULUS != null && format == OCULUS.format) return MutantVertexBatch.OCULUS_STRIDE;
        } catch (Throwable error) { fail(error); }
        return 0;
    }

    public static long entityIds() {
        if (OCULUS == null || failed) return 0;
        try {
            int entity = (int) OCULUS.entity.invokeExact(), block = (int) OCULUS.block.invokeExact();
            int item = (int) OCULUS.item.invokeExact();
            return (entity & 65535L) | (block & 65535L) << 16 | (item & 65535L) << 32;
        } catch (Throwable error) { fail(error); return 0; }
    }

    /** Shader entity IDs belong to the current draw, so shared static VBOs cannot capture them. */
    public static boolean extended() {
        if (failed) return true;
        if (OCULUS == null) return false;
        try { return (boolean) OCULUS.extended.invokeExact(); }
        catch (Throwable error) { fail(error); return true; }
    }

    private static MethodHandle field(String name, Class<?> type) {
        try {
            var field = ObfuscationReflectionHelper.findField(BufferBuilder.class, name);
            return MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(type, BufferBuilder.class));
        } catch (ReflectiveOperationException | RuntimeException error) { fail(error); return null; }
    }

    private static MethodHandle unwrapHandle() {
        try {
            Class<?> consumer = Class.forName("me.jellysquid.mods.sodium.client.render.vertex.buffer.SodiumBufferBuilder");
            return MethodHandles.publicLookup().findVirtual(consumer, "getOriginalBufferBuilder",
                    MethodType.methodType(BufferBuilder.class));
        } catch (ClassNotFoundException ignored) { return null; }
        catch (ReflectiveOperationException | LinkageError error) { fail(error); return null; }
    }

    private static Oculus oculus() {
        try {
            Class<?> formats = Class.forName("net.irisshaders.iris.vertices.IrisVertexFormats");
            VertexFormat format = (VertexFormat) formats.getField("ENTITY").get(null);
            var names = format.getElementAttributeNames();
            if (format.getVertexSize() != MutantVertexBatch.OCULUS_STRIDE
                    || names.size() != 11 || !names.subList(0, 7).equals(DefaultVertexFormat.NEW_ENTITY.getElementAttributeNames())
                    || !names.subList(7, 11).equals(java.util.List.of("iris_Entity", "mc_midTexCoord", "at_tangent", "Padding2"))
                    || format.getOffset(7) != 36 || format.getOffset(8) != 42 || format.getOffset(9) != 50)
                throw new IllegalStateException("Unsupported Oculus entity vertex layout");
            Class<?> stateType = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
            Object state = stateType.getField("INSTANCE").get(null);
            Class<?> settingsType = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
            Object settings = settingsType.getField("INSTANCE").get(null);
            var lookup = MethodHandles.publicLookup();
            return new Oculus(format,
                    lookup.findVirtual(stateType, "getCurrentRenderedEntity", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedBlockEntity", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedItem", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(settingsType, "shouldUseExtendedVertexFormat", MethodType.methodType(boolean.class)).bindTo(settings));
        } catch (ClassNotFoundException ignored) { return null; }
        catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(error); return null; }
    }

    private static void fail(Throwable error) {
        if (!failed) LogUtils.getLogger().warn("Mutant bulk vertex compatibility unavailable; using vertex consumers", error);
        failed = true;
    }

    private record Oculus(VertexFormat format, MethodHandle entity, MethodHandle block, MethodHandle item,
                          MethodHandle extended) {}
}
