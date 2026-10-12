package com.example.examplemod.network;

import com.example.examplemod.client.AnomalyFieldSyncClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Mirrors the server's point placements and active spawned fields to clients so they
 * can render and audition fields that are not part of the persisted region
 * store. The payload is a full snapshot; the server sends it whenever the
 * active set changes and on player login.
 */
public record AnomalyFieldSyncPacket(List<FieldData> fields) {
    private static final int MAX_FIELDS = 4096;
    private static final int MAX_TYPE_ID_LENGTH = 32;
    private static final int MAX_DIMENSION_LENGTH = 128;

    public record FieldData(String typeId, String dimensionId,
                            int minX, int minY, int minZ,
                            int maxX, int maxY, int maxZ) {
    }

    public AnomalyFieldSyncPacket {
        fields = List.copyOf(fields);
    }

    public static void encode(AnomalyFieldSyncPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(Math.min(packet.fields().size(), MAX_FIELDS));
        int count = Math.min(packet.fields().size(), MAX_FIELDS);
        for (int index = 0; index < count; index++) {
            FieldData field = packet.fields().get(index);
            buffer.writeUtf(field.typeId(), MAX_TYPE_ID_LENGTH);
            buffer.writeUtf(field.dimensionId(), MAX_DIMENSION_LENGTH);
            buffer.writeInt(field.minX());
            buffer.writeInt(field.minY());
            buffer.writeInt(field.minZ());
            buffer.writeInt(field.maxX());
            buffer.writeInt(field.maxY());
            buffer.writeInt(field.maxZ());
        }
    }

    public static AnomalyFieldSyncPacket decode(FriendlyByteBuf buffer) {
        int count = Math.min(buffer.readVarInt(), MAX_FIELDS);
        List<FieldData> fields = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            String typeId = buffer.readUtf(MAX_TYPE_ID_LENGTH);
            String dimensionId = buffer.readUtf(MAX_DIMENSION_LENGTH);
            fields.add(new FieldData(typeId, dimensionId,
                    buffer.readInt(), buffer.readInt(), buffer.readInt(),
                    buffer.readInt(), buffer.readInt(), buffer.readInt()));
        }
        return new AnomalyFieldSyncPacket(fields);
    }

    public static void handle(AnomalyFieldSyncPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> AnomalyFieldSyncClient.onSync(packet.fields())));
        context.setPacketHandled(true);
    }
}
