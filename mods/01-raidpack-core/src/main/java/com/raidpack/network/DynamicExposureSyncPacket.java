package com.raidpack.network;

import com.raidpack.client.AnomalyFieldSyncClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Mirrors server-owned dynamic contamination footprints (dynamic anomaly
 * clusters and floating radiation pockets) to clients so dosimeter/detector
 * proximity warnings and contamination HUD overlays stay authoritative without
 * writing temporary zones into the saved map region store.
 */
public record DynamicExposureSyncPacket(List<Entry> entries) {
    private static final int MAX_ENTRIES = 512;
    private static final int MAX_ID_LENGTH = 32;
    private static final int MAX_DIMENSION_LENGTH = 128;

    public record Entry(String infectionId, String anomalyId, String dimensionId,
                        int centerX, int centerZ, int radius, int minY, int maxY, int tierOrdinal) {
        public Entry(String infectionId, String anomalyId, String dimensionId,
                     int centerX, int centerZ, int radius, int tierOrdinal) {
            this(infectionId, anomalyId, dimensionId, centerX, centerZ, radius,
                    Integer.MIN_VALUE, Integer.MAX_VALUE, tierOrdinal);
        }

        public Entry {
            infectionId = infectionId == null ? "" : infectionId;
            anomalyId = anomalyId == null ? "" : anomalyId;
            dimensionId = dimensionId == null ? "" : dimensionId;
            radius = Math.max(1, radius);
            if (minY > maxY) {
                int swap = minY;
                minY = maxY;
                maxY = swap;
            }
            tierOrdinal = Math.max(0, tierOrdinal);
        }
    }

    public DynamicExposureSyncPacket {
        entries = List.copyOf(entries);
    }

    public static void encode(DynamicExposureSyncPacket packet, FriendlyByteBuf buffer) {
        int count = Math.min(packet.entries().size(), MAX_ENTRIES);
        buffer.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Entry entry = packet.entries().get(i);
            buffer.writeUtf(entry.infectionId(), MAX_ID_LENGTH);
            buffer.writeUtf(entry.anomalyId(), MAX_ID_LENGTH);
            buffer.writeUtf(entry.dimensionId(), MAX_DIMENSION_LENGTH);
            buffer.writeInt(entry.centerX());
            buffer.writeInt(entry.centerZ());
            buffer.writeVarInt(entry.radius());
            buffer.writeInt(entry.minY());
            buffer.writeInt(entry.maxY());
            buffer.writeVarInt(entry.tierOrdinal());
        }
    }

    public static DynamicExposureSyncPacket decode(FriendlyByteBuf buffer) {
        int count = Math.min(Math.max(0, buffer.readVarInt()), MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String infectionId = buffer.readUtf(MAX_ID_LENGTH);
            String anomalyId = buffer.readUtf(MAX_ID_LENGTH);
            String dimensionId = buffer.readUtf(MAX_DIMENSION_LENGTH);
            int centerX = buffer.readInt();
            int centerZ = buffer.readInt();
            int radius = buffer.readVarInt();
            int minY = buffer.readInt();
            int maxY = buffer.readInt();
            int tierOrdinal = buffer.readVarInt();
            entries.add(new Entry(infectionId, anomalyId, dimensionId, centerX, centerZ, radius, minY, maxY, tierOrdinal));
        }
        return new DynamicExposureSyncPacket(entries);
    }

    public static void handle(DynamicExposureSyncPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> AnomalyFieldSyncClient.onDynamicExposureSync(packet.entries())));
        context.setPacketHandled(true);
    }
}
