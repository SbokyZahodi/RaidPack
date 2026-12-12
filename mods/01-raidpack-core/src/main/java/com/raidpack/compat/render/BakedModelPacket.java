package com.raidpack.compat.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.ExampleMod;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles static high-poly BakedModels (such as Forge OBJ detectors and event cases)
 * into reusable {@link EntityQuadPacket}s so Oculus/Embeddium avoid per-quad
 * BakedModelEncoder + NormalHelper.computeTangent overhead every frame.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BakedModelPacket {
    private static final Direction[] SIDES = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN, null
    };
    private static final Compiled UNSUPPORTED = new Compiled(null, List.of());
    private static final Map<BakedModel, Compiled> CACHE = new IdentityHashMap<>();

    private record Compiled(EntityQuadPacket packet, List<BakedQuad> emissive) { }

    private BakedModelPacket() { }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> CACHE.clear());
    }

    /**
     * Attempts to render a static baked item model through a cached bulk packet.
     * Returns false when the model requires vanilla ItemRenderer handling (glint,
     * tinting, custom renderer, animated sprites, multi-pass or unfamiliar consumer).
     */
    public static boolean render(BakedModel model, ItemStack stack, ItemDisplayContext context, boolean leftHand,
                                 PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (model == null || model.isCustomRenderer() || stack.hasFoil()) {
            return false;
        }
        pose.pushPose();
        try {
            BakedModel active = model.applyTransform(context, pose, leftHand);
            if (active == null || active.isCustomRenderer()) {
                return false;
            }
            List<BakedModel> passes = active.getRenderPasses(stack, true);
            if (passes.size() != 1) {
                return false;
            }
            BakedModel pass = passes.get(0);
            List<RenderType> renderTypes = pass.getRenderTypes(stack, true);
            if (renderTypes.size() != 1) {
                return false;
            }
            Compiled compiled = CACHE.computeIfAbsent(pass, BakedModelPacket::compile);
            if (compiled == UNSUPPORTED || compiled.packet == null) {
                return false;
            }
            VertexConsumer consumer = buffers.getBuffer(renderTypes.get(0));
            BufferBuilder builder = EntityQuadBufferCompat.builder(consumer);
            int stride = EntityQuadBufferCompat.stride(builder);
            if (stride == 0) {
                return false;
            }
            long ids = stride == EntityQuadPacket.IRIS_STRIDE ? EntityQuadBufferCompat.ids() : 0;
            if (EntityQuadBufferCompat.stride(builder) != stride) {
                return false;
            }
            pose.translate(-0.5F, -0.5F, -0.5F);
            PoseStack.Pose entry = pose.last();
            ByteBuffer vertices = compiled.packet.pack(entry.pose(), entry.normal(), light, overlay,
                    stride == EntityQuadPacket.IRIS_STRIDE, ids);
            builder.putBulkData(vertices);
            vertices.rewind();
            if (!compiled.emissive.isEmpty()) {
                for (BakedQuad quad : compiled.emissive) {
                    consumer.putBulkData(entry, quad, 1.0F, 1.0F, 1.0F, light, overlay);
                }
            }
            return true;
        } finally {
            pose.popPose();
        }
    }

    private static Compiled compile(BakedModel model) {
        RandomSource random = RandomSource.create(42L);
        List<BakedQuad> bulkQuads = new ArrayList<>();
        List<BakedQuad> emissiveQuads = new ArrayList<>();
        for (Direction side : SIDES) {
            random.setSeed(42L);
            List<BakedQuad> quads = model.getQuads(null, side, random);
            for (BakedQuad quad : quads) {
                if (quad.isTinted()) {
                    return UNSUPPORTED;
                }
                if (quad.getSprite() != null
                        && quad.getSprite().contents().getUniqueFrames().limit(2).count() > 1) {
                    return UNSUPPORTED;
                }
                int[] data = quad.getVertices();
                if (data.length != 32) {
                    return UNSUPPORTED;
                }
                boolean hasBakedLight = data[6] != 0 || data[14] != 0 || data[22] != 0 || data[30] != 0;
                if (hasBakedLight) {
                    emissiveQuads.add(quad);
                } else {
                    bulkQuads.add(quad);
                }
            }
        }
        if (bulkQuads.isEmpty()) {
            return UNSUPPORTED;
        }
        int vertexCount = bulkQuads.size() * 4;
        float[] bind = new float[vertexCount * 8];
        int[] colors = new int[vertexCount];
        boolean hasNonWhiteColor = false;
        int vIdx = 0;
        for (BakedQuad quad : bulkQuads) {
            int[] data = quad.getVertices();
            var dirNormal = quad.getDirection().getNormal();
            for (int c = 0; c < 4; c++) {
                int src = c * 8;
                int dst = vIdx * 8;
                bind[dst] = Float.intBitsToFloat(data[src]);
                bind[dst + 1] = Float.intBitsToFloat(data[src + 1]);
                bind[dst + 2] = Float.intBitsToFloat(data[src + 2]);
                int rgba = data[src + 3];
                colors[vIdx] = rgba;
                if (rgba != -1) {
                    hasNonWhiteColor = true;
                }
                bind[dst + 6] = Float.intBitsToFloat(data[src + 4]);
                bind[dst + 7] = Float.intBitsToFloat(data[src + 5]);
                int packedNormal = data[src + 7];
                if (packedNormal != 0) {
                    bind[dst + 3] = ((byte) (packedNormal & 0xFF)) / 127.0F;
                    bind[dst + 4] = ((byte) ((packedNormal >> 8) & 0xFF)) / 127.0F;
                    bind[dst + 5] = ((byte) ((packedNormal >> 16) & 0xFF)) / 127.0F;
                } else {
                    bind[dst + 3] = dirNormal.getX();
                    bind[dst + 4] = dirNormal.getY();
                    bind[dst + 5] = dirNormal.getZ();
                }
                vIdx++;
            }
        }
        EntityQuadPacket packet = new EntityQuadPacket(bind, hasNonWhiteColor ? colors : null);
        return new Compiled(packet, emissiveQuads.isEmpty() ? List.of() : List.copyOf(emissiveQuads));
    }
}
