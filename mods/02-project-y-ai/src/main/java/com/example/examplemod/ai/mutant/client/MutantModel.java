package com.example.examplemod.ai.mutant.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Compact imported skeleton and clips; skinned once per vertex per rendered frame. */
final class MutantModel {
    record Mesh(ResourceLocation texture, float[] vertices, int[] bones, float[] weights,
                int[] indices, float[] posed) {}
    record Clip(int frames, float rate, float[] transforms) {}
    final int[] parents;
    final Matrix4f[] inverse, world, skin;
    /** World-space rotation of each bone from the last {@link #skinWithLocals} call. */
    final Quaternionf[] worldRot;
    /** Bind-space centroid of each bone's skinned vertices, used as a physics contact point. */
    final Vector3f[] anchor;
    final Mesh[] meshes;
    final Map<String, Clip> clips = new HashMap<>();
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
    /** Posed feet and top from idle frame 0; grounding uses these, not the bind bounds above. */
    float groundMinY = 0, groundMaxY = 1;
    private final Vector3f p = new Vector3f(), n = new Vector3f(), v = new Vector3f();
    private final Quaternionf a = new Quaternionf(), b = new Quaternionf();
    private final Vector3f[] scratchPos;
    private final Quaternionf[] scratchRot;
    /** Looped states are skinned once and shared by every entity that shows the same state and phase. */
    private final Map<Long, float[][]> loopCache = new LinkedHashMap<Long, float[][]>(16, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, float[][]> eldest) { return size() > 8; }
    };

    private static final Map<String, MutantModel> CACHE = new HashMap<>();

    /** Loads (or reuses) the model of a mutant kind; throws when the asset is broken. */
    static MutantModel obtain(String id) {
        return CACHE.computeIfAbsent(id, key -> {
            try { return new MutantModel(key); }
            catch (IOException ex) { throw new IllegalStateException("Cannot load mutant " + key, ex); }
        });
    }

    /** Drops every cached model; called on resource reload. */
    static void invalidateAll() { CACHE.clear(); }

    MutantModel(String id) throws IOException {
        var location = new ResourceLocation("projecty_mutants", "models/" + id + ".pymt");
        try (var input = new DataInputStream(new GZIPInputStream(Minecraft.getInstance()
                .getResourceManager().open(location)))) {
            if (input.readInt() != 0x50594D54 || input.readInt() != 1) throw new IOException("Invalid PYMT");
            int count = count(input, 256);
            parents = new int[count]; inverse = new Matrix4f[count];
            world = new Matrix4f[count]; skin = new Matrix4f[count];
            worldRot = new Quaternionf[count]; anchor = new Vector3f[count];
            double[] anchorX = new double[count], anchorY = new double[count], anchorZ = new double[count];
            double[] anchorW = new double[count];
            for (int i = 0; i < count; i++) {
                parents[i] = input.readInt();
                if (parents[i] < -1 || parents[i] >= i) throw new IOException("Invalid bone parent");
                inverse[i] = new Matrix4f().set(floats(input, 16));
                world[i] = new Matrix4f(); skin[i] = new Matrix4f();
                worldRot[i] = new Quaternionf(); anchor[i] = new Vector3f();
            }
            meshes = new Mesh[count(input, 64)];
            for (int m = 0; m < meshes.length; m++) {
                var texture = new ResourceLocation(input.readUTF());
                int vertices = count(input, 200_000);
                float[] data = new float[vertices * 8], weights = new float[vertices * 4];
                int[] bones = new int[vertices * 4];
                for (int i = 0; i < vertices; i++) {
                    for (int j = 0; j < 8; j++) data[i * 8 + j] = input.readFloat();
                    minY = Math.min(minY, data[i * 8 + 1]); maxY = Math.max(maxY, data[i * 8 + 1]);
                    for (int j = 0; j < 4; j++) {
                        int index = i * 4 + j;
                        bones[index] = input.readInt(); weights[index] = input.readFloat();
                        if (bones[index] < 0 || bones[index] >= count) throw new IOException("Invalid bone");
                    }
                }
                int[] indices = new int[count(input, 1_000_000)];
                if (indices.length % 3 != 0) throw new IOException("Invalid triangle count");
                for (int i = 0; i < indices.length; i++) {
                    indices[i] = input.readInt();
                    if (indices[i] < 0 || indices[i] >= vertices) throw new IOException("Invalid vertex");
                }
                meshes[m] = new Mesh(texture, data, bones, weights, indices, new float[vertices * 6]);
                // Weighted bind-space centroid per bone doubles as the physics contact point.
                for (int i = 0; i < vertices; i++) {
                    for (int j = 0; j < 4; j++) {
                        int index = i * 4 + j;
                        float weight = weights[index];
                        if (weight == 0) continue;
                        int bone = bones[index];
                        anchorX[bone] += weight * data[i * 8];
                        anchorY[bone] += weight * data[i * 8 + 1];
                        anchorZ[bone] += weight * data[i * 8 + 2];
                        anchorW[bone] += weight;
                    }
                }
            }
            for (int i = 0; i < count; i++) {
                anchor[i].set(anchorW[i] > 0 ? (float) (anchorX[i] / anchorW[i]) : 0,
                        anchorW[i] > 0 ? (float) (anchorY[i] / anchorW[i]) : (minY + maxY) * .5F,
                        anchorW[i] > 0 ? (float) (anchorZ[i] / anchorW[i]) : 0);
            }
            int clipCount = count(input, 32);
            for (int i = 0; i < clipCount; i++) {
                String name = input.readUTF(); int frames = count(input, 2000); float rate = input.readFloat();
                if (!(rate > 0) || !Float.isFinite(rate)) throw new IOException("Invalid frame rate");
                clips.put(name, new Clip(frames, rate, floats(input, frames * count * 7)));
            }
            if (!clips.containsKey("idle") || maxY <= minY || input.read() != -1)
                throw new IOException("Incomplete model");
        }
        int boneCount = parents.length;
        scratchPos = new Vector3f[boneCount];
        scratchRot = new Quaternionf[boneCount];
        for (int i = 0; i < boneCount; i++) {
            scratchPos[i] = new Vector3f();
            scratchRot[i] = new Quaternionf();
        }
        // Bind vertices can float far above the origin (snork bind feet are
        // +0.74 while the idle pose crouches to -0.10). Grounding by bind
        // bounds buries the living mesh ~1.1 blocks under the terrain.
        // Skin idle frame 0 once and ground by the posed feet instead.
        skin("idle", 0, false);
        float posedMin = Float.POSITIVE_INFINITY, posedMax = Float.NEGATIVE_INFINITY;
        for (Mesh mesh : meshes) {
            for (int i = 0; i < mesh.vertices.length / 8; i++) {
                float y = mesh.posed[i * 6 + 1];
                if (y < posedMin) posedMin = y;
                if (y > posedMax) posedMax = y;
            }
        }
        if (Float.isFinite(posedMin) && Float.isFinite(posedMax) && posedMax > posedMin) {
            groundMinY = posedMin;
            groundMaxY = posedMax;
        } else {
            groundMinY = minY;
            groundMaxY = maxY;
        }
    }
    private static int count(DataInputStream input, int max) throws IOException {
        int value = input.readInt();
        if (value <= 0 || value > max) throw new IOException("Invalid model count: " + value);
        return value;
    }
    private static float[] floats(DataInputStream input, int count) throws IOException {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            values[i] = input.readFloat();
            if (!Float.isFinite(values[i])) throw new IOException("Nonfinite model value");
        }
        return values;
    }
    int bones() { return parents.length; }
    int parent(int bone) { return parents[bone]; }
    boolean hasClip(String name) { return clips.containsKey(name); }
    float heightSpan() { return groundMaxY - groundMinY; }
    void pose(String state, float seconds, boolean loop) {
        if (loop) {
            long key = (long) state.hashCode() << 32 | Float.floatToIntBits(seconds);
            float[][] cached = loopCache.get(key);
            if (cached != null) { restore(cached); return; }
        }
        skin(state, seconds, loop);
        if (loop) loopCache.put((long) state.hashCode() << 32 | Float.floatToIntBits(seconds), snapshot());
    }
    private void skin(String state, float seconds, boolean loop) {
        localsAt(state, seconds, loop, scratchPos, scratchRot);
        skinWithLocals(scratchPos, scratchRot, null);
    }
    /** Interpolated local transforms of a clip frame; outPos/outRot must be {@link #bones()} long. */
    void localsAt(String state, float seconds, boolean loop, Vector3f[] outPos, Quaternionf[] outRot) {
        Clip clip = clips.getOrDefault(state, clips.get("idle"));
        float frame = seconds / clip.rate;
        frame = loop ? frame % clip.frames : Math.min(frame, clip.frames - 1);
        int first = (int) frame, next = loop ? (first + 1) % clip.frames : Math.min(first + 1, clip.frames - 1);
        float blend = frame - first;
        for (int i = 0; i < parents.length; i++) {
            int x = (first * parents.length + i) * 7, y = (next * parents.length + i) * 7;
            float[] data = clip.transforms;
            p.set(data[x], data[x + 1], data[x + 2]);
            v.set(data[y], data[y + 1], data[y + 2]); p.lerp(v, blend);
            outPos[i].set(p);
            a.set(data[x + 3], data[x + 4], data[x + 5], data[x + 6]).normalize();
            b.set(data[y + 3], data[y + 4], data[y + 5], data[y + 6]).normalize(); a.slerp(b, blend);
            outRot[i].set(a);
        }
    }
    /** Skins every mesh from caller-owned local transforms; outAnchors receive posed bone points. */
    void skinWithLocals(Vector3f[] localPos, Quaternionf[] localRot, Vector3f[] outAnchors) {
        for (int i = 0; i < parents.length; i++) {
            worldRot[i].set(localRot[i]);
            world[i].translationRotate(localPos[i], localRot[i]);
            if (parents[i] >= 0) {
                world[parents[i]].mul(world[i], world[i]);
                worldRot[parents[i]].mul(worldRot[i], worldRot[i]);
            }
            world[i].mul(inverse[i], skin[i]);
        }
        skinVertices();
        if (outAnchors != null) {
            for (int i = 0; i < parents.length; i++) {
                skin[i].transformPosition(anchor[i], outAnchors[i]);
            }
        }
    }
    private void skinVertices() {
        for (Mesh mesh : meshes) {
            for (int i = 0; i < mesh.vertices.length / 8; i++) {
                p.zero(); n.zero();
                for (int j = 0; j < 4; j++) {
                    float weight = mesh.weights[i * 4 + j];
                    if (weight == 0) continue;
                    Matrix4f matrix = skin[mesh.bones[i * 4 + j]];
                    int offset = i * 8;
                    v.set(mesh.vertices[offset], mesh.vertices[offset + 1], mesh.vertices[offset + 2]);
                    matrix.transformPosition(v); p.fma(weight, v);
                    v.set(mesh.vertices[offset + 3], mesh.vertices[offset + 4], mesh.vertices[offset + 5]);
                    matrix.transformDirection(v); n.fma(weight, v);
                }
                if (n.lengthSquared() > 0) n.normalize();
                int offset = i * 6;
                mesh.posed[offset] = p.x; mesh.posed[offset + 1] = p.y; mesh.posed[offset + 2] = p.z;
                mesh.posed[offset + 3] = n.x; mesh.posed[offset + 4] = n.y; mesh.posed[offset + 5] = n.z;
            }
        }
    }
    void skinCorpse(com.example.examplemod.ai.corpse.CorpsePose frame, float scale) {
        if (frame.positions.length != parents.length) throw new IllegalArgumentException("Corpse skeleton mismatch");
        for (int i = 0; i < parents.length; i++) {
            p.set(frame.positions[i]).div(scale);
            world[i].translationRotate(p, frame.rotations[i]);
            world[i].mul(inverse[i], skin[i]);
        }
        skinVertices();
    }
    float[][] snapshot() {
        float[][] copy = new float[meshes.length][];
        for (int m = 0; m < meshes.length; m++)
            copy[m] = java.util.Arrays.copyOf(meshes[m].posed, meshes[m].posed.length);
        return copy;
    }
    void restore(float[][] cached) {
        for (int m = 0; m < meshes.length; m++)
            System.arraycopy(cached[m], 0, meshes[m].posed, 0, meshes[m].posed.length);
    }
    /** Draws the currently skinned meshes; call after pose()/skinWithLocals(). */
    void render(PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        for (Mesh mesh : meshes) {
            VertexConsumer consumer = buffers.getBuffer(type(mesh.texture()));
            // TRIANGLES mode takes the source triangles as-is, three corners each.
            for (int i = 0; i < mesh.indices().length; i += 3) {
                vertex(consumer, pose, mesh, mesh.indices()[i], light, overlay);
                vertex(consumer, pose, mesh, mesh.indices()[i + 1], light, overlay);
                vertex(consumer, pose, mesh, mesh.indices()[i + 2], light, overlay);
            }
        }
    }
    private static final Map<ResourceLocation, RenderType> TYPES = new HashMap<>();
    private static RenderType type(ResourceLocation texture) {
        return TYPES.computeIfAbsent(texture, MutantShards::cutoutTriangles);
    }
    /** Opens RenderStateShard's protected constants to build a triangle-mode cutout type with a large buffer. */
    private static final class MutantShards extends RenderStateShard {
        private MutantShards() { super("projecty_mutant", () -> { }, () -> { }); }
        static RenderType cutoutTriangles(ResourceLocation texture) {
            var composite = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_CUTOUT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                    .setLightmapState(LIGHTMAP).setOverlayState(OVERLAY).createCompositeState(false);
            return RenderType.create("projecty_mutant", DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.TRIANGLES, 1 << 18, false, true, composite);
        }
    }
    private static void vertex(VertexConsumer consumer, PoseStack pose, Mesh mesh,
                               int index, int light, int overlay) {
        float[] pos = mesh.posed(); int offset = index * 6;
        consumer.vertex(pose.last().pose(), pos[offset], pos[offset + 1], pos[offset + 2]).color(255, 255, 255, 255)
                .uv(mesh.vertices()[index * 8 + 6], mesh.vertices()[index * 8 + 7])
                .overlayCoords(overlay).uv2(light)
                .normal(pose.last().normal(), pos[offset + 3], pos[offset + 4], pos[offset + 5]).endVertex();
    }
}
