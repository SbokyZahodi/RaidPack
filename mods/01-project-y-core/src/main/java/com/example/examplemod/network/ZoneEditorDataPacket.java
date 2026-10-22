package com.example.examplemod.network;

import com.example.examplemod.client.ZoneEditorClient;
import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZonePoint;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.fml.DistExecutor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** Server-to-client snapshot used to populate the editor's existing-zone list. */
public record ZoneEditorDataPacket(List<ZoneRegion> regions, List<ZonePoint> points, List<ZoneMarker> markers) {
    private static final int MAX_REGIONS = 4096;
    private static final int MAX_CHUNKS_PER_REGION = 65536;
    private static final int MAX_POLYGON_POINTS = 256;
    private static final int MAX_POINTS = 4096;
    private static final int MAX_MARKERS = 4096;

    public static ZoneEditorDataPacket from(ZoneRegionStore regionStore, ZoneAnnotationStore annotationStore) {
        return new ZoneEditorDataPacket(
                List.copyOf(regionStore.all()),
                List.copyOf(annotationStore.allPoints()),
                List.copyOf(annotationStore.allMarkers()));
    }

    public static void encode(ZoneEditorDataPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(Math.min(packet.regions.size(), MAX_REGIONS));
        int written = 0;
        for (ZoneRegion region : packet.regions) {
            if (written++ >= MAX_REGIONS) {
                break;
            }
            buffer.writeUtf(region.id(), 32);
            buffer.writeUtf(region.type(), ZoneRegion.MAX_TYPE_LENGTH);
            buffer.writeUtf(region.dimensionId(), 128);
            buffer.writeUtf(region.shape().id(), 16);
            writePosition(buffer, region.min());
            writePosition(buffer, region.max());
            buffer.writeVarInt(Math.min(region.chunks().size(), MAX_CHUNKS_PER_REGION));
            int chunkIndex = 0;
            for (long chunk : region.chunks()) {
                if (chunkIndex++ >= MAX_CHUNKS_PER_REGION) {
                    break;
                }
                buffer.writeLong(chunk);
            }
            buffer.writeVarInt(Math.min(region.polygon().size(), MAX_POLYGON_POINTS));
            int polygonIndex = 0;
            for (BlockPos point : region.polygon()) {
                if (polygonIndex++ >= MAX_POLYGON_POINTS) {
                    break;
                }
                writePosition(buffer, point);
            }
        }

        buffer.writeVarInt(Math.min(packet.points.size(), MAX_POINTS));
        int pointIndex = 0;
        for (ZonePoint point : packet.points) {
            if (pointIndex++ >= MAX_POINTS) {
                break;
            }
            buffer.writeUtf(point.id(), 32);
            buffer.writeUtf(point.type(), ZoneRegion.MAX_TYPE_LENGTH);
            buffer.writeUtf(point.dimensionId(), 128);
            writePosition(buffer, point.position());
            buffer.writeVarInt(point.radius());
        }

        buffer.writeVarInt(Math.min(packet.markers.size(), MAX_MARKERS));
        int markerIndex = 0;
        for (ZoneMarker marker : packet.markers) {
            if (markerIndex++ >= MAX_MARKERS) {
                break;
            }
            buffer.writeUtf(marker.id(), 32);
            buffer.writeUtf(marker.type(), ZoneRegion.MAX_TYPE_LENGTH);
            buffer.writeUtf(marker.label(), 96);
            buffer.writeUtf(marker.dimensionId(), 128);
            writePosition(buffer, marker.position());
        }
    }

    public static ZoneEditorDataPacket decode(FriendlyByteBuf buffer) {
        int regionCount = Math.max(0, Math.min(buffer.readVarInt(), MAX_REGIONS));
        List<ZoneRegion> regions = new ArrayList<>(regionCount);
        for (int index = 0; index < regionCount; index++) {
            String id = buffer.readUtf(32);
            String type = buffer.readUtf(ZoneRegion.MAX_TYPE_LENGTH);
            String dimensionId = buffer.readUtf(128);
            ZoneRegion.Shape shape = ZoneRegion.Shape.fromId(buffer.readUtf(16));
            BlockPos min = readPosition(buffer);
            BlockPos max = readPosition(buffer);
            int chunkCount = Math.max(0, Math.min(buffer.readVarInt(), MAX_CHUNKS_PER_REGION));
            Set<Long> chunks = new HashSet<>(chunkCount);
            for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                chunks.add(buffer.readLong());
            }
            int polygonCount = Math.max(0, Math.min(buffer.readVarInt(), MAX_POLYGON_POINTS));
            List<BlockPos> polygon = new ArrayList<>(polygonCount);
            for (int pointIndex = 0; pointIndex < polygonCount; pointIndex++) {
                polygon.add(readPosition(buffer));
            }
            try {
                regions.add(new ZoneRegion(id, type, dimensionId, min, max, shape, chunks, polygon));
            } catch (RuntimeException ignored) {
                // Ignore malformed entries in a snapshot rather than breaking the screen.
            }
        }

        int pointCount = Math.max(0, Math.min(buffer.readVarInt(), MAX_POINTS));
        List<ZonePoint> points = new ArrayList<>(pointCount);
        for (int index = 0; index < pointCount; index++) {
            try {
                points.add(new ZonePoint(
                        buffer.readUtf(32),
                        buffer.readUtf(ZoneRegion.MAX_TYPE_LENGTH),
                        buffer.readUtf(128),
                        readPosition(buffer),
                        buffer.readVarInt()));
            } catch (RuntimeException ignored) {
                // A malformed item is ignored, but the packet remains bounded.
            }
        }

        int markerCount = Math.max(0, Math.min(buffer.readVarInt(), MAX_MARKERS));
        List<ZoneMarker> markers = new ArrayList<>(markerCount);
        for (int index = 0; index < markerCount; index++) {
            try {
                markers.add(new ZoneMarker(
                        buffer.readUtf(32),
                        buffer.readUtf(ZoneRegion.MAX_TYPE_LENGTH),
                        buffer.readUtf(96),
                        buffer.readUtf(128),
                        readPosition(buffer)));
            } catch (RuntimeException ignored) {
                // A malformed item is ignored, but the packet remains bounded.
            }
        }
        return new ZoneEditorDataPacket(regions, points, markers);
    }

    public static void handle(ZoneEditorDataPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ZoneEditorClient.receive(
                        packet.regions(), packet.points(), packet.markers())));
        context.setPacketHandled(true);
    }

    private static void writePosition(FriendlyByteBuf buffer, BlockPos position) {
        buffer.writeInt(position.getX());
        buffer.writeInt(position.getY());
        buffer.writeInt(position.getZ());
    }

    private static BlockPos readPosition(FriendlyByteBuf buffer) {
        return new BlockPos(buffer.readInt(), buffer.readInt(), buffer.readInt());
    }
}
