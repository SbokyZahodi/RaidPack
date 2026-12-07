package com.example.examplemod.compat.tacz;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/** Bone-local immutable geometry; the live PoseStack still owns every animation,
 * first/third-person transform and stencil pass. Only complete known quads use packets. */
public final class TaczPartMesh {
    private static final long MAX_PART_BYTES = 4L << 20;
    private static final VarHandle PART_MESH = partMeshField();
    private static volatile int cacheGeneration = 1;
    private static final TaczMeshCache<BedrockPart, Mesh> CACHE = new TaczMeshCache<>(48L << 20, 4096, mesh -> mesh.evicted = true);
    private static final Field BOX = polygons(BedrockCubeBox.class), FACE = polygons(BedrockCubePerFace.class);
    private static boolean failed, lifecycleRegistered;
    private static final class Mesh {
        final Object[] cubes;
        final TaczVertexPacket packet;
        final int generation;
        volatile boolean evicted;
        Mesh(Object[] cubes, TaczVertexPacket packet, int generation) {
            this.cubes = cubes; this.packet = packet; this.generation = generation;
        }
        boolean matches(BedrockPart part) {
            if (part.cubes.size() != cubes.length) return false;
            for (int i = 0; i < cubes.length; i++) if (part.cubes.get(i) != cubes[i]) return false;
            return true;
        }
    }
    private TaczPartMesh() {}

    /** False means no bytes have been submitted and the original compiler must run. */
    public static boolean render(BedrockPart part, PoseStack.Pose pose, VertexConsumer consumer,
                                 int light, int overlay, float r, float g, float b, float a) {
        if (part.cubes.isEmpty()) return true;
        if (failed || r != 1 || g != 1 || b != 1 || a != 1) return false;
        BufferBuilder builder = TaczBufferCompat.builder(consumer);
        int stride = TaczBufferCompat.stride(builder);
        if (stride == 0) return false;
        ByteBuffer packet;
        try {
            lifecycle();
            int gen = cacheGeneration;
            Mesh mesh = PART_MESH != null ? (Mesh) PART_MESH.get(part) : null;
            if (mesh != null) {
                if (mesh.evicted || mesh.generation != gen || !mesh.matches(part)) {
                    mesh = null;
                    PART_MESH.set(part, (Object) null);
                } else if (CACHE.needsTouch()) {
                    CACHE.get(part, System.nanoTime());
                }
            }
            if (mesh == null) {
                long now = System.nanoTime();
                mesh = CACHE.get(part, now);
                if (mesh != null && !mesh.matches(part)) { CACHE.remove(part); mesh = null; }
                if (mesh == null) {
                    if (!CACHE.canAdmit(now)) return false;
                    int vertices = count(part);
                    long bytes = vertices < 0 ? 0L : TaczVertexPacket.retainedBytes(vertices) + part.cubes.size() * 8L;
                    if (vertices < 0 || bytes > MAX_PART_BYTES) {
                        long markerBytes = Math.max(64L, part.cubes.size() * 8L + 32L);
                        mesh = CACHE.admit(part, markerBytes, now, () -> new Mesh(part.cubes.toArray(), null, gen));
                    } else {
                        mesh = CACHE.admit(part, bytes, now, () -> build(part, vertices, gen));
                    }
                    if (mesh == null) return false;
                }
                if (PART_MESH != null) PART_MESH.set(part, (Object) mesh);
            }
            if (mesh.packet == null) return false;
            long ids = stride == TaczVertexPacket.IRIS_STRIDE ? TaczBufferCompat.ids() : 0;
            packet = mesh.packet.pack(pose.pose(), pose.normal(), light, overlay, stride == TaczVertexPacket.IRIS_STRIDE, ids);
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (!failed) com.mojang.logging.LogUtils.getLogger().warn("TaCZ mesh preparation unavailable; keeping vertex consumers", error);
            failed = true; clearCache(); return false;
        }
        // Submission is deliberately outside the fallback catch: never replay
        // the original vertices after a partially failed append.
        builder.putBulkData(packet);
        packet.rewind();
        return true;
    }

    private static void clearCache() {
        cacheGeneration++;
        CACHE.clear();
    }

    private static void lifecycle() {
        if (lifecycleRegistered) return;
        // Old part keys also link to parent/child bones. Release those graphs
        // at resource reload/logout, not just their accounted packet storage.
        var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
        if (manager instanceof net.minecraft.server.packs.resources.ReloadableResourceManager reloadable) {
            reloadable.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) resources -> clearCache());
        }
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) -> clearCache());
        lifecycleRegistered = true;
    }

    private static int count(BedrockPart part) throws IllegalAccessException {
        int vertices = 0;
        for (BedrockCube cube : part.cubes) {
            Field field = cube.getClass() == BedrockCubeBox.class ? BOX : cube.getClass() == BedrockCubePerFace.class ? FACE : null;
            if (field == null) return -1;
            BedrockPolygon[] faces = (BedrockPolygon[]) field.get(cube);
            for (BedrockPolygon face : faces) {
                if (face == null || face.vertices.length != 4) return -1;
                vertices += 4;
                if (TaczVertexPacket.retainedBytes(vertices) > MAX_PART_BYTES) return -1;
            }
        }
        return vertices;
    }
    private static Mesh build(BedrockPart part, int vertices, int generation) {
        float[] data = new float[vertices * 8];
        int o = 0;
        try {
            for (BedrockCube cube : part.cubes) {
                BedrockPolygon[] faces = (BedrockPolygon[]) (cube.getClass() == BedrockCubeBox.class ? BOX : FACE).get(cube);
                for (BedrockPolygon face : faces) for (var v : face.vertices) {
                    data[o++] = v.pos.x / 16; data[o++] = v.pos.y / 16; data[o++] = v.pos.z / 16;
                    data[o++] = face.normal.x; data[o++] = face.normal.y; data[o++] = face.normal.z;
                    data[o++] = v.u; data[o++] = v.v;
                }
            }
        } catch (IllegalAccessException error) { throw new IllegalStateException(error); }
        return new Mesh(part.cubes.toArray(), new TaczVertexPacket(data), generation);
    }
    private static VarHandle partMeshField() {
        try { return MethodHandles.publicLookup().findVarHandle(BedrockPart.class, "projecty$mesh", Object.class); }
        catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }
    private static Field polygons(Class<?> type) {
        try { Field f = type.getDeclaredField("polygons"); f.setAccessible(true); return f; }
        catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }
}
