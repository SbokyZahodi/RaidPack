package com.example.examplemod.network;

import com.example.examplemod.client.MapMarkerClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server-authoritative temporary world markers for the PDA and JourneyMap.
 * Every producer owns its own feed identified by {@code source}; an empty
 * marker list clears only that feed, so a boss marker and a rare-contact
 * marker can be visible at the same time.
 */
public record SyncMapMarkersPacket(String source, String dimension, List<Marker> markers) {
    private static final int MAX_MARKERS = 32;
    private static final int MAX_SOURCE_CHARS = 64;
    private static final int MAX_ID_CHARS = 64;
    private static final int MAX_KIND_CHARS = 32;
    private static final int MAX_LABEL_CHARS = 120;
    private static final int MAX_DIMENSION_CHARS = 128;

    public record Marker(String id, String kind, String label, int x, int y, int z, int radius) {
        public Marker {
            id = id == null ? "" : id;
            kind = kind == null ? "" : kind;
            label = label == null ? "" : label;
            radius = Math.max(0, Math.min(256, radius));
        }
    }

    public SyncMapMarkersPacket {
        source = source == null ? "" : source;
        dimension = dimension == null ? "" : dimension;
        markers = List.copyOf(markers == null ? List.of() : markers);
    }

    public static void encode(SyncMapMarkersPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.source(), MAX_SOURCE_CHARS);
        buffer.writeUtf(packet.dimension(), MAX_DIMENSION_CHARS);
        int count = Math.min(MAX_MARKERS, packet.markers().size());
        buffer.writeVarInt(count);
        for (int index = 0; index < count; index++) {
            Marker marker = packet.markers().get(index);
            buffer.writeUtf(marker.id(), MAX_ID_CHARS);
            buffer.writeUtf(marker.kind(), MAX_KIND_CHARS);
            buffer.writeUtf(marker.label(), MAX_LABEL_CHARS);
            buffer.writeInt(marker.x());
            buffer.writeInt(marker.y());
            buffer.writeInt(marker.z());
            buffer.writeVarInt(marker.radius());
        }
    }

    public static SyncMapMarkersPacket decode(FriendlyByteBuf buffer) {
        String source = buffer.readUtf(MAX_SOURCE_CHARS);
        String dimension = buffer.readUtf(MAX_DIMENSION_CHARS);
        int count = Math.max(0, Math.min(MAX_MARKERS, buffer.readVarInt()));
        List<Marker> markers = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            markers.add(new Marker(buffer.readUtf(MAX_ID_CHARS), buffer.readUtf(MAX_KIND_CHARS),
                    buffer.readUtf(MAX_LABEL_CHARS), buffer.readInt(), buffer.readInt(),
                    buffer.readInt(), Math.max(0, Math.min(256, buffer.readVarInt()))));
        }
        return new SyncMapMarkersPacket(source, dimension, markers);
    }

    public static void handle(SyncMapMarkersPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> MapMarkerClient.accept(packet.source(), packet.dimension(), packet.markers())));
        context.setPacketHandled(true);
    }
}
