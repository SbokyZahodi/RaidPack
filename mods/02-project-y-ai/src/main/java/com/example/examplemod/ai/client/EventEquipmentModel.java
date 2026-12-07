package com.example.examplemod.ai.client;

import com.example.examplemod.compat.render.EntityQuadBufferCompat;
import com.example.examplemod.compat.render.EntityQuadPacket;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Authored geometry and face colours, shared by all installations of a model. */
final class EventEquipmentModel {
    private final float[] raw;
    private final EntityQuadPacket packet;

    EventEquipmentModel(JsonArray faces) {
        int count = 0;
        for (var entry : faces) count = Math.addExact(count, entry.getAsJsonObject().getAsJsonArray("v").size());
        raw = new float[Math.multiplyExact(count, 11)];
        float[] bind = new float[Math.multiplyExact(count, 8)];
        int[] colors = new int[count];
        int corner = 0;
        for (var entry : faces) {
            var face = entry.getAsJsonObject();
            JsonArray color = face.getAsJsonArray("color");
            int r = color.get(0).getAsInt(), g = color.get(1).getAsInt(), b = color.get(2).getAsInt();
            int rgba = (r & 255) | (g & 255) << 8 | (b & 255) << 16 | 0xFF000000;
            if (ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) rgba = Integer.reverseBytes(rgba);
            for (var value : face.getAsJsonArray("v")) {
                JsonArray v = value.getAsJsonArray();
                int o = corner * 11, p = corner * 8;
                for (int i = 0; i < 8; i++) raw[o + i] = v.get(i).getAsFloat();
                raw[o + 8] = r; raw[o + 9] = g; raw[o + 10] = b;
                bind[p] = raw[o]; bind[p + 1] = raw[o + 1]; bind[p + 2] = raw[o + 2];
                bind[p + 3] = raw[o + 5]; bind[p + 4] = raw[o + 6]; bind[p + 5] = raw[o + 7];
                bind[p + 6] = raw[o + 3]; bind[p + 7] = raw[o + 4];
                colors[corner++] = rgba;
            }
        }
        packet = count % 4 == 0 ? new EntityQuadPacket(bind, colors) : null;
    }

    void render(PoseStack.Pose pose, VertexConsumer out, int light) {
        var builder = EntityQuadBufferCompat.builder(out);
        int stride = EntityQuadBufferCompat.stride(builder);
        if (packet != null && stride != 0) {
            long ids = stride == EntityQuadPacket.IRIS_STRIDE ? EntityQuadBufferCompat.ids() : 0;
            if (EntityQuadBufferCompat.stride(builder) == stride) {
                ByteBuffer vertices = packet.pack(pose.pose(), pose.normal(), light, OverlayTexture.NO_OVERLAY,
                        stride == EntityQuadPacket.IRIS_STRIDE, ids);
                builder.putBulkData(vertices);
                vertices.rewind();
                return;
            }
        }
        // Keep outline/tint wrappers and unfamiliar consumers in control of every vertex.
        for (int o = 0; o < raw.length; o += 11)
            out.vertex(pose.pose(), raw[o], raw[o + 1], raw[o + 2])
                    .color((int) raw[o + 8], (int) raw[o + 9], (int) raw[o + 10], 255)
                    .uv(raw[o + 3], raw[o + 4]).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(pose.normal(), raw[o + 5], raw[o + 6], raw[o + 7]).endVertex();
    }

    EntityQuadPacket packet() { return packet; }
}
