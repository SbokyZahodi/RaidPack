package com.example.examplemod.compat.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import org.joml.Vector3f;

/** Executes installed Oculus math against its own NIO quad view, without game mixins/GL. */
public class EntityQuadPacketReference implements AutoCloseable {
    private final URLClassLoader loader;
    private final Object view;
    private final MethodHandle setup, normal, tangent, pack;
    private final Vector3f n = new Vector3f();

    public EntityQuadPacketReference(Path jar) throws Throwable {
        loader = new URLClassLoader(new java.net.URL[] {jar.toUri().toURL()}, getClass().getClassLoader());
        Class<?> quad = loader.loadClass("net.irisshaders.iris.vertices.views.QuadView");
        Class<?> tri = loader.loadClass("net.irisshaders.iris.vertices.views.TriView");
        Class<?> v = loader.loadClass("net.irisshaders.iris.vertices.BufferBuilderPolygonView");
        Class<?> helper = loader.loadClass("net.irisshaders.iris.vertices.NormalHelper");
        view = v.getConstructor().newInstance();
        var lookup = MethodHandles.publicLookup();
        setup = lookup.findVirtual(v, "setup", MethodType.methodType(void.class, ByteBuffer.class, int.class, int.class, int.class)).bindTo(view);
        normal = lookup.findStatic(helper, "computeFaceNormal", MethodType.methodType(void.class, Vector3f.class, quad))
                .asType(MethodType.methodType(void.class, Vector3f.class, Object.class));
        tangent = lookup.findStatic(helper, "computeTangent", MethodType.methodType(int.class, float.class, float.class, float.class, tri))
                .asType(MethodType.methodType(int.class, float.class, float.class, float.class, Object.class));
        pack = lookup.findStatic(loader.loadClass("net.irisshaders.iris.vertices.NormI8"), "pack",
                MethodType.methodType(int.class, float.class, float.class, float.class, float.class));
    }
    public void finish(ByteBuffer b, int q) throws Throwable {
        int stride = 56, o = q * stride;
        setup.invokeExact(b, o + 4 * stride, stride, 4);
        normal.invokeExact(n, view);
        int normalBits = (int) pack.invokeExact(n.x, n.y, n.z, 0f);
        int tangentBits = (int) tangent.invokeExact(n.x, n.y, n.z, view);
        float u = 0, v = 0;
        for (int c = 0; c < 4; c++) { u += b.getFloat(o + c * stride + 16); v += b.getFloat(o + c * stride + 20); }
        for (int c = 0; c < 4; c++) b.putInt(o + c * stride + 32, normalBits)
                .putFloat(o + c * stride + 42, u / 4).putFloat(o + c * stride + 46, v / 4).putInt(o + c * stride + 50, tangentBits);
    }
    @Override public void close() throws Exception { loader.close(); }
}
