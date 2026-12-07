package com.example.examplemod.ai.client;

import com.example.examplemod.compat.render.EntityQuadPacket;
import com.example.examplemod.compat.render.EntityQuadPacketReference;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** Real authored event meshes against their previous chained BufferBuilder. */
public final class EventEquipmentModelTest {
    private static volatile long blackhole;

    public static void main(String[] args) throws Throwable {
        List<Path> files;
        try (var paths = Files.list(Path.of(args[0]))) { files = paths.filter(p -> p.getFileName().toString().endsWith(".mesh.json")).sorted().toList(); }
        require(!files.isEmpty(), "No authored models tested");
        try (var oracle = new EntityQuadPacketReference(Path.of(args[1]))) {
            for (Path file : files) {
                JsonArray faces = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("faces");
                EventEquipmentModel model = new EventEquipmentModel(faces);
                require(model.packet() != null, "Authored complete quads not packetized");
                compare(faces, model, oracle);
                if (args.length > 2 && args[2].equals("--benchmark") && file.getFileName().toString().equals("rift_stabilizer.mesh.json")) benchmark(faces, model);
            }
        }
        ownership();
        System.out.println("Event equipment packets: " + files.size() + " actual authored meshes, per-face colours, changing matrices/light/IDs, both layouts and installed Oculus attributes byte-equivalent; no game/GL.");
    }

    private static void compare(JsonArray faces, EventEquipmentModel model, EntityQuadPacketReference oracle) throws Throwable {
        int vertices = model.packet().vertices();
        BufferBuilder buffer = new BufferBuilder(Math.max(4096, vertices * 56));
        ByteBuffer expected = ByteBuffer.allocate(vertices * 56).order(ByteOrder.nativeOrder());
        for (int sample = 0; sample < 16; sample++) {
            Matrix4f matrix = new Matrix4f().translate(sample * 3.125f, -3, -47).rotateXYZ(.07f * sample, .19f * sample, .02f)
                    .scale(sample % 2 == 0 ? -1.3f : .7f, 1.2f, .9f);
            Matrix3f normal = matrix.normal(new Matrix3f());
            int light = sample * 2719;
            var rendered = scalar(buffer, faces, matrix, normal, light);
            ByteBuffer plain = rendered.vertexBuffer();
            require(plain.remaining() == vertices * 36, "Original authored vertex count");
            for (boolean extended : new boolean[] {false, true}) {
                int stride = extended ? 56 : 36;
                expected.clear().limit(vertices * stride);
                for (int v = 0; v < vertices; v++) {
                    for (int b = 0; b < 36; b++) expected.put(v * stride + b, plain.get(v * 36 + b));
                    if (extended) {
                        expected.putShort(v * stride + 36, (short) sample).putShort(v * stride + 38, (short) (sample + 13)).putShort(v * stride + 40, (short) (sample + 27));
                        if (v % 4 == 3) oracle.finish(expected, v - 3);
                    }
                }
                long ids = sample | (long) (sample + 13) << 16 | (long) (sample + 27) << 32;
                ByteBuffer actual = model.packet().pack(matrix, normal, light, OverlayTexture.NO_OVERLAY, extended, ids);
                require(actual.remaining() == expected.remaining(), "Packet size");
                for (int b = 0; b < actual.remaining(); b++) if (!(extended ? b % stride >= 54 : b % stride == 35))
                    require(actual.get(b) == expected.get(b), "Authored vertex differs at byte " + b + " sample=" + sample + " extended=" + extended);
            }
            rendered.release();
        }
    }

    private static BufferBuilder.RenderedBuffer scalar(BufferBuilder out, JsonArray faces, Matrix4f matrix, Matrix3f normal, int light) {
        out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        for (var entry : faces) {
            var face = entry.getAsJsonObject(); var color = face.getAsJsonArray("color");
            for (var vertex : face.getAsJsonArray("v")) {
                var v = vertex.getAsJsonArray();
                out.vertex(matrix, v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat())
                        .color(color.get(0).getAsInt(), color.get(1).getAsInt(), color.get(2).getAsInt(), 255)
                        .uv(v.get(3).getAsFloat(), v.get(4).getAsFloat()).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                        .normal(normal, v.get(5).getAsFloat(), v.get(6).getAsFloat(), v.get(7).getAsFloat()).endVertex();
            }
        }
        return out.end();
    }

    private static void ownership() {
        int[] colors = {0x11223344, 0x55667788, 0x99AABBCC, 0xDDEEFF00};
        EntityQuadPacket p = new EntityQuadPacket(new float[32], colors);
        colors[0] = -1;
        require(p.pack(new Matrix4f(), new Matrix3f(), 0, 0, false, 0).getInt(12) == 0x11223344, "Owned colours were mutated");
        require(p.retainedBytes() >= EntityQuadPacket.retainedBytes(4) + 16, "Colour memory excluded");
    }

    private static void benchmark(JsonArray faces, EventEquipmentModel model) {
        // Predecode exactly like the original cached MESHES path, outside the timer.
        List<float[]> values = new ArrayList<>();
        for (var entry : faces) {
            var f = entry.getAsJsonObject(); var color = f.getAsJsonArray("color");
            for (var vertex : f.getAsJsonArray("v")) {
                var v = vertex.getAsJsonArray(); float[] raw = new float[11];
                for (int i = 0; i < 8; i++) raw[i] = v.get(i).getAsFloat();
                for (int i = 0; i < 3; i++) raw[8+i] = color.get(i).getAsInt();
                values.add(raw);
            }
        }
        float[][] raw = values.toArray(float[][]::new);
        BufferBuilder out = new BufferBuilder(Math.max(4096, raw.length * 56));
        Matrix4f[] matrices = new Matrix4f[32]; Matrix3f[] normals = new Matrix3f[32];
        for (int i = 0; i < 32; i++) { matrices[i] = new Matrix4f().translate(i * 3, -3, -42).rotateXYZ(.1f, i * .09f, 0); normals[i] = matrices[i].normal(new Matrix3f()); }
        double[][] times = new double[2][9];
        for (int round = -5; round < 9; round++) for (int order = 0; order < 2; order++) {
            int mode = (round + order) & 1;
            long start = System.nanoTime();
            for (int i = 0; i < 32; i++) {
                out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                if (mode == 0) {
                    for (float[] v : raw) out.vertex(matrices[i], v[0], v[1], v[2]).color((int) v[8], (int) v[9], (int) v[10], 255)
                            .uv(v[3], v[4]).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(147).normal(normals[i], v[5], v[6], v[7]).endVertex();
                } else { var p = model.packet().pack(matrices[i], normals[i], 147, OverlayTexture.NO_OVERLAY, false, 0); out.putBulkData(p); p.rewind(); }
                var done = out.end(); blackhole += done.vertexBuffer().getInt(0); done.release();
            }
            if (round >= 0) times[mode][round] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(times[0]); Arrays.sort(times[1]);
        System.out.printf(Locale.ROOT, "EVENT_MESH_BENCHMARK original_ms=%.3f packets_ms=%.3f vertices=%d draws=32 samples=9%n", times[0][4], times[1][4], raw.length);
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
