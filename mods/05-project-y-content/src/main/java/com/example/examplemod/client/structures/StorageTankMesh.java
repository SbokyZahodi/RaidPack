package com.example.examplemod.client.structures;

import com.example.examplemod.compat.render.EntityQuadBufferCompat;
import com.example.examplemod.compat.render.EntityQuadPacket;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** The authored quad order and smooth normals are retained for both ordinary
 * and shader rendering. There is one shared mesh, not one copy per tank. */
final class StorageTankMesh {
    private final float[] raw;
    private final EntityQuadPacket packet;

    StorageTankMesh(JsonArray faces) {
        raw = new float[Math.multiplyExact(faces.size(), 32)];
        float[] bind = new float[raw.length];
        for (int f = 0; f < faces.size(); f++) {
            JsonArray face = faces.get(f).getAsJsonArray();
            if (face.size() != 4) throw new IllegalArgumentException("Storage tank face must have four vertices");
            for (int v = 0; v < 4; v++) {
                JsonArray vertex = face.get(v).getAsJsonArray();
                if (vertex.size() != 8) throw new IllegalArgumentException("Storage tank vertex layout changed");
                int o = f * 32 + v * 8;
                for (int i = 0; i < 8; i++) raw[o + i] = vertex.get(i).getAsFloat();
                bind[o] = raw[o]; bind[o + 1] = raw[o + 1]; bind[o + 2] = raw[o + 2];
                bind[o + 3] = raw[o + 5]; bind[o + 4] = raw[o + 6]; bind[o + 5] = raw[o + 7];
                bind[o + 6] = raw[o + 3]; bind[o + 7] = raw[o + 4];
            }
        }
        packet = new EntityQuadPacket(bind);
    }

    void render(PoseStack.Pose pose, VertexConsumer out, int light) {
        var builder = EntityQuadBufferCompat.builder(out);
        int stride = EntityQuadBufferCompat.stride(builder);
        if (stride != 0) {
            long ids = stride == EntityQuadPacket.IRIS_STRIDE ? EntityQuadBufferCompat.ids() : 0;
            if (EntityQuadBufferCompat.stride(builder) == stride) {
                ByteBuffer vertices = packet.pack(pose.pose(), pose.normal(), light, OverlayTexture.NO_OVERLAY,
                        stride == EntityQuadPacket.IRIS_STRIDE, ids);
                builder.putBulkData(vertices); vertices.rewind();
                return;
            }
        }
        // Preserve custom consumers/unknown layouts, including outline wrappers.
        for (int o = 0; o < raw.length; o += 8)
            out.vertex(pose.pose(), raw[o], raw[o + 1], raw[o + 2]).color(255, 255, 255, 255).uv(raw[o + 3], raw[o + 4])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(), raw[o + 5], raw[o + 6], raw[o + 7]).endVertex();
    }

    EntityQuadPacket packet() { return packet; }
}
