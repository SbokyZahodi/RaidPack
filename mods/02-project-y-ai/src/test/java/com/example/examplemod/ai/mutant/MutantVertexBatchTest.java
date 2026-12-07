package com.example.examplemod.ai.mutant;

import java.lang.reflect.Proxy;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Random;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Offline packet checks; the optional jar argument compares against the installed Oculus binary. */
public final class MutantVertexBatchTest {
    public static void main(String[] args) throws Exception {
        check();
        if (args.length == 1) compareOculus(Path.of(args[0]));
        System.out.println("Mutant bulk vertex checks passed.");
    }

    static void check() {
        zeroNormalTriangles();
        packetTemplateRegression();
        nativePacketRegression();
        componentEquivalence();
        float[] bind = {0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 1, 1, 0, 0, 1, 0, 0, 0, 1, 0, 1};
        int[] indices = {2, 0, 1, 0, 1, 2};
        float[] pose = {4, 5, 6, 0, 0, 1, 5, 5, 6, 0, 0, 1, 4, 6, 6, 0, 0, 1};
        var batch = new MutantVertexBatch(bind, indices);
        var bytes = ByteBuffer.allocateDirect(batch.byteSize(true)).order(ByteOrder.nativeOrder());
        int overlay = 0x000A0005, light = 0x00D00070;
        long ids = 0xFEDC98765432L;
        batch.write(bytes, pose, overlay, light, true, ids);
        require(bytes.position() == 0 && bytes.remaining() == 6 * 56, "complete shader packet");
        byte[] extended = new byte[bytes.remaining()];
        bytes.get(extended);
        bytes.rewind();
        for (int i = 0; i < indices.length; i++) {
            int o = i * 56, index = indices[i];
            require(bytes.getFloat(o) == pose[index * 6] && bytes.getFloat(o + 4) == pose[index * 6 + 1]
                    && bytes.getFloat(o + 8) == pose[index * 6 + 2], "triangle corner positions");
            require(bytes.getInt(o + 12) == -1, "white colour including alpha");
            require(bytes.getFloat(o + 16) == bind[index * 8 + 6] && bytes.getFloat(o + 20) == bind[index * 8 + 7], "UVs");
            require(bytes.getInt(o + 24) == overlay && bytes.getInt(o + 28) == light, "exact overlay and light");
            require(bytes.getInt(o + 32) == 0x007F0000, "normal and padding");
            require((bytes.getShort(o + 36) & 65535) == 0x5432 && (bytes.getShort(o + 38) & 65535) == 0x9876
                    && (bytes.getShort(o + 40) & 65535) == 0xFEDC, "all three material IDs");
            require(Math.abs(bytes.getFloat(o + 42) - 1 / 3F) < .00001F
                    && Math.abs(bytes.getFloat(o + 46) - 1 / 3F) < .00001F, "UV centre");
            require(bytes.getInt(o + 50) == 0x8100007F && bytes.getShort(o + 54) == 0, "smooth tangent and handedness");
        }
        // Reusing a large shader staging buffer must not copy its stale shader tail into vanilla vertices.
        batch.write(bytes, pose, overlay, light, false, 0);
        require(bytes.remaining() == 6 * 36, "vanilla packet length after shader switch");
        for (int i = 0; i < indices.length; i++)
            for (int j = 0; j < 36; j++) require(bytes.get(i * 36 + j) == extended[i * 56 + j], "vanilla attributes match shader prefix");
        batch.write(bytes, pose, 0, 0, true, 0x000300020001L);
        require(bytes.getInt(24) == 0 && bytes.getInt(28) == 0 && bytes.getShort(36) == 1
                && bytes.getShort(38) == 2 && bytes.getShort(40) == 3, "new draw never inherits another entity's attributes");
        float[] collapsed = new float[pose.length];
        batch.write(bytes, collapsed, 0, 0, true, 0);
        require(bytes.getInt(50) == 0x7F000000, "degenerate triangle has a finite tangent");
        try {
            batch.write(ByteBuffer.allocate(10), pose, overlay, light, true, ids);
            throw new AssertionError("short buffer accepted");
        } catch (IllegalArgumentException expected) { }
        cachedTangents(bind, pose, overlay, light, ids);
        MutantStaticMeshTest.check();
        System.out.println("Bulk packets: vertex order, both layouts, light/overlay, material IDs, tangents and shader switching passed.");
    }

    private static void zeroNormalTriangles() {
        Random random = new Random(3407);
        float[] bind = new float[7 * 8], pose = new float[7 * 6], view = new float[pose.length];
        int[] indices = {0, 1, 2, 3, 2, 1, 4, 5, 4};
        for (int i = 0; i < bind.length; i++) bind[i] = random.nextFloat();
        var actual = ByteBuffer.allocate(indices.length * 56).order(ByteOrder.nativeOrder());
        var expected = ByteBuffer.allocateDirect(actual.capacity()).order(ByteOrder.nativeOrder());
        for (int budget : new int[] {0, 2_000_000}) {
            var batch = new MutantVertexBatch(bind, indices, budget);
            var reference = new MutantVertexBatch(bind, indices, budget);
            for (int draw = 0; draw < 50; draw++) {
                var rotation = new Matrix3f().rotateXYZ(draw * .21F, draw * .03F, .4F);
                if (draw % 3 == 0) rotation.scale(2, 1, -1);
                for (int v = 0; v < pose.length; v += 6) {
                    var position = new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat());
                    vector(pose, v, position);
                    vector(view, v, rotation.transform(position).add(4, -3, 12));
                }
                boolean extended = draw % 4 != 0;
                // A normal on an unreferenced vertex forces independent corner projections.
                pose[39] = view[39] = 1;
                reference.write(expected, view, draw, draw << 8, extended, draw, pose, rotation);
                pose[39] = view[39] = 0;
                batch.write(actual, view, draw, draw << 8, extended, draw, pose, rotation);
                require(expected.equals(actual), "Zero-normal triangle changed the draw packet");
                if (draw % 3 != 0) {
                    try (var compact = batch.staticMesh(pose)) {
                        pose[39] = 1;
                        try (var smooth = reference.staticMesh(pose)) {
                            var matrix = new org.joml.Matrix4f().translate(4, -3, 12).rotateY(draw * .1F);
                            var a = compact.pack(matrix, rotation, draw, draw << 8, extended, draw);
                            var b = smooth.pack(matrix, rotation, draw, draw << 8, extended, draw);
                            require(a.equals(b), "Zero-normal corpse packet differs");
                        }
                        pose[39] = 0;
                    }
                }
            }
        }
    }

    private static void componentEquivalence() {
        Random random = new Random(14112026);
        float[] boundaries = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                Float.MAX_VALUE, -Float.MAX_VALUE, Float.MIN_VALUE, -Float.MIN_VALUE,
                0f, -0f, 1f, -1f, Math.nextUp(1f), Math.nextDown(1f), Math.nextUp(-1f), Math.nextDown(-1f)};
        for (float value : boundaries) checkComponent(value);
        for (int i = 0; i < 1_000_000; i++) checkComponent(Float.intBitsToFloat(random.nextInt()));
        System.out.println("Packed normal components: 1,000,000 raw float patterns plus NaN/infinities/subnormal/signed-zero/clamp boundaries exactly match float clamping.");
    }

    private static void checkComponent(float value) {
        int old = (int) (Math.max(-1, Math.min(1, value)) * 127) & 255;
        int expected = old | old << 8 | old << 16 | old << 24;
        require(MutantVertexBatch.pack(value, value, value, value) == expected, "Normal clamp differs for float bits " + Float.floatToRawIntBits(value));
    }

    private static void nativePacketRegression() {
        Random random = new Random(17043);
        int count = 60, corners = 360;
        float[] bind = new float[count * 8], pose = new float[count * 6];
        int[] indices = new int[corners];
        for (int i = 0; i < bind.length; i++) bind[i] = random.nextFloat();
        for (int i = 0; i < corners; i++) indices[i] = random.nextInt(count);
        for (int budget : new int[] {0, 2_000_000}) {
            var directBatch = new MutantVertexBatch(bind, indices, budget);
            var checkedBatch = new MutantVertexBatch(bind, indices, budget);
            int size = corners * 56;
            ByteBuffer owner = ByteBuffer.allocateDirect(size + 34);
            for (int i = 0; i < owner.capacity(); i++) owner.put(i, (byte) 0x5A);
            owner.position(17).limit(17 + size);
            ByteBuffer direct = owner.slice(); // deliberately unaligned, with protected canary bytes
            ByteBuffer checked = ByteBuffer.allocate(size);
            for (int draw = 0; draw < 1000; draw++) {
                for (int i = 0; i < pose.length; i++) pose[i] = random.nextFloat() * 20 - 10;
                boolean extended = draw % 7 != 0;
                ByteOrder order = draw % 13 == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.nativeOrder();
                direct.order(order); checked.order(order);
                int light = random.nextInt(), overlay = random.nextInt();
                long ids = random.nextLong();
                directBatch.write(direct, pose, overlay, light, extended, ids);
                checkedBatch.write(checked, pose, overlay, light, extended, ids);
                require(direct.remaining() == checked.remaining(), "Native packet length changed");
                for (int i = 0; i < checked.remaining(); i++) require(direct.get(i) == checked.get(i), "Native/checked byte mismatch " + i);
            }
            owner.clear();
            for (int i = 0; i < 17; i++) require(owner.get(i) == 0x5A && owner.get(17 + size + i) == 0x5A, "Native store exceeded owned slice");
            byte[] before = new byte[size]; direct.clear(); direct.get(before);
            try {
                directBatch.write(direct.asReadOnlyBuffer(), pose, 0, 0, true, 0);
                throw new AssertionError("Read-only direct storage was modified");
            } catch (java.nio.ReadOnlyBufferException expected) { }
            direct.clear();
            for (int i = 0; i < size; i++) require(direct.get(i) == before[i], "Rejected read-only draw changed bytes");
        }
        System.out.println("Native mutant stream: direct/heap byte equivalence, templates on/off, both layouts/orders, unaligned slices, bounds canaries and read-only rejection passed.");
    }

    private static void packetTemplateRegression() {
        Random random = new Random(23010);
        float[] bind = new float[24], pose = new float[18];
        for (int i = 0; i < bind.length; i++) bind[i] = random.nextFloat();
        int[] indices = {0, 1, 2, 2, 1, 0};
        var optimized = new MutantVertexBatch(bind, indices);
        var reference = new MutantVertexBatch(bind, indices, 0);
        var actual = ByteBuffer.allocate(6 * 56);
        var expected = ByteBuffer.allocate(6 * 56);
        for (int draw = 0; draw < 1000; draw++) {
            for (int i = 0; i < pose.length; i++) pose[i] = random.nextFloat() * 20 - 10;
            // Reuse a template and then change every entity attribute/layout/order.
            boolean extended = draw % 7 != 0;
            var order = draw % 13 == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.nativeOrder();
            actual.order(order); expected.order(order);
            int light = draw / 3, overlay = draw / 5;
            long ids = draw / 4;
            optimized.write(actual, pose, overlay, light, extended, ids);
            reference.write(expected, pose, overlay, light, extended, ids);
            require(actual.remaining() == expected.remaining(), "Template changed the packet length");
            for (int i = 0; i < actual.remaining(); i++)
                require(actual.get(i) == expected.get(i), "Template changed vertex byte " + i + " on draw " + draw);
            // Another mesh can overwrite the caller's shared staging buffer.
            java.util.Arrays.fill(actual.array(), (byte) 0x5A);
        }
        System.out.println("Mutant packet template: 1000 byte-exact draws, poses, shared staging, attributes and layout/order changes passed.");
    }

    private static void cachedTangents(float[] bind, float[] pose, int overlay, int light, long ids) {
        var batch = new MutantVertexBatch(bind, new int[] {0, 1, 2});
        var cached = ByteBuffer.allocate(3 * 56).order(ByteOrder.nativeOrder());
        var reference = ByteBuffer.allocate(3 * 56).order(ByteOrder.nativeOrder());
        Random random = new Random(9301);
        for (int sample = 0; sample < 1000; sample++) {
            Matrix3f rotation = new Matrix3f().rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6);
            float[] view = pose.clone();
            for (int i = 0; i < 3; i++) {
                int o = i * 6;
                Vector3f p = rotation.transform(new Vector3f(pose[o], pose[o + 1], pose[o + 2]));
                Vector3f n = rotation.transform(new Vector3f(pose[o + 3], pose[o + 4], pose[o + 5]));
                view[o] = p.x + 20; view[o + 1] = p.y - 5; view[o + 2] = p.z + 9;
                view[o + 3] = n.x; view[o + 4] = n.y; view[o + 5] = n.z;
            }
            batch.write(cached, view, overlay, light, true, ids, pose, rotation);
            batch.write(reference, view, overlay, light, true, ids);
            for (int corner = 0; corner < 3; corner++) {
                for (int b = 0; b < 50; b++) require(cached.get(corner * 56 + b) == reference.get(corner * 56 + b),
                        "Caching changed position/UV/light/normal/material attributes");
                int t = cached.getInt(corner * 56 + 50);
                Vector3f expected = rotation.transform(new Vector3f(1, 0, 0));
                require(Math.abs((byte)t / 127F - expected.x) < .009F
                        && Math.abs((byte)(t >>> 8) / 127F - expected.y) < .009F
                        && Math.abs((byte)(t >>> 16) / 127F - expected.z) < .009F,
                        "Cached tangent must follow camera rotation");
                require((byte)(t >>> 24) == -127, "Cached handedness");
            }
        }
        require(batch.preparations() == 1, "Ordinary/shadow camera changes rebake the same pose");
        float[] changed = pose.clone(); changed[0] += .2F;
        batch.write(cached, changed, 0, 0, true, 0, changed, new Matrix3f());
        require(batch.preparations() == 2, "Changed pose reused stale tangents");
        batch.write(cached, pose, 0, 0, true, 0, pose, new Matrix3f());
        require(batch.preparations() == 2, "Alternating entities evicted a reusable pose");
        for (Matrix3f transform : new Matrix3f[] {new Matrix3f().scale(2, 1, 1), new Matrix3f().scale(-1, 1, 1)}) {
            batch.write(cached, pose, overlay, light, true, ids, pose, transform);
            batch.write(reference, pose, overlay, light, true, ids);
            require(java.util.Arrays.equals(cached.array(), reference.array()), "Unsupported transform must retain original tangent path");
        }
        float[] collapsed = new float[pose.length];
        batch.write(cached, collapsed, 0, 0, true, 0, collapsed, new Matrix3f());
        require(cached.getInt(50) == 0x7F000000, "Cached degenerate tangent");
        smoothCachedTangents();
        System.out.println("Pose tangent cache: 1000 camera/shadow rotations, pose mutation/reuse, exact fallback and degenerate geometry passed.");
    }

    private static void smoothCachedTangents() {
        Random random = new Random(7138);
        for (int sample = 0; sample < 500; sample++) {
            float[] bind = new float[24], pose = new float[18], view = new float[18];
            Matrix3f rotation = new Matrix3f().rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6);
            for (int i = 0; i < 3; i++) {
                Vector3f p = new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat());
                Vector3f n = new Vector3f(random.nextFloat() - .5F, random.nextFloat() - .5F, random.nextFloat() - .5F).normalize();
                vector(pose, i * 6, p); vector(pose, i * 6 + 3, n);
                vector(view, i * 6, rotation.transform(p)); vector(view, i * 6 + 3, rotation.transform(n));
            }
            bind[14] = sample % 2 == 0 ? 1 : -1; bind[23] = 1;
            var batch = new MutantVertexBatch(bind, new int[] {0, 1, 2});
            var bytes = ByteBuffer.allocate(3 * 56).order(ByteOrder.nativeOrder());
            batch.write(bytes, view, 0, 0, true, 0, pose, rotation);
            Vector3f edge = new Vector3f(pose[6] - pose[0], pose[7] - pose[1], pose[8] - pose[2]).mul(bind[14]);
            Vector3f bitangent = new Vector3f(pose[12] - pose[0], pose[13] - pose[1], pose[14] - pose[2]);
            for (int i = 0; i < 3; i++) {
                Vector3f normal = new Vector3f(pose[i * 6 + 3], pose[i * 6 + 4], pose[i * 6 + 5]);
                Vector3f tangent = new Vector3f(edge).sub(new Vector3f(normal).mul(edge.dot(normal) / normal.lengthSquared())).normalize();
                float handedness = bitangent.dot(new Vector3f(tangent).cross(normal));
                rotation.transform(tangent);
                int packed = bytes.getInt(i * 56 + 50);
                require(Math.abs((byte)packed / 127F - tangent.x) < .009F
                        && Math.abs((byte)(packed >>> 8) / 127F - tangent.y) < .009F
                        && Math.abs((byte)(packed >>> 16) / 127F - tangent.z) < .009F,
                        "Smooth tangent differs from independent pose projection");
                require((byte)(packed >>> 24) == (handedness < 0 ? -127 : 127), "Mirrored smooth tangent handedness");
            }
        }
    }

    private static void vector(float[] output, int offset, Vector3f value) {
        output[offset] = value.x; output[offset + 1] = value.y; output[offset + 2] = value.z;
    }

    private static void compareOculus(Path jar) throws Exception {
        try (var loader = new URLClassLoader(new java.net.URL[] {jar.toUri().toURL()}, MutantVertexBatchTest.class.getClassLoader())) {
            Class<?> view = loader.loadClass("net.irisshaders.iris.vertices.views.TriView");
            var tangent = loader.loadClass("net.irisshaders.iris.vertices.NormalHelper")
                    .getMethod("computeTangentSmooth", float.class, float.class, float.class, view);
            Random random = new Random(7331);
            int compared = 0;
            for (int sample = 0; sample < 2000; sample++) {
                float[] bind = new float[24], pose = new float[18];
                for (int i = 0; i < 3; i++) {
                    for (int j = 0; j < 3; j++) pose[i * 6 + j] = random.nextFloat() * 8 - 4;
                    float nx = random.nextFloat() * 2 - 1, ny = random.nextFloat() * 2 - 1, nz = random.nextFloat() * 2 - 1;
                    float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    pose[i * 6 + 3] = nx / length; pose[i * 6 + 4] = ny / length; pose[i * 6 + 5] = nz / length;
                    bind[i * 8 + 6] = sample % 20 == 0 ? 0 : random.nextFloat() * 4 - 2;
                    bind[i * 8 + 7] = sample % 20 == 0 ? 0 : random.nextFloat() * 4 - 2;
                }
                var batch = new MutantVertexBatch(bind, new int[] {0, 1, 2});
                var bytes = ByteBuffer.allocate(3 * 56).order(ByteOrder.nativeOrder());
                batch.write(bytes, pose, 0, 0, true, 0);
                Object polygon = Proxy.newProxyInstance(loader, new Class<?>[] {view}, (proxy, method, arguments) -> {
                    int index = (int) arguments[0];
                    return switch (method.getName()) {
                        case "x" -> pose[index * 6]; case "y" -> pose[index * 6 + 1]; case "z" -> pose[index * 6 + 2];
                        case "u" -> bind[index * 8 + 6]; case "v" -> bind[index * 8 + 7];
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
                for (int i = 0; i < 3; i++) {
                    int normal = bytes.getInt(i * 56 + 32), actual = bytes.getInt(i * 56 + 50);
                    float nx = (byte) normal * (1 / 127F), ny = (byte) (normal >>> 8) * (1 / 127F);
                    float nz = (byte) (normal >>> 16) * (1 / 127F);
                    int expected = (int) tangent.invoke(null, nx, ny, nz, polygon);
                    for (int component = 0; component < 3; component++) {
                        int shift = component * 8;
                        require(Math.abs((byte) (actual >>> shift) - (byte) (expected >>> shift)) <= 1,
                                "Oculus smooth tangent differs at triangle " + sample + " corner " + i);
                    }
                    require((byte) (actual >>> 24) == (byte) (expected >>> 24), "Oculus tangent handedness");
                    compared++;
                }
            }
            System.out.println("Installed Oculus: " + compared + " smooth tangent comparisons passed (one quantization unit tolerance).");
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
