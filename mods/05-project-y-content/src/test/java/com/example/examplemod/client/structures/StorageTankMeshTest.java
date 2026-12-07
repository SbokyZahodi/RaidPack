package com.example.examplemod.client.structures;

import com.example.examplemod.compat.render.EntityQuadPacketReference;
import com.example.examplemod.content.structures.StorageTankBlockEntity;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

/** Runs the full authored tank through its old chained consumer and the packet
 * writer, and checks actual render bounds with the Minecraft CPU frustum. */
public final class StorageTankMeshTest {
    private static volatile long blackhole;
    public static void main(String[] args) throws Throwable {
        JsonArray faces = JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject().getAsJsonArray("faces");
        float[][] raw = new float[faces.size() * 4][8];
        for (int f = 0; f < faces.size(); f++) for (int v = 0; v < 4; v++) for (int i = 0; i < 8; i++)
            raw[f * 4 + v][i] = faces.get(f).getAsJsonArray().get(v).getAsJsonArray().get(i).getAsFloat();
        StorageTankMesh mesh = new StorageTankMesh(faces);
        if (args.length > 2 && args[2].equals("--benchmark")) { benchmark(raw, mesh); return; }
        bounds(raw);
        BufferBuilder original = new BufferBuilder(1 << 20);
        ByteBuffer expected = ByteBuffer.allocate(raw.length * 56).order(ByteOrder.nativeOrder());
        try (EntityQuadPacketReference oracle = new EntityQuadPacketReference(Path.of(args[1]))) {
            for (int turn = 0; turn < 4; turn++) for (int camera = 0; camera < 12; camera++) {
                Matrix4f matrix = new Matrix4f().translate(camera * 1.125f - 80, -4, -42)
                        .rotateXYZ(camera * .09f, camera * .17f, .03f)
                        .rotate(Axis.YP.rotationDegrees(turn * 90));
                Matrix3f normal = matrix.normal(new Matrix3f());
                var rendered = scalar(original, raw, matrix, normal, 147 + camera);
                ByteBuffer plain = rendered.vertexBuffer();
                for (boolean extended : new boolean[] {false, true}) {
                    int stride = extended ? 56 : 36;
                    expected.clear().limit(raw.length * stride);
                    for (int v = 0; v < raw.length; v++) {
                        for (int b = 0; b < 36; b++) expected.put(v * stride + b, plain.get(v * 36 + b));
                        if (extended) {
                            expected.putShort(v * stride + 36, (short) 17).putShort(v * stride + 38, (short) 31).putShort(v * stride + 40, (short) 43);
                            if (v % 4 == 3) oracle.finish(expected, v - 3);
                        }
                    }
                    long ids = 17L | 31L << 16 | 43L << 32;
                    ByteBuffer actual = mesh.packet().pack(matrix, normal, 147 + camera, OverlayTexture.NO_OVERLAY, extended, ids);
                    require(actual.limit() == expected.limit(), "full authored vertex count");
                    for (int b = 0; b < actual.limit(); b++) if (!(extended ? b % stride >= 54 : b % stride == 35))
                        require(expected.get(b) == actual.get(b), "tank data differs turn=" + turn + " camera=" + camera + " extended=" + extended + " byte=" + b);
                }
                rendered.release();
            }
        }
        System.out.println("Storage tank: " + faces.size() + " authored quads, all 4 turns x 12 camera poses, real chained BufferBuilder, both layouts and installed Oculus math byte-equivalent; smooth normals and full bounds/frustum edges passed. No game/GL.");
    }

    private static BufferBuilder.RenderedBuffer scalar(BufferBuilder buffer, float[][] raw, Matrix4f pose, Matrix3f normal, int light) {
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        for (float[] v : raw) buffer.vertex(pose, v[0], v[1], v[2]).color(255, 255, 255, 255).uv(v[3], v[4])
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(normal, v[5], v[6], v[7]).endVertex();
        return buffer.end();
    }

    private static void bounds(float[][] vertices) throws Exception {
        // Execute the compiled production bounding-box method with only its
        // position getter stubbed, avoiding a world or block registration.
        String owner = Type.getInternalName(StorageTankBlockEntity.class), name = Type.getInternalName(StorageTankMeshTest.class) + "$BoundsFixture";
        ClassNode source = new ClassNode();
        try (var stream = StorageTankBlockEntity.class.getClassLoader().getResourceAsStream(owner + ".class")) { new ClassReader(stream).accept(source, 0); }
        MethodNode method = source.methods.stream().filter(m -> m.name.equals("getRenderBoundingBox")).findFirst().orElseThrow();
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof MethodInsnNode call && call.name.equals("getBlockPos")) call.owner = owner;
        ClassNode fixture = new ClassNode(); fixture.version = Opcodes.V17; fixture.access = Opcodes.ACC_PUBLIC;
        fixture.name = owner; fixture.superName = "java/lang/Object";
        fixture.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "position", "Lnet/minecraft/core/BlockPos;", null, null));
        fixture.methods.add(method);
        MethodNode get = new MethodNode(Opcodes.ACC_PUBLIC, "getBlockPos", "()Lnet/minecraft/core/BlockPos;", null, null);
        get.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        get.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, owner, "position", "Lnet/minecraft/core/BlockPos;"));
        get.instructions.add(new InsnNode(Opcodes.ARETURN)); fixture.methods.add(get);
        MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(Opcodes.RETURN)); fixture.methods.add(ctor);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        fixture.accept(new ClassRemapper(writer, new SimpleRemapper(Map.of(owner, name))));
        class Loader extends ClassLoader { Class<?> define(byte[] b) { return defineClass(null, b, 0, b.length); } }
        Class<?> type = new Loader().define(writer.toByteArray()); Object obj = type.getConstructor().newInstance();
        BlockPos anchor = new BlockPos(-5501, 78, 2817);
        type.getField("position").set(obj, anchor);
        AABB box = (AABB) type.getMethod("getRenderBoundingBox").invoke(obj);
        for (int turn = 0; turn < 4; turn++) {
            Matrix4f rotation = new Matrix4f().rotate(Axis.YP.rotationDegrees(turn * 90));
            Vector4f point = new Vector4f();
            for (float[] v : vertices) {
                point.set(v[0], v[1], v[2], 1).mul(rotation);
                double x = anchor.getX() + point.x, y = anchor.getY() + point.y, z = anchor.getZ() + point.z;
                require(x >= box.minX && x <= box.maxX && y >= box.minY && y <= box.maxY && z >= box.minZ && z <= box.maxZ, "authored mesh outside actual render bounds");
            }
        }
        Frustum visible = new Frustum(new Matrix4f(), new Matrix4f().ortho(-2, 2, -2, 2, 1, 80));
        visible.prepare(anchor.getX() + 6.5, anchor.getY() + 3, anchor.getZ() + 18);
        require(visible.isVisible(box) && !visible.isVisible(new AABB(anchor)), "visible tank edge survives when anchor is off-screen");
        Frustum behind = new Frustum(new Matrix4f(), new Matrix4f().ortho(-2, 2, -2, 2, 1, 80));
        behind.prepare(anchor.getX(), anchor.getY() + 3, anchor.getZ() - 18);
        require(!behind.isVisible(box), "fully behind-camera bounds are culled");
        Frustum cap = new Frustum(new Matrix4f(), new Matrix4f().ortho(-2, 2, -2, 2, 1, 80));
        cap.prepare(anchor.getX() - 6.5, anchor.getY() + 3, anchor.getZ() + 18);
        int sectionX = (anchor.getX() >> 4) << 4, sectionY = (anchor.getY() >> 4) << 4, sectionZ = (anchor.getZ() >> 4) << 4;
        AABB section = new AABB(sectionX, sectionY, sectionZ, sectionX + 16, sectionY + 16, sectionZ + 16);
        require(cap.isVisible(box) && !cap.isVisible(section), "tank cap can be visible while its entire anchor section is culled");
        require(new StorageTankRenderer(null).shouldRenderOffScreen(null), "large mesh must remain in the global entity list");
    }

    private static void benchmark(float[][] raw, StorageTankMesh mesh) {
        BufferBuilder scalar = new BufferBuilder(1 << 20), bulk = new BufferBuilder(1 << 20);
        Matrix4f[] matrices = new Matrix4f[32]; Matrix3f[] normals = new Matrix3f[32];
        for (int i = 0; i < matrices.length; i++) {
            matrices[i] = new Matrix4f().translate(i * 3, -4, -42).rotateXYZ(.1f, i * .03f, 0);
            normals[i] = matrices[i].normal(new Matrix3f());
        }
        double[][] timings = new double[2][9];
        for (int sample = -4; sample < 9; sample++) for (int order = 0; order < 2; order++) {
            boolean optimized = ((sample + order) & 1) == 0;
            long start = System.nanoTime();
            for (int i = 0; i < 32; i++) {
                BufferBuilder.RenderedBuffer done;
                if (optimized) {
                    bulk.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                    ByteBuffer packet = mesh.packet().pack(matrices[i], normals[i], 147, OverlayTexture.NO_OVERLAY, false, 0);
                    bulk.putBulkData(packet); packet.rewind(); done = bulk.end();
                } else done = scalar(scalar, raw, matrices[i], normals[i], 147);
                blackhole += done.vertexBuffer().getInt(0); done.release();
            }
            if (sample >= 0) timings[optimized ? 1 : 0][sample] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(timings[0]); Arrays.sort(timings[1]);
        System.out.printf(java.util.Locale.ROOT, "STORAGE_TANK_BENCHMARK chained_ms=%.3f packets_ms=%.3f ratio=%.3f tank_draws=32 vertices_per_tank=%d samples=9%n",
                timings[0][4], timings[1][4], timings[0][4] / timings[1][4], raw.length);
        System.out.println("Actual authored mesh and BufferBuilder, CPU only, no Oculus mixins/GL/FPS; changing matrices, no repeated-pose cache hits.");
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
