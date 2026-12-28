package com.raidpack.ai.mutant.client;

import com.google.gson.JsonParser;
import com.raidpack.ai.mutant.MutantMeshWeld;
import com.raidpack.ai.mutant.MutantPoseCache;
import com.raidpack.ai.mutant.MutantVertexBatch;
import com.raidpack.ai.mutant.MutantStaticMesh;
import com.raidpack.ai.compat.render.MutantBufferCompat;
import com.raidpack.ai.corpse.client.CorpseBloodTextures;
import com.raidpack.compat.render.EntityQuadBufferCompat;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.FloatBuffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Compact skeleton and clips; skinned unique vertices with bulk submission and a vanilla GPU pose cache. */
final class MutantModel {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_GPU_BYTES = 64L * 1024 * 1024;
    /**
     * Shared across all species, including ordinary/shadow packet slots.
     * A settled boar packet is ~3.4 MB (two extended views), heavier mutants
     * reach ~8 MB, so 32 MB capped the cheap path at roughly 5-9 bodies and
     * pushed every further corpse into the per-frame software transform.
     */
    private static final long MAX_STATIC_BYTES = 96L * 1024 * 1024;
    private static final long STATIC_PACKET_IDLE_NANOS = 10_000_000_000L;
    private static final class StaticSnapshot {
        final MutantStaticMesh[] meshes;
        final long bytes;
        long used;
        StaticSnapshot(MutantStaticMesh[] meshes, long bytes, long used) {
            this.meshes = meshes; this.bytes = bytes; this.used = used;
        }
        void close() { for (MutantStaticMesh mesh : meshes) mesh.close(); }
    }
    private static final LinkedHashMap<float[][], StaticSnapshot> STATIC_PACKETS = new LinkedHashMap<>(16, .75F, true);
    private static long staticBytes;
    private static volatile boolean gpuDisabled;

    record Mesh(ResourceLocation texture, float[] vertices, int[] bones, float[] weights,
                int[] indices, float[] posed, byte[] used, boolean detail, boolean eyes, float[] triNoise) {}
    record Clip(int frames, float rate, float[] transforms) {}
    final int[] parents;
    final Matrix4f[] inverse, world, skin;
    final Mesh[] meshes;
    final Map<String, Clip> clips = new HashMap<>();
    /** Full authored loop travel in model units (blocks); the mesh renders 1:1. */
    final float walkStride, runStride;
    /** Authored clip durations (seconds) and natural ground speeds (blocks/second). */
    final float walkDuration, runDuration, walkClipSpeed, runClipSpeed;
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
    /** Posed feet and top from idle frame 0; grounding uses these, not the bind bounds above. */
    float groundMinY = 0, groundMaxY = 1;
    private final Vector3f p = new Vector3f(), n = new Vector3f(), v = new Vector3f();
    private final Quaternionf a = new Quaternionf(), b = new Quaternionf();
    private final Vector3f[] scratchPos, blendPos;
    private final Quaternionf[] scratchRot, blendRot;
    private final MutantPoseCache frameCache;
    private final Gpu gpu;
    private final float[][] workingView;
    private final float[][] transformed;
    private final MutantVertexBatch[] vertexBatches;
    private ByteBuffer vertexStaging;

    private static final Map<String, MutantModel> CACHE = new HashMap<>();

    /** Loads (or reuses) the model of a mutant kind; throws when the asset is broken. */
    static MutantModel obtain(String id) {
        return CACHE.computeIfAbsent(id, key -> {
            try { return new MutantModel(key); }
            catch (IOException ex) { throw new IllegalStateException("Cannot load mutant " + key, ex); }
        });
    }

    /** Drops every cached model; called on resource reload. */
    static void invalidateAll() {
        for (MutantModel model : CACHE.values()) {
            model.gpu.close();
            if (model.vertexStaging != null) org.lwjgl.system.MemoryUtil.memFree(model.vertexStaging);
        }
        CACHE.clear();
        STATIC_PACKETS.values().forEach(StaticSnapshot::close);
        STATIC_PACKETS.clear();
        staticBytes = 0;
        gpuDisabled = false;
    }

    MutantModel(String id) throws IOException {
        var location = new ResourceLocation("projecty_mutants", "models/" + id + ".pymt");
        try (var input = new DataInputStream(new GZIPInputStream(Minecraft.getInstance()
                .getResourceManager().open(location)))) {
            if (input.readInt() != 0x50594D54 || input.readInt() != 1) throw new IOException("Invalid PYMT");
            int count = count(input, 256);
            parents = new int[count]; inverse = new Matrix4f[count];
            world = new Matrix4f[count]; skin = new Matrix4f[count];
            for (int i = 0; i < count; i++) {
                parents[i] = input.readInt();
                if (parents[i] < -1 || parents[i] >= i) throw new IOException("Invalid bone parent");
                inverse[i] = new Matrix4f().set(floats(input, 16));
                world[i] = new Matrix4f();
                skin[i] = new Matrix4f();
            }
            Mesh[] loaded = new Mesh[count(input, 64)];
            for (int m = 0; m < loaded.length; m++) {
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
                MutantMeshWeld.Result packed = MutantMeshWeld.compact(data, bones, weights, indices);
                boolean detail = texture.getPath().contains("_fur");
                boolean eyes = "krovosos".equals(id) && loaded.length >= 2 && m == 0 && packed.indices().length <= 360;
                loaded[m] = new Mesh(texture, packed.vertices(), packed.bones(), packed.weights(),
                        packed.indices(), new float[packed.vertices().length / 8 * 6], packed.used(), detail, eyes,
                        buildTriangleNoise(packed.vertices(), packed.indices()));
            }
            meshes = mergeSameTexture(loaded);
            int clipCount = count(input, 32);
            for (int i = 0; i < clipCount; i++) {
                String name = input.readUTF(); int frames = count(input, 2000); float rate = input.readFloat();
                if (!(rate > 0) || !Float.isFinite(rate)) throw new IOException("Invalid frame rate");
                clips.put(name, new Clip(frames, rate, floats(input, frames * count * 7)));
            }
            if (!clips.containsKey("idle") || maxY <= minY || input.read() != -1)
                throw new IOException("Incomplete model");
        }
        var strideLocation = new ResourceLocation("projecty_mutants", "models/" + id + ".locomotion.json");
        try (var reader = new InputStreamReader(Minecraft.getInstance().getResourceManager()
                .open(strideLocation), StandardCharsets.UTF_8)) {
            var strides = JsonParser.parseReader(reader).getAsJsonObject();
            walkStride = strides.get("walkStride").getAsFloat();
            runStride = strides.get("runStride").getAsFloat();
            if (!(walkStride > 0) || !Float.isFinite(walkStride)
                    || !(runStride > 0) || !Float.isFinite(runStride))
                throw new IOException("Invalid mutant stride: " + id);
        }
        Clip walkClip = clips.getOrDefault("walk", clips.get("idle"));
        Clip runClip = clips.getOrDefault("run", walkClip);
        walkDuration = walkClip != null ? walkClip.frames() * walkClip.rate() : 1F;
        runDuration = runClip != null ? runClip.frames() * runClip.rate() : 1F;
        walkClipSpeed = walkDuration > 0 ? walkStride / walkDuration : 1F;
        runClipSpeed = runDuration > 0 ? runStride / runDuration : 1F;
        int boneCount = parents.length;
        scratchPos = new Vector3f[boneCount];
        scratchRot = new Quaternionf[boneCount];
        blendPos = new Vector3f[boneCount];
        blendRot = new Quaternionf[boneCount];
        for (int i = 0; i < boneCount; i++) {
            scratchPos[i] = new Vector3f();
            scratchRot[i] = new Quaternionf();
            blendPos[i] = new Vector3f();
            blendRot[i] = new Quaternionf();
        }
        int posedBytes = 0;
        int gpuBytes = 0;
        for (Mesh mesh : meshes) {
            posedBytes += mesh.posed.length * 4;
            gpuBytes += mesh.indices.length * 56;
        }
        frameCache = new MutantPoseCache(Math.max(2, Math.min(256, 16_000_000 / Math.max(1, posedBytes))));
        gpu = new Gpu(Math.max(8, Math.min(64, (int) (MAX_GPU_BYTES / Math.max(1, gpuBytes)))));
        workingView = new float[meshes.length][];
        transformed = new float[meshes.length][];
        vertexBatches = new MutantVertexBatch[meshes.length];
        for (int m = 0; m < meshes.length; m++) {
            workingView[m] = meshes[m].posed;
            transformed[m] = new float[meshes[m].posed.length];
            vertexBatches[m] = new MutantVertexBatch(meshes[m].vertices, meshes[m].indices, 8_000_000 / meshes.length);
        }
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

    private static Mesh[] mergeSameTexture(Mesh[] loaded) {
        boolean needsMerge = false;
        for (int i = 0; i < loaded.length && !needsMerge; i++) {
            for (int j = i + 1; j < loaded.length; j++) {
                if (loaded[i].texture.equals(loaded[j].texture) && loaded[i].detail == loaded[j].detail
                        && loaded[i].eyes == loaded[j].eyes) {
                    needsMerge = true;
                    break;
                }
            }
        }
        if (!needsMerge) return loaded;
        boolean[] consumed = new boolean[loaded.length];
        List<Mesh> merged = new ArrayList<>(loaded.length);
        for (int i = 0; i < loaded.length; i++) {
            if (consumed[i]) continue;
            MutantMeshWeld.Result acc = resultOf(loaded[i]);
            consumed[i] = true;
            for (int j = i + 1; j < loaded.length; j++) {
                if (consumed[j] || !loaded[i].texture.equals(loaded[j].texture)
                        || loaded[i].detail != loaded[j].detail
                        || loaded[i].eyes != loaded[j].eyes) continue;
                acc = MutantMeshWeld.merge(acc, resultOf(loaded[j]));
                consumed[j] = true;
            }
            merged.add(new Mesh(loaded[i].texture, acc.vertices(), acc.bones(), acc.weights(),
                    acc.indices(), new float[acc.vertices().length / 8 * 6], acc.used(), loaded[i].detail, loaded[i].eyes,
                    buildTriangleNoise(acc.vertices(), acc.indices())));
        }
        return merged.toArray(Mesh[]::new);
    }

    private static MutantMeshWeld.Result resultOf(Mesh mesh) {
        return new MutantMeshWeld.Result(mesh.vertices, mesh.bones, mesh.weights, mesh.indices, mesh.used);
    }

    static long poseKey(String state, float seconds, float quantHz) {
        long step = Math.round((double) seconds * quantHz);
        return ((long) state.hashCode() << 32) ^ (step & 0xffffffffL);
    }
    /**
     * Quantized distant pose. The view is consumed immediately by the renderer;
     * only native clip frames are cached, so elapsed ticks do not create new keys.
     */
    float[][] loopPose(String state, float seconds, float quantHz) {
        Clip clip = clips.getOrDefault(state, clips.get("idle"));
        pose(state, MutantPoseCache.loopSample(seconds, clip.rate, clip.frames, quantHz).seconds(), true);
        return workingView;
    }
    /** Skins a one-shot (attack/death) pose directly with bone-space slerp for smooth fast swings. */
    void oneShot(String state, float seconds) {
        skin(state, seconds, false);
    }
    /** Blends two looped clips so a gait change does not pop the skeleton. */
    void poseBlend(String fromState, float fromSeconds, String toState, float toSeconds, boolean toLoop, float blend) {
        if (blend >= .995F || (fromState.equals(toState) && Math.abs(fromSeconds - toSeconds) < 0.01F)) {
            pose(toState, toSeconds, toLoop);
            return;
        }
        if (blend <= .005F) {
            pose(fromState, fromSeconds, true);
            return;
        }
        localsAt(toState, toSeconds, toLoop, scratchPos, scratchRot);
        localsAt(fromState, fromSeconds, true, blendPos, blendRot);
        for (int i = 0; i < parents.length; i++) {
            blendPos[i].lerp(scratchPos[i], blend);
            blendRot[i].slerp(scratchRot[i], blend);
        }
        skinWithLocals(blendPos, blendRot);
    }
    /** Samples a nearby loop at the exact render time, without visible pose stepping. */
    void pose(String state, float seconds, boolean loop) {
        String name = clips.containsKey(state) ? state : "idle";
        Clip clip = clips.get(name);
        frameCache.sample(name, seconds, clip.rate, clip.frames, loop, frame -> {
            localsAtFrame(clip, frame, false, scratchPos, scratchRot);
            skinWithLocals(scratchPos, scratchRot);
            return snapshot();
        }, workingView);
    }
    private void skin(String state, float seconds, boolean loop) {
        localsAt(state, seconds, loop, scratchPos, scratchRot);
        skinWithLocals(scratchPos, scratchRot);
    }
    /** Interpolated local transforms of a clip frame; outPos/outRot must match the skeleton. */
    private void localsAt(String state, float seconds, boolean loop, Vector3f[] outPos, Quaternionf[] outRot) {
        Clip clip = clips.getOrDefault(state, clips.get("idle"));
        float frame = MutantMeshWeld.loopedFrame(seconds, clip.rate, clip.frames, loop);
        localsAtFrame(clip, frame, loop, outPos, outRot);
    }
    private void localsAtFrame(Clip clip, float frame, boolean loop, Vector3f[] outPos, Quaternionf[] outRot) {
        int first = (int) frame;
        int next = loop ? (first + 1) % clip.frames : Math.min(first + 1, clip.frames - 1);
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
    private void skinWithLocals(Vector3f[] localPos, Quaternionf[] localRot) {
        for (int i = 0; i < parents.length; i++) {
            world[i].translationRotate(localPos[i], localRot[i]);
            if (parents[i] >= 0) world[parents[i]].mul(world[i], world[i]);
            world[i].mul(inverse[i], skin[i]);
        }
        skinVertices();
    }
    private void skinVertices() {
        final Matrix4f[] skinMats = skin;
        final Vector3f pp = p, nn = n, vv = v;
        for (Mesh mesh : meshes) {
            final float[] bind = mesh.vertices;
            final int[] boneIds = mesh.bones;
            final float[] boneWeights = mesh.weights;
            final byte[] used = mesh.used;
            final float[] out = mesh.posed;
            final int verts = bind.length / 8;
            for (int i = 0; i < verts; i++) {
                final int vOffset = i * 8, wOffset = i * 4, oOffset = i * 6;
                final int influences = used[i];
                if (influences == 1) {
                    Matrix4f matrix = skinMats[boneIds[wOffset]];
                    vv.set(bind[vOffset], bind[vOffset + 1], bind[vOffset + 2]);
                    matrix.transformPosition(vv);
                    out[oOffset] = vv.x; out[oOffset + 1] = vv.y; out[oOffset + 2] = vv.z;
                    vv.set(bind[vOffset + 3], bind[vOffset + 4], bind[vOffset + 5]);
                    matrix.transformDirection(vv);
                    out[oOffset + 3] = vv.x; out[oOffset + 4] = vv.y; out[oOffset + 5] = vv.z;
                    continue;
                }
                pp.zero(); nn.zero();
                for (int j = 0; j < influences; j++) {
                    float weight = boneWeights[wOffset + j];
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
    void skinCorpse(com.raidpack.ai.corpse.CorpsePose frame, float scale) {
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
    float[][] workingPosed() { return workingView; }

    ResourceLocation primaryTexture() {
        return meshes[meshes.length - 1].texture();
    }

    /**
     * Renders only the still-solid triangles during a bloodsucker cloak transition
     * through the native entity RenderType so Hysteria/Oculus lighting, shadows and
     * atmospheric fog match the surrounding world 1:1.
     */
    void renderDissolvedSnapshot(PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                 float[][] posed, boolean details, float cloakAmount,
                                 float dissolveDir, float glitch, float timeSeconds) {
        Matrix4f poseMatrix = pose.last().pose();
        Matrix3f normalMatrix = pose.last().normal();
        float baseY = groundMinY;
        float invSpan = 1.0F / Math.max(0.25F, groundMaxY - groundMinY);
        float threshold = cloakAmount * 1.16F - 0.08F;
        for (int m = 0; m < meshes.length; m++) {
            Mesh mesh = meshes[m];
            if (!details && mesh.detail) continue;
            float[] skin = posed == null ? mesh.posed : posed[m];
            float[] bind = mesh.vertices;
            int[] indices = mesh.indices;
            float[] triNoise = mesh.triNoise;
            float[] view = transformed[m];
            for (int i = 0; i < skin.length; i += 6) {
                p.set(skin[i], skin[i + 1], skin[i + 2]);
                poseMatrix.transformPosition(p);
                n.set(skin[i + 3], skin[i + 4], skin[i + 5]);
                normalMatrix.transform(n);
                view[i] = p.x; view[i + 1] = p.y; view[i + 2] = p.z;
                view[i + 3] = n.x; view[i + 4] = n.y; view[i + 5] = n.z;
            }
            VertexConsumer consumer = buffers.getBuffer(type(mesh.texture()));
            int triCount = indices.length / 3;
            for (int t = 0; t < triCount; t++) {
                int base = t * 3;
                int i0 = indices[base], i1 = indices[base + 1], i2 = indices[base + 2];
                float cy = (skin[i0 * 6 + 1] + skin[i1 * 6 + 1] + skin[i2 * 6 + 1]) * (1.0F / 3.0F);
                float h = (cy - baseY) * invSpan;
                if (h < 0.0F) h = 0.0F; else if (h > 1.0F) h = 1.0F;
                float dir = dissolveDir >= 0.0F ? h : (1.0F - h);
                float noise = triNoise[t];
                float field = dir * 0.62F + noise * 0.38F;
                float localThresh = threshold;
                if (glitch > 0.03F) {
                    float wave = (float) Math.sin(noise * 19.0F + timeSeconds * 24.0F) * 0.5F + 0.5F;
                    if (wave > 0.42F) localThresh -= glitch * 0.55F * wave;
                }
                if (field < localThresh) continue;
                for (int c = 0; c < 3; c++) {
                    int idx = indices[base + c], o = idx * 6, uv = idx * 8;
                    consumer.vertex(view[o], view[o + 1], view[o + 2], 1, 1, 1, 1,
                            bind[uv + 6], bind[uv + 7], overlay, light,
                            view[o + 3], view[o + 4], view[o + 5]);
                }
            }
        }
    }

    private static float[] buildTriangleNoise(float[] vertices, int[] indices) {
        int triCount = indices.length / 3;
        float[] out = new float[triCount];
        for (int t = 0; t < triCount; t++) {
            int i0 = indices[t * 3] * 8, i1 = indices[t * 3 + 1] * 8, i2 = indices[t * 3 + 2] * 8;
            float cx = (vertices[i0] + vertices[i1] + vertices[i2]) * (1.0F / 3.0F);
            float cy = (vertices[i0 + 1] + vertices[i1 + 1] + vertices[i2 + 1]) * (1.0F / 3.0F);
            float cz = (vertices[i0 + 2] + vertices[i1 + 2] + vertices[i2 + 2]) * (1.0F / 3.0F);
            out[t] = fbmBind3(cx * 3.7F, cy * 3.7F, cz * 3.7F);
        }
        return out;
    }

    private static float fbmBind3(float x, float y, float z) {
        return noiseBind3(x, y, z) * 0.65F
                + noiseBind3(x * 2.07F + 11.3F, y * 2.07F - 4.7F, z * 2.07F + 7.9F) * 0.35F;
    }

    private static float noiseBind3(float x, float y, float z) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        fx = fx * fx * (3.0F - 2.0F * fx);
        fy = fy * fy * (3.0F - 2.0F * fy);
        fz = fz * fz * (3.0F - 2.0F * fz);
        float nx00 = lerpF(hashBind3(ix, iy, iz), hashBind3(ix + 1, iy, iz), fx);
        float nx10 = lerpF(hashBind3(ix, iy + 1, iz), hashBind3(ix + 1, iy + 1, iz), fx);
        float nx01 = lerpF(hashBind3(ix, iy, iz + 1), hashBind3(ix + 1, iy, iz + 1), fx);
        float nx11 = lerpF(hashBind3(ix, iy + 1, iz + 1), hashBind3(ix + 1, iy + 1, iz + 1), fx);
        return lerpF(lerpF(nx00, nx10, fy), lerpF(nx01, nx11, fy), fz);
    }

    private static float hashBind3(int x, int y, int z) {
        float px = fractF(x * 0.1031F), py = fractF(y * 0.1031F), pz = fractF(z * 0.1031F);
        float d = px * (py + 33.33F) + py * (pz + 33.33F) + pz * (px + 33.33F);
        return fractF((px + d + py + d) * (pz + d));
    }

    private static float fractF(float v) { return v - (float) Math.floor(v); }
    private static float lerpF(float a, float b, float t) { return a + (b - a) * t; }

    /**
     * Emits entity-local skinned triangles into a {@link BloodsuckerCloakRenderer#CLOAK_FORMAT}
     * builder. Packs normalized body height into Color.r and the eyeball mask into Color.g.
     */
    void emitCloakTriangles(BufferBuilder builder, float[][] posed) {
        float baseY = groundMinY;
        float invSpan = 1.0F / Math.max(0.25F, groundMaxY - groundMinY);
        for (int m = 0; m < meshes.length; m++) {
            Mesh mesh = meshes[m];
            float[] skin = posed == null ? mesh.posed : posed[m];
            float[] bind = mesh.vertices;
            int[] indices = mesh.indices;
            int eyeFlag = mesh.eyes ? 255 : 0;
            for (int i = 0; i < indices.length; i++) {
                int index = indices[i];
                int o = index * 6;
                int uv = index * 8;
                float py = skin[o + 1];
                float h = (py - baseY) * invSpan;
                int heightByte = h <= 0.0F ? 0 : h >= 1.0F ? 255 : Math.round(h * 255.0F);
                builder.vertex(skin[o], py, skin[o + 2])
                        .color(heightByte, eyeFlag, 255, 255)
                        .uv(bind[uv + 6], bind[uv + 7])
                        .normal(skin[o + 3], skin[o + 4], skin[o + 5])
                        .endVertex();
            }
        }
    }
    /** Draws a looped clip through the GPU pose cache, or false when GL baking is unavailable. */
    boolean drawLooped(PoseStack pose, int light, int overlay, String state, float seconds,
                       float quantHz, boolean details) {
        String name = clips.containsKey(state) ? state : "idle";
        Clip clip = clips.get(name);
        var sample = MutantPoseCache.loopSample(seconds, clip.rate, clip.frames, quantHz);
        return gpu.draw(pose, light, overlay, new LoopKey(name, sample.steps(), sample.step()), details, -1, () -> {
            pose(name, sample.seconds(), true);
            return workingView;
        });
    }
    /** Draws a previously skinned snapshot through the GPU pose cache. */
    boolean drawPosed(PoseStack pose, int light, int overlay, float[][] posed, long poseKey,
                      boolean details, int bloodVariant) {
        return gpu.draw(pose, light, overlay, poseKey, details, bloodVariant, () -> posed);
    }
    /**
     * Draws previously skinned vertices (a {@link #loopPose} view or a
     * caller-cached corpse snapshot) without touching the working buffer,
     * so one entity's render never clobbers another's reused pose.
     */
    void renderSnapshot(PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                        float[][] posed, boolean details) {
        renderPosed(pose, buffers, light, overlay, posed, details, false, -1);
    }
    /** Only immutable corpse snapshots can retain complete packets across render passes. */
    void renderSettledSnapshot(PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                              float[][] posed, boolean details) {
        renderPosed(pose, buffers, light, overlay, posed, details, true, -1);
    }
    void renderCorpseSnapshot(PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                              float[][] posed, boolean details, boolean settled, int bloodVariant) {
        renderPosed(pose, buffers, light, overlay, posed, details, settled, bloodVariant);
    }
    private StaticSnapshot staticSnapshot(float[][] posed) {
        long now = System.nanoTime();
        StaticSnapshot cached = STATIC_PACKETS.get(posed);
        if (cached != null) { cached.used = now; return cached; }
        long bytes = 0;
        for (MutantVertexBatch batch : vertexBatches) bytes += batch.staticMeshBytes();
        if (bytes > MAX_STATIC_BYTES) return null;
        while (staticBytes + bytes > MAX_STATIC_BYTES) {
            var iterator = STATIC_PACKETS.entrySet().iterator();
            StaticSnapshot oldest = iterator.next().getValue();
            // A pile larger than the budget must fall back instead of rebuilding
            // and evicting every visible body's packets on every frame.
            if (now - oldest.used < 2_000_000_000L) return null;
            staticBytes -= oldest.bytes;
            oldest.close();
            iterator.remove();
        }
        MutantStaticMesh[] packets = new MutantStaticMesh[meshes.length];
        for (int m = 0; m < meshes.length; m++) packets[m] = vertexBatches[m].staticMesh(posed[m]);
        cached = new StaticSnapshot(packets, bytes, now);
        STATIC_PACKETS.put(posed, cached);
        staticBytes += bytes;
        return cached;
    }

    /** Drop inactive native packets even when no new corpse needs the space. */
    static void trimIdleCorpsePackets() {
        if (STATIC_PACKETS.isEmpty()) return;
        long now = System.nanoTime();
        var iterator = STATIC_PACKETS.values().iterator();
        while (iterator.hasNext()) {
            StaticSnapshot cached = iterator.next();
            if (now - cached.used < STATIC_PACKET_IDLE_NANOS) break;
            iterator.remove();
            staticBytes -= cached.bytes;
            cached.close();
        }
    }

    private void renderPosed(PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                             float[][] posed, boolean details, boolean settled, int bloodVariant) {
        Matrix4f poseMatrix = pose.last().pose();
        org.joml.Matrix3f normalMatrix = pose.last().normal();
        for (int m = 0; m < meshes.length; m++) {
            Mesh mesh = meshes[m];
            if (!details && mesh.detail) continue;
            float[] skin = posed == null ? mesh.posed : posed[m];
            float[] bind = mesh.vertices;
            int[] indices = mesh.indices;
            VertexConsumer consumer = buffers.getBuffer(type(CorpseBloodTextures.texture(
                    mesh.texture(), bloodVariant, false)));
            BufferBuilder builder = MutantBufferCompat.builder(consumer);
            int stride = builder == null ? 0 : MutantBufferCompat.stride(builder);
            long entityIds = stride == MutantVertexBatch.OCULUS_STRIDE ? MutantBufferCompat.entityIds() : 0;
            if (settled && stride != 0 && MutantBufferCompat.stride(builder) == stride) {
                boolean extended = stride == MutantVertexBatch.OCULUS_STRIDE;
                if (!extended || MutantStaticMesh.supports(normalMatrix)) {
                    StaticSnapshot cached = staticSnapshot(posed);
                    if (cached != null) {
                        // The cached packet slot is submitted directly; no intermediate staging copy.
                        ByteBuffer packet = cached.meshes[m].pack(poseMatrix, normalMatrix, overlay, light, extended, entityIds);
                        if (packet != null) {
                            builder.putBulkData(packet);
                            packet.position(0);
                            continue;
                        }
                    }
                }
            }
            float[] view = transformed[m];
            // Transform each unique vertex once, rather than once for every triangle corner.
            for (int i = 0; i < skin.length; i += 6) {
                p.set(skin[i], skin[i + 1], skin[i + 2]);
                poseMatrix.transformPosition(p);
                n.set(skin[i + 3], skin[i + 4], skin[i + 5]);
                normalMatrix.transform(n);
                view[i] = p.x; view[i + 1] = p.y; view[i + 2] = p.z;
                view[i + 3] = n.x; view[i + 4] = n.y; view[i + 5] = n.z;
            }
            if (stride != 0) {
                boolean extended = stride == MutantVertexBatch.OCULUS_STRIDE;
                // Recheck after optional compatibility access, before appending any bytes.
                if (MutantBufferCompat.stride(builder) == stride) {
                    MutantVertexBatch batch = vertexBatches[m];
                    int bytes = batch.byteSize(extended);
                    prepareStaging(bytes);
                    batch.write(vertexStaging, view, overlay, light, extended, entityIds, skin, normalMatrix);
                    builder.putBulkData(vertexStaging);
                    continue;
                }
            }
            for (int i = 0; i < indices.length; i++) {
                int index = indices[i], o = index * 6, uv = index * 8;
                // BufferBuilder's complete-vertex path also goes through shader-mod consumers.
                consumer.vertex(view[o], view[o + 1], view[o + 2], 1, 1, 1, 1,
                        bind[uv + 6], bind[uv + 7], overlay, light,
                        view[o + 3], view[o + 4], view[o + 5]);
            }
        }
    }
    private void prepareStaging(int bytes) {
        if (vertexStaging == null || vertexStaging.capacity() < bytes) {
            if (vertexStaging != null) org.lwjgl.system.MemoryUtil.memFree(vertexStaging);
            vertexStaging = null;
            vertexStaging = org.lwjgl.system.MemoryUtil.memAlloc(bytes).order(ByteOrder.nativeOrder());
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
                    .setTextureState(new MipmappedTextureShard(texture))
                    .setLightmapState(LIGHTMAP).setOverlayState(OVERLAY).createCompositeState(false);
            return RenderType.create("projecty_mutant", DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.TRIANGLES, 1 << 18, false, false, composite);
        }
        private static final class MipmappedTextureShard extends TextureStateShard {
            private final ResourceLocation location;
            MipmappedTextureShard(ResourceLocation location) {
                super(location, true, true);
                this.location = location;
            }
            @Override
            public void setupRenderState() {
                MutantTextureFilter.prepareBeforeBind(location);
                super.setupRenderState();
                MutantTextureFilter.preparePbrAfterBind(location);
            }
        }
    }
    static int quantizeLight(int packed) {
        int low = packed & 0xFFFF;
        int high = (packed >>> 16) & 0xFFFF;
        return ((high >> 5) << 5) << 16 | ((low >> 5) << 5);
    }

    private final class Gpu {
        private final int limit;
        private final LinkedHashMap<GpuKey, VertexBuffer[]> poses = new LinkedHashMap<>(16, .75F, true);
        private VertexFormat drawFormat;
        private MutantDrawAttributes attributes;

        private Gpu(int limit) { this.limit = limit; }

        boolean draw(PoseStack pose, int light, int overlay, Object poseKey, boolean details, int bloodVariant,
                     java.util.function.Supplier<float[][]> posed) {
            if (gpuDisabled || !RenderSystem.isOnRenderThread()) return false;
            VertexFormat format = GL.getCapabilities().OpenGL33
                    ? EntityQuadBufferCompat.currentEntityFormat() : null;
            if (format == null && MutantBufferCompat.extended()) return false;
            if (format != drawFormat) {
                clearBuffers();
                drawFormat = format;
            }
            GpuKey key;
            int bakeLight = light;
            int bakeOverlay = overlay;
            if (drawFormat != null) {
                try {
                    if (attributes == null) attributes = new MutantDrawAttributes();
                    long ids = drawFormat == DefaultVertexFormat.NEW_ENTITY ? 0L : EntityQuadBufferCompat.ids();
                    attributes.update(overlay, light, ids);
                } catch (Throwable error) {
                    close();
                    disable(error);
                    return false;
                }
                key = new GpuKey(poseKey, 0, 0);
            } else {
                bakeLight = quantizeLight(light);
                key = new GpuKey(poseKey, bakeLight, overlay);
            }
            VertexBuffer[] buffers = poses.get(key);
            if (buffers == null) {
                try {
                    buffers = bake(posed.get(), bakeLight, bakeOverlay);
                } catch (Throwable error) {
                    close();
                    disable(error);
                    return false;
                }
                if (buffers == null) {
                    close();
                    gpuDisabled = true;
                    return false;
                }
                poses.put(key, buffers);
                while (poses.size() > limit) {
                    Iterator<Map.Entry<GpuKey, VertexBuffer[]>> iterator = poses.entrySet().iterator();
                    Map.Entry<GpuKey, VertexBuffer[]> eldest = iterator.next();
                    closeAll(eldest.getValue());
                    iterator.remove();
                }
            }
            try {
                submit(pose, buffers, details, bloodVariant);
                return true;
            } catch (Throwable error) {
                close();
                disable(error);
                return false;
            }
        }

        private VertexBuffer[] bake(float[][] posed, int light, int overlay) {
            VertexBuffer[] out = new VertexBuffer[meshes.length];
            try {
                for (int m = 0; m < meshes.length; m++) {
                    Mesh mesh = meshes[m];
                    int[] indices = mesh.indices;
                    if (indices.length == 0) continue;
                    BufferBuilder builder = new BufferBuilder(Math.max(1 << 16, indices.length * 56 + 256));
                    builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.NEW_ENTITY);
                    float[] skin = posed[m];
                    float[] bind = mesh.vertices;
                    int lightLow = light & 0xFFFF;
                    int lightHigh = (light >>> 16) & 0xFFFF;
                    for (int i = 0; i < indices.length; i++) {
                        int index = indices[i];
                        int posedOffset = index * 6, bindOffset = index * 8;
                        builder.vertex(skin[posedOffset], skin[posedOffset + 1], skin[posedOffset + 2])
                                .color(255, 255, 255, 255)
                                .uv(bind[bindOffset + 6], bind[bindOffset + 7])
                                .overlayCoords(overlay)
                                .uv2(lightLow, lightHigh)
                                .normal(skin[posedOffset + 3], skin[posedOffset + 4], skin[posedOffset + 5])
                                .endVertex();
                    }
                    BufferBuilder.RenderedBuffer rendered = builder.end();
                    VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    out[m] = vbo;
                    vbo.bind();
                    try {
                        vbo.upload(rendered);
                        if (drawFormat != null) {
                            if (vbo.getFormat() != drawFormat) {
                                throw new IllegalStateException("Unexpected mutant vertex format");
                            }
                            var names = drawFormat.getElementAttributeNames();
                            attributes.attach(names.indexOf("UV1"), names.indexOf("UV2"), names.indexOf("iris_Entity"));
                        }
                    } finally {
                        VertexBuffer.unbind();
                    }
                }
                return out;
            } catch (Throwable error) {
                closeAll(out);
                LOGGER.error("Could not bake mutant GPU mesh", error);
                return null;
            }
        }

        private void submit(PoseStack pose, VertexBuffer[] buffers, boolean details, int bloodVariant) {
            Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix());
            Matrix4f modelView = new Matrix4f(base).mul(pose.last().pose());
            Matrix3f rotInverse = new Matrix3f(pose.last().normal()).transpose();
            Matrix4f projection = RenderSystem.getProjectionMatrix();
            RenderType active = null;
            ShaderInstance shader = null;
            Vector3f light0 = null, light1 = null;
            try {
                for (int m = 0; m < meshes.length; m++) {
                    Mesh mesh = meshes[m];
                    VertexBuffer vbo = buffers[m];
                    if (vbo == null || (!details && mesh.detail)) continue;
                    RenderType renderType = type(CorpseBloodTextures.texture(
                            mesh.texture(), bloodVariant, false));
                    if (renderType != active) {
                        if (active != null) {
                            shader.clear();
                            restoreLights(shader, light0, light1);
                            active.clearRenderState();
                        }
                        renderType.setupRenderState();
                        active = renderType;
                        shader = RenderSystem.getShader();
                        if (shader == null) throw new IllegalStateException("Missing entity shader");
                        light0 = readUniform(shader.LIGHT0_DIRECTION);
                        light1 = readUniform(shader.LIGHT1_DIRECTION);
                        applyBakedShader(shader, modelView, rotInverse, projection, light0, light1);
                    }
                    vbo.bind();
                    vbo.draw();
                    VertexBuffer.unbind();
                }
            } finally {
                if (active != null) {
                    if (shader != null) {
                        shader.clear();
                        restoreLights(shader, light0, light1);
                    }
                    active.clearRenderState();
                }
            }
        }

        private void clearBuffers() {
            for (VertexBuffer[] buffers : poses.values()) closeAll(buffers);
            poses.clear();
        }

        private void close() {
            clearBuffers();
            if (attributes != null) {
                attributes.close();
                attributes = null;
            }
            drawFormat = null;
        }
    }

    private record LoopKey(String clip, int steps, int step) {}
    private record GpuKey(Object pose, int light, int overlay) {}

    private static void disable(Throwable error) {
        gpuDisabled = true;
        LOGGER.warn("Mutant GPU rendering disabled, using software path", error);
    }

    private static void closeAll(VertexBuffer[] buffers) {
        if (buffers == null) return;
        for (VertexBuffer vbo : buffers) closeQuietly(vbo);
    }

    private static void closeQuietly(VertexBuffer vbo) {
        if (vbo == null) return;
        try { vbo.close(); } catch (Throwable ignored) { }
    }

    private static void applyBakedShader(ShaderInstance shader, Matrix4f modelView,
                                         Matrix3f rotInverse, Matrix4f projection,
                                         Vector3f light0, Vector3f light1) {
        shader.setSampler("Sampler0", RenderSystem.getShaderTexture(0));
        shader.setSampler("Sampler1", RenderSystem.getShaderTexture(1));
        shader.setSampler("Sampler2", RenderSystem.getShaderTexture(2));
        if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(modelView);
        if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(projection);
        if (shader.INVERSE_VIEW_ROTATION_MATRIX != null) {
            shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        }
        if (shader.COLOR_MODULATOR != null) shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        if (shader.GLINT_ALPHA != null) shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        if (shader.FOG_START != null) shader.FOG_START.set(RenderSystem.getShaderFogStart());
        if (shader.FOG_END != null) shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        if (shader.FOG_COLOR != null) shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        if (shader.FOG_SHAPE != null) shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        if (shader.TEXTURE_MATRIX != null) shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        if (shader.GAME_TIME != null) shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
        if (shader.LIGHT0_DIRECTION != null && light0 != null) {
            shader.LIGHT0_DIRECTION.set(counterRotate(rotInverse, light0));
        }
        if (shader.LIGHT1_DIRECTION != null && light1 != null) {
            shader.LIGHT1_DIRECTION.set(counterRotate(rotInverse, light1));
        }
        shader.apply();
    }

    private static void restoreLights(ShaderInstance shader, Vector3f light0, Vector3f light1) {
        if (shader == null) return;
        if (shader.LIGHT0_DIRECTION != null && light0 != null) shader.LIGHT0_DIRECTION.set(light0);
        if (shader.LIGHT1_DIRECTION != null && light1 != null) shader.LIGHT1_DIRECTION.set(light1);
    }

    private static Vector3f readUniform(Uniform uniform) {
        if (uniform == null) return new Vector3f(0.0F, 1.0F, 0.0F);
        FloatBuffer values = uniform.getFloatBuffer();
        if (values == null || values.capacity() < 3) return new Vector3f(0.0F, 1.0F, 0.0F);
        return new Vector3f(values.get(0), values.get(1), values.get(2));
    }

    private static Vector3f counterRotate(Matrix3f rotInverse, Vector3f light) {
        Vector3f out = new Vector3f(light);
        rotInverse.transform(out);
        out.normalize();
        return out;
    }
}
