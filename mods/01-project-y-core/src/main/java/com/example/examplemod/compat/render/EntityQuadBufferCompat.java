package com.example.examplemod.compat.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/** Optional access only. Wrapped consumers, partial quads and unknown layouts
 * keep the caller's vertex path; complete packets must never bypass their semantics. */
public final class EntityQuadBufferCompat {
    private static boolean failed;
    private static final Oculus IRIS = iris();

    // Suit VAOs use the entity layout and material IDs without inspecting a BufferBuilder.
    private static final class BuilderAccess {
        static final MethodHandle FORMAT = field("f_85658_", VertexFormat.class);
        static final MethodHandle MODE = field("f_85657_", VertexFormat.Mode.class);
        static final MethodHandle UNWRAP = unwrap();
    }

    public static BufferBuilder builder(VertexConsumer consumer) {
        if (failed) return null;
        if (consumer.getClass() == BufferBuilder.class) return (BufferBuilder) consumer;
        MethodHandle unwrap = BuilderAccess.UNWRAP;
        if (failed || unwrap == null || !unwrap.type().parameterType(0).isInstance(consumer)) return null;
        try {
            BufferBuilder builder = (BufferBuilder) unwrap.invoke(consumer);
            return builder.getClass() == BufferBuilder.class ? builder : null;
        }
        catch (Throwable error) { fail(error); return null; }
    }

    public static int stride(BufferBuilder builder) {
        if (builder == null || BuilderAccess.FORMAT == null || BuilderAccess.MODE == null || failed) return 0;
        try {
            if ((VertexFormat.Mode) BuilderAccess.MODE.invokeExact(builder) != VertexFormat.Mode.QUADS) return 0;
            if (IRIS != null && (int) IRIS.pending.invoke(builder) != 0) return 0;
            VertexFormat format = (VertexFormat) BuilderAccess.FORMAT.invokeExact(builder);
            if (format.equals(DefaultVertexFormat.NEW_ENTITY)) return EntityQuadPacket.ENTITY_STRIDE;
            if (IRIS != null && format == IRIS.format) return EntityQuadPacket.IRIS_STRIDE;
        } catch (Throwable error) { fail(error); }
        return 0;
    }

    public static long ids() {
        if (IRIS == null || failed) return 0;
        try {
            int entity = (int) IRIS.entity.invokeExact(), block = (int) IRIS.block.invokeExact(), item = (int) IRIS.item.invokeExact();
            return (entity & 65535L) | (block & 65535L) << 16 | (item & 65535L) << 32;
        } catch (Throwable error) { fail(error); return 0; }
    }

    /** Format a new NEW_ENTITY builder will use. An unknown layout cannot reuse a baked VAO. */
    public static VertexFormat currentEntityFormat() {
        if (failed) return null;
        if (IRIS == null) return DefaultVertexFormat.NEW_ENTITY;
        try {
            return (boolean) IRIS.extended.invokeExact() ? IRIS.format : DefaultVertexFormat.NEW_ENTITY;
        } catch (Throwable error) { fail(error); return null; }
    }

    private static MethodHandle field(String name, Class<?> type) {
        try { return MethodHandles.lookup().unreflectGetter(ObfuscationReflectionHelper.findField(BufferBuilder.class, name))
                .asType(MethodType.methodType(type, BufferBuilder.class)); }
        catch (ReflectiveOperationException | RuntimeException error) { fail(error); return null; }
    }
    private static MethodHandle unwrap() {
        try { return MethodHandles.publicLookup().findVirtual(Class.forName("me.jellysquid.mods.sodium.client.render.vertex.buffer.SodiumBufferBuilder"),
                "getOriginalBufferBuilder", MethodType.methodType(BufferBuilder.class)); }
        catch (ClassNotFoundException ignored) { return null; }
        catch (ReflectiveOperationException | LinkageError error) { fail(error); return null; }
    }
    private static Oculus iris() {
        try {
            Class<?> formats = Class.forName("net.irisshaders.iris.vertices.IrisVertexFormats");
            VertexFormat f = (VertexFormat) formats.getField("ENTITY").get(null);
            var names = f.getElementAttributeNames();
            if (f.getVertexSize() != 56 || names.size() != 11
                    || !names.subList(0, 7).equals(DefaultVertexFormat.NEW_ENTITY.getElementAttributeNames())
                    || !names.subList(7, 11).equals(java.util.List.of("iris_Entity", "mc_midTexCoord", "at_tangent", "Padding2"))
                    || f.getOffset(7) != 36 || f.getOffset(8) != 42 || f.getOffset(9) != 50)
                throw new IllegalStateException("Unsupported Oculus entity vertex layout");
            Class<?> stateType = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
            Object state = stateType.getField("INSTANCE").get(null);
            Class<?> settingsType = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
            Object settings = settingsType.getField("INSTANCE").get(null);
            Class<?> extended = Class.forName("net.irisshaders.iris.vertices.IrisExtendedBufferBuilder");
            var lookup = MethodHandles.publicLookup();
            return new Oculus(f, lookup.findVirtual(extended, "iris$vertexCount", MethodType.methodType(int.class)),
                    lookup.findVirtual(stateType, "getCurrentRenderedEntity", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedBlockEntity", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedItem", MethodType.methodType(int.class)).bindTo(state),
                    lookup.findVirtual(settingsType, "shouldUseExtendedVertexFormat", MethodType.methodType(boolean.class)).bindTo(settings));
        } catch (ClassNotFoundException ignored) { return null; }
        catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(error); return null; }
    }
    private static void fail(Throwable error) {
        if (!failed) com.mojang.logging.LogUtils.getLogger().warn("Entity quad packet compatibility unavailable; keeping vertex consumers", error);
        failed = true;
    }
    private record Oculus(VertexFormat format, MethodHandle pending, MethodHandle entity, MethodHandle block,
                          MethodHandle item, MethodHandle extended) {}
}
