package com.raidpack.client.model;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.raidpack.compat.render.EntityQuadBufferCompat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Direct OpenGL 3.3 indexed GPU renderer for 22-bone articulated DQS armor suits.
 *
 * <p>Replaces per-triangle {@code VertexConsumer} degenerate-quad emission (which caused
 * tens of thousands of virtual calls, per-quad matrix transforms, Oculus CPU
 * {@code NormalHelper.computeTangent}, and megabytes of redundant buffer uploads per frame)
 * with static index/UV buffers, a compact 16/20-byte per-unique-vertex streamed dynamic VBO
 * (with buffer orphaning), and a single instanced per-draw uniform record for color,
 * overlay, lightmap, and Oculus material IDs.</p>
 */
final class ArticulatedArmorGpu {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DYNAMIC_STRIDE_VANILLA = 16; // pos(12) + normal(4)
    static final int DYNAMIC_STRIDE_IRIS = 20;    // pos(12) + normal(4) + tangent(4)
    private static final int STATIC_STRIDE = 16;  // uv0(8) + midUv(8)
    private static final int UNIFORM_STRIDE = 20; // color(4) + uv1(4) + uv2(4) + irisEntity(6) + pad(2)

    private static final Map<LegacyArmorModel.ArticulatedSuit, GpuSuit> SUITS = new ConcurrentHashMap<>();
    private static volatile boolean disabled;

    private static int sharedDynamicVbo;
    private static int sharedUniformVbo;
    private static ByteBuffer stagingBuffer;
    private static int stagingCapacity;

    private ArticulatedArmorGpu() { }

    static void clearAll() {
        if (RenderSystem.isOnRenderThread()) {
            clearAllOnRenderThread();
        } else {
            RenderSystem.recordRenderCall(ArticulatedArmorGpu::clearAllOnRenderThread);
        }
    }

    private static void clearAllOnRenderThread() {
        for (GpuSuit suit : SUITS.values()) {
            suit.close();
        }
        SUITS.clear();
        if (sharedDynamicVbo != 0) {
            GL15C.glDeleteBuffers(sharedDynamicVbo);
            sharedDynamicVbo = 0;
        }
        if (sharedUniformVbo != 0) {
            GL15C.glDeleteBuffers(sharedUniformVbo);
            sharedUniformVbo = 0;
        }
        if (stagingBuffer != null) {
            MemoryUtil.memFree(stagingBuffer);
            stagingBuffer = null;
            stagingCapacity = 0;
        }
    }

    static boolean render(LegacyArmorModel.ArticulatedSuit suit,
                          PoseStack poseStack,
                          ResourceLocation texture,
                          int packedLight,
                          int packedOverlay,
                          float[] boneReal,
                          float[] boneDual,
                          boolean detailGroups,
                          boolean skipHead,
                          boolean skipLeftArm,
                          boolean skipRightArm,
                          float red, float green, float blue, float alpha) {
        if (disabled || !GL.getCapabilities().OpenGL33 || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        VertexFormat expectedFormat = EntityQuadBufferCompat.currentEntityFormat();
        if (expectedFormat == null) {
            return false;
        }
        int activeMask = suit.activeBucketMask(detailGroups, skipHead, skipLeftArm, skipRightArm);
        if (activeMask == 0) {
            return true;
        }
        int maxVert = suit.maxActiveVertex(activeMask);
        if (maxVert <= 0) {
            return true;
        }
        try {
            RenderType renderType = RenderType.armorCutoutNoCull(texture);
            renderType.setupRenderState();
            ShaderInstance shader = null;
            Vector3f light0 = null;
            Vector3f light1 = null;
            boolean shaderApplied = false;
            try {
                shader = RenderSystem.getShader();
                if (shader == null) {
                    return false;
                }
                VertexFormat format = shader.getVertexFormat();
                boolean extended;
                if (format == DefaultVertexFormat.NEW_ENTITY) {
                    extended = false;
                } else if (format == expectedFormat) {
                    extended = true;
                } else {
                    return false;
                }

                ensureSharedBuffers();
                GpuSuit gpuSuit = SUITS.computeIfAbsent(suit, GpuSuit::create);
                if (!gpuSuit.ensureVao(format, extended)) {
                    return false;
                }

                int dynStride = extended ? DYNAMIC_STRIDE_IRIS : DYNAMIC_STRIDE_VANILLA;
                int uploadBytes = maxVert * dynStride;
                ByteBuffer staging = ensureStaging(uploadBytes);
                long baseAddr = MemoryUtil.memAddress(staging);
                suit.skinActiveBucketsToNative(activeMask, boneReal, boneDual, extended, baseAddr, dynStride);

                // Upload per-vertex skinned positions, normals (and tangents for Oculus) with buffer orphaning.
                int prevArrayBuf = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, sharedDynamicVbo);
                try {
                    staging.position(0).limit(uploadBytes);
                    GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, staging, GL15C.GL_STREAM_DRAW);
                } finally {
                    GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, prevArrayBuf);
                }

                // Upload constant per-suit attributes (color, overlay, light, Oculus entity IDs) with buffer orphaning.
                long materialIds = extended ? EntityQuadBufferCompat.ids() : 0L;
                updateUniformRecord(red, green, blue, alpha, packedOverlay, packedLight, materialIds);

                RenderSystem.setupShaderLights(shader);
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                Matrix4f modelView = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(poseStack.last().pose());
                Matrix3f rotInverse = new Matrix3f(poseStack.last().normal()).transpose();
                light0 = LegacyArmorModel.readUniform(shader.LIGHT0_DIRECTION);
                light1 = LegacyArmorModel.readUniform(shader.LIGHT1_DIRECTION);

                LegacyArmorModel.applyBakedShaderState(shader, modelView, rotInverse, projection, light0, light1);
                shaderApplied = true;
                BufferUploader.reset();
                GlStateManager._glBindVertexArray(gpuSuit.vao);
                try {
                    drawActiveBuckets(suit, gpuSuit.indexType, gpuSuit.indexShift, activeMask);
                } finally {
                    VertexBuffer.unbind();
                }
            } finally {
                if (shaderApplied) {
                    shader.clear();
                    LegacyArmorModel.restoreLights(shader, light0, light1);
                }
                renderType.clearRenderState();
            }
            return true;
        } catch (Throwable error) {
            disabled = true;
            clearAllOnRenderThread();
            LOGGER.warn("Articulated armor direct GPU path disabled; falling back to software emission", error);
            return false;
        }
    }

    private static void drawActiveBuckets(LegacyArmorModel.ArticulatedSuit suit,
                                          int indexType, int indexShift, int activeMask) {
        int runStart = -1;
        int runCount = 0;
        for (int b = 0; b < LegacyArmorModel.ArticulatedSuit.BUCKET_COUNT; b++) {
            if ((activeMask & (1 << b)) == 0) {
                if (runCount > 0) {
                    GL11C.glDrawElements(GL11C.GL_TRIANGLES, runCount, indexType, (long) runStart << indexShift);
                    runStart = -1;
                    runCount = 0;
                }
                continue;
            }
            int idxStart = suit.bucketIndexStart[b];
            int idxCount = suit.bucketIndexCount[b];
            if (idxCount <= 0) {
                continue;
            }
            if (runCount == 0) {
                runStart = idxStart;
                runCount = idxCount;
            } else if (runStart + runCount == idxStart) {
                runCount += idxCount;
            } else {
                GL11C.glDrawElements(GL11C.GL_TRIANGLES, runCount, indexType, (long) runStart << indexShift);
                runStart = idxStart;
                runCount = idxCount;
            }
        }
        if (runCount > 0) {
            GL11C.glDrawElements(GL11C.GL_TRIANGLES, runCount, indexType, (long) runStart << indexShift);
        }
    }

    private static void ensureSharedBuffers() {
        if (sharedDynamicVbo == 0) {
            sharedDynamicVbo = GL15C.glGenBuffers();
        }
        if (sharedUniformVbo == 0) {
            sharedUniformVbo = GL15C.glGenBuffers();
        }
    }

    private static ByteBuffer ensureStaging(int bytes) {
        if (stagingBuffer == null || stagingCapacity < bytes) {
            int nextCap = Math.max(bytes, Math.max(1 << 17, stagingCapacity * 2));
            stagingBuffer = stagingBuffer == null
                    ? MemoryUtil.memAlloc(nextCap)
                    : MemoryUtil.memRealloc(stagingBuffer, nextCap);
            stagingCapacity = nextCap;
        }
        return stagingBuffer;
    }

    private static void updateUniformRecord(float red, float green, float blue, float alpha,
                                            int packedOverlay, int packedLight, long materialIds) {
        int prevCopy = GL11C.glGetInteger(GL31C.GL_COPY_WRITE_BUFFER);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, sharedUniformVbo);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer rec = stack.malloc(UNIFORM_STRIDE);
            rec.put((byte) clamp255(red));
            rec.put((byte) clamp255(green));
            rec.put((byte) clamp255(blue));
            rec.put((byte) clamp255(alpha));
            rec.putShort((short) packedOverlay);
            rec.putShort((short) (packedOverlay >>> 16));
            rec.putShort((short) packedLight);
            rec.putShort((short) (packedLight >>> 16));
            rec.putShort((short) materialIds);
            rec.putShort((short) (materialIds >>> 16));
            rec.putShort((short) (materialIds >>> 32));
            rec.putShort((short) 0);
            rec.flip();
            GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, rec, GL15C.GL_STREAM_DRAW);
        } finally {
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, prevCopy);
        }
    }

    private static int clamp255(float v) {
        if (v <= 0.0F) return 0;
        if (v >= 1.0F) return 255;
        return Math.round(v * 255.0F);
    }

    private static final class GpuSuit {
        final int staticVbo;
        final int ebo;
        final int indexType;
        final int indexShift;
        int vao;
        VertexFormat boundFormat;

        private GpuSuit(int staticVbo, int ebo, int indexType, int indexShift) {
            this.staticVbo = staticVbo;
            this.ebo = ebo;
            this.indexType = indexType;
            this.indexShift = indexShift;
        }

        static GpuSuit create(LegacyArmorModel.ArticulatedSuit suit) {
            int staticVbo = GL15C.glGenBuffers();
            int ebo = GL15C.glGenBuffers();
            boolean useShort = suit.uniqueCount <= 65535;
            int indexType = useShort ? GL11C.GL_UNSIGNED_SHORT : GL11C.GL_UNSIGNED_INT;
            int indexShift = useShort ? 1 : 2;

            int prevArray = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
            int prevCopy = GL11C.glGetInteger(GL31C.GL_COPY_WRITE_BUFFER);
            ByteBuffer uvBuf = null;
            ByteBuffer idxBuf = null;
            try {
                // Static UV0 + mc_midTexCoord interleaved per unique vertex (16 bytes/vert).
                int uvBytes = suit.uniqueCount * STATIC_STRIDE;
                uvBuf = MemoryUtil.memAlloc(uvBytes);
                long uvAddr = MemoryUtil.memAddress(uvBuf);
                for (int i = 0; i < suit.uniqueCount; i++) {
                    long o = uvAddr + (long) i * STATIC_STRIDE;
                    int u2 = i * 2;
                    MemoryUtil.memPutFloat(o, suit.vertUv[u2]);
                    MemoryUtil.memPutFloat(o + 4, suit.vertUv[u2 + 1]);
                    MemoryUtil.memPutFloat(o + 8, suit.vertMidUv[u2]);
                    MemoryUtil.memPutFloat(o + 12, suit.vertMidUv[u2 + 1]);
                }
                uvBuf.position(0).limit(uvBytes);
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, staticVbo);
                GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, uvBuf, GL15C.GL_STATIC_DRAW);

                // Static triangle index buffer uploaded via GL_COPY_WRITE_BUFFER so no VAO's EBO is disturbed.
                int totalIndices = suit.indices.length;
                int idxBytes = totalIndices << indexShift;
                idxBuf = MemoryUtil.memAlloc(idxBytes);
                long idxAddr = MemoryUtil.memAddress(idxBuf);
                if (useShort) {
                    for (int i = 0; i < totalIndices; i++) {
                        MemoryUtil.memPutShort(idxAddr + ((long) i << 1), (short) suit.indices[i]);
                    }
                } else {
                    for (int i = 0; i < totalIndices; i++) {
                        MemoryUtil.memPutInt(idxAddr + ((long) i << 2), suit.indices[i]);
                    }
                }
                idxBuf.position(0).limit(idxBytes);
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, ebo);
                GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, idxBuf, GL15C.GL_STATIC_DRAW);

                return new GpuSuit(staticVbo, ebo, indexType, indexShift);
            } catch (Throwable error) {
                GL15C.glDeleteBuffers(staticVbo);
                GL15C.glDeleteBuffers(ebo);
                throw error;
            } finally {
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, prevArray);
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, prevCopy);
                if (uvBuf != null) MemoryUtil.memFree(uvBuf);
                if (idxBuf != null) MemoryUtil.memFree(idxBuf);
            }
        }

        boolean ensureVao(VertexFormat format, boolean extended) {
            if (vao != 0 && boundFormat == format) {
                return true;
            }
            List<String> names = format.getElementAttributeNames();
            int posLoc = names.indexOf("Position");
            int colLoc = names.indexOf("Color");
            int uv0Loc = names.indexOf("UV0");
            int uv1Loc = names.indexOf("UV1");
            int uv2Loc = names.indexOf("UV2");
            int normLoc = names.indexOf("Normal");
            int entLoc = extended ? names.indexOf("iris_Entity") : -1;
            int midLoc = extended ? names.indexOf("mc_midTexCoord") : -1;
            int tanLoc = extended ? names.indexOf("at_tangent") : -1;
            if (posLoc < 0 || colLoc < 0 || uv0Loc < 0 || uv1Loc < 0 || uv2Loc < 0 || normLoc < 0) {
                return false;
            }
            if (extended && (entLoc < 0 || midLoc < 0 || tanLoc < 0)) {
                return false;
            }
            if (vao != 0) {
                GL30C.glDeleteVertexArrays(vao);
                vao = 0;
            }
            int newVao = GL30C.glGenVertexArrays();
            int prevArray = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
            BufferUploader.reset();
            GlStateManager._glBindVertexArray(newVao);
            try {
                GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, ebo);

                // Dynamic VBO: Position (float3), Normal (byte3 normalized), optional at_tangent (byte4 unnormalized)
                int dynStride = extended ? DYNAMIC_STRIDE_IRIS : DYNAMIC_STRIDE_VANILLA;
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, sharedDynamicVbo);
                GL20C.glEnableVertexAttribArray(posLoc);
                GL20C.glVertexAttribPointer(posLoc, 3, GL11C.GL_FLOAT, false, dynStride, 0L);
                GL20C.glEnableVertexAttribArray(normLoc);
                GL20C.glVertexAttribPointer(normLoc, 3, GL11C.GL_BYTE, true, dynStride, 12L);
                if (extended) {
                    GL20C.glEnableVertexAttribArray(tanLoc);
                    // IrisVertexFormats.TANGENT_ELEMENT uses Usage.GENERIC (normalized=false; shaders divide by 127).
                    GL20C.glVertexAttribPointer(tanLoc, 4, GL11C.GL_BYTE, false, dynStride, 16L);
                }

                // Static VBO: UV0 (float2), optional mc_midTexCoord (float2)
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, staticVbo);
                GL20C.glEnableVertexAttribArray(uv0Loc);
                GL20C.glVertexAttribPointer(uv0Loc, 2, GL11C.GL_FLOAT, false, STATIC_STRIDE, 0L);
                if (extended) {
                    GL20C.glEnableVertexAttribArray(midLoc);
                    GL20C.glVertexAttribPointer(midLoc, 2, GL11C.GL_FLOAT, false, STATIC_STRIDE, 8L);
                }

                // Instanced Uniform VBO (divisor=1): Color, UV1 (overlay), UV2 (light), optional iris_Entity
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, sharedUniformVbo);
                GL20C.glEnableVertexAttribArray(colLoc);
                GL20C.glVertexAttribPointer(colLoc, 4, GL11C.GL_UNSIGNED_BYTE, true, UNIFORM_STRIDE, 0L);
                GL33C.glVertexAttribDivisor(colLoc, 1);

                GL20C.glEnableVertexAttribArray(uv1Loc);
                GL30C.glVertexAttribIPointer(uv1Loc, 2, GL11C.GL_SHORT, UNIFORM_STRIDE, 4L);
                GL33C.glVertexAttribDivisor(uv1Loc, 1);

                GL20C.glEnableVertexAttribArray(uv2Loc);
                GL30C.glVertexAttribIPointer(uv2Loc, 2, GL11C.GL_SHORT, UNIFORM_STRIDE, 8L);
                GL33C.glVertexAttribDivisor(uv2Loc, 1);

                if (extended) {
                    GL20C.glEnableVertexAttribArray(entLoc);
                    GL30C.glVertexAttribIPointer(entLoc, 3, GL11C.GL_UNSIGNED_SHORT, UNIFORM_STRIDE, 12L);
                    GL33C.glVertexAttribDivisor(entLoc, 1);
                }

                vao = newVao;
                boundFormat = format;
                return true;
            } catch (Throwable error) {
                GL30C.glDeleteVertexArrays(newVao);
                throw error;
            } finally {
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, prevArray);
                VertexBuffer.unbind();
            }
        }

        void close() {
            if (vao != 0) {
                GL30C.glDeleteVertexArrays(vao);
                vao = 0;
            }
            GL15C.glDeleteBuffers(staticVbo);
            GL15C.glDeleteBuffers(ebo);
            boundFormat = null;
        }
    }
}
