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
    /** Looped states are skinned once per quantized phase and shared by every
     * entity that shows the same state and phase. Time is quantized to the
     * caller's rate (30 Hz near, coarser far) so consecutive frames and
     * nearby entities reuse one skinning pass instead of re-skinning every
     * vertex every frame. Snapshots are immutable: renderers must never
     * write into them, they render directly from the returned reference. */
    private final Map<Long, float[][]> loopCache = new LinkedHashMap<Long, float[][]>(32, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, float[][]> eldest) { return size() > 24; }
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
    /**
     * Skinned vertices for a looped state at the given time, quantized to
     * {@code quantHz} steps. Hits return the shared snapshot with no copy
     * and no skinning; misses skin the quantized phase once. The returned
     * arrays must be treated as read-only and passed to
     * {@link #renderSnapshot}.
     */
    float[][] loopPose(String state, float seconds, float quantHz) {
        long step = Math.round((double) seconds * quantHz);
        long key = ((long) state.hashCode() << 32) ^ (step & 0xffffffffL);
        float[][] cached = loopCache.get(key);
        if (cached != null) return cached;
        skin(state, step / quantHz, true);
        float[][] snap = snapshot();
        loopCache.put(key, snap);
        return snap;
    }
    /** Skins a one-shot (attack/death) pose into the working buffer; render with {@link #render}. */
    void oneShot(String state, float seconds) {
        skin(state, seconds, false);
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
        final Matrix4f[] skinMats = skin;
        final Vector3f pp = p, nn = n, vv = v;
        for (Mesh mesh : meshes) {
            final float[] bind = mesh.vertices;
            final int[] boneIds = mesh.bones;
            final float[] boneWeights = mesh.weights;
            final float[] out = mesh.posed;
            final int verts = bind.length / 8;
            for (int i = 0; i < verts; i++) {
                pp.zero(); nn.zero();
                final int vOffset = i * 8, wOffset = i * 4, oOffset = i * 6;
                for (int j = 0; j < 4; j++) {
                    float weight = boneWeights[wOffset + j];
                    if (weight == 0) continue;
                    Matrix4f matrix = skinMats[boneIds[wOffset + j]];
                    vv.set(bind[vOffset], bind[vOffset + 1], bind[vOffset + 2]);
                    matrix.transformPosition(vv); pp.fma(weight, vv);
                    vv.set(bind[vOffset + 3], bind[vOffset + 4], bind[vOffset + 5]);
                    matrix.transformDirection(vv); nn.fma(weight, vv);
                }
                if (nn.lengthSquared() > 0) nn.normalize();
                out[oOffset] = pp.x; out[oOffset + 1] = pp.y; out[oOffset + 2] = pp.z;
                out[oOffset + 3] = nn.x; out[oOffset + 4] = nn.y; out[oOffset + 5] = nn.z;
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
    /** Draws the working buffer skinned by {@link #oneShot}, {@link #skinCorpse} or {@link #skinWithLocals}. */
    void render(PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Matrix4f poseMatrix = pose.last().pose();
        org.joml.Matrix3f normalMatrix = pose.last().normal();
        for (Mesh mesh : meshes) {
            VertexConsumer consumer = buffers.getBuffer(type(mesh.texture()));
            float[] bind = mesh.vertices;
            float[] skin = mesh.posed;
            int[] indices = mesh.indices;
            for (int i = 0; i < indices.length; i++) {
                vertex(consumer, poseMatrix, normalMatrix, bind, skin, indices[i], light, overlay);
            }
        }
    }
    /**
     * Draws previously skinned vertices (a {@link #loopPose} snapshot or a
     * caller-cached corpse snapshot) without touching the working buffer,
     * so one entity's render never clobbers another's reused pose.
     */
    void renderSnapshot(PoseStack pose, MultiBufferSource buffers, int light, int overlay, float[][] posed) {
        Matrix4f poseMatrix = pose.last().pose();
        org.joml.Matrix3f normalMatrix = pose.last().normal();
        for (int m = 0; m < meshes.length; m++) {
            Mesh mesh = meshes[m];
            float[] skin = posed[m];
            float[] bind = mesh.vertices;
            int[] indices = mesh.indices;
            VertexConsumer consumer = buffers.getBuffer(type(mesh.texture()));
            // TRIANGLES mode takes the source triangles as-is, three corners each.
            for (int i = 0; i < indices.length; i++) {
                vertex(consumer, poseMatrix, normalMatrix, bind, skin, indices[i], light, overlay);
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
    private static void vertex(VertexConsumer consumer, Matrix4f poseMatrix, org.joml.Matrix3f normalMatrix,
                               float[] bind, float[] skin, int index, int light, int overlay) {
        int posedOffset = index * 6, bindOffset = index * 8;
        consumer.vertex(poseMatrix, skin[posedOffset], skin[posedOffset + 1], skin[posedOffset + 2]).color(255, 255, 255, 255)
                .uv(bind[bindOffset + 6], bind[bindOffset + 7])
                .overlayCoords(overlay).uv2(light)
                .normal(normalMatrix, skin[posedOffset + 3], skin[posedOffset + 4], skin[posedOffset + 5]).endVertex();
    }
}
