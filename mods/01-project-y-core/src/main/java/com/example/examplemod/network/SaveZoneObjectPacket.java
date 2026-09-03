package com.example.examplemod.network;

import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZonePoint;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Server-authoritative upsert for an object created by the native editor. */
public record SaveZoneObjectPacket(String objectKind, String id, String type, String label,
                                   String dimensionId, BlockPos first, BlockPos second, int radius,
                                   List<BlockPos> polygon) {
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int MAX_LABEL_LENGTH = 96;
    private static final int MAX_POLYGON_POINTS = 256;

    public static void encode(SaveZoneObjectPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.objectKind(), 16);
        buffer.writeUtf(packet.id(), 32);
        buffer.writeUtf(packet.type(), 32);
        buffer.writeUtf(packet.label() == null ? "" : packet.label(), MAX_LABEL_LENGTH);
        buffer.writeUtf(packet.dimensionId(), 128);
        writePosition(buffer, packet.first());
        writePosition(buffer, packet.second());
        buffer.writeVarInt(packet.radius());
        List<BlockPos> polygon = packet.polygon() == null ? List.of() : packet.polygon();
        buffer.writeVarInt(Math.min(polygon.size(), MAX_POLYGON_POINTS));
        int index = 0;
        for (BlockPos point : polygon) {
            if (index++ >= MAX_POLYGON_POINTS) {
                break;
            }
            writePosition(buffer, point);
        }
    }

    public static SaveZoneObjectPacket decode(FriendlyByteBuf buffer) {
        return new SaveZoneObjectPacket(
                buffer.readUtf(16),
                buffer.readUtf(32),
                buffer.readUtf(32),
                buffer.readUtf(MAX_LABEL_LENGTH),
                buffer.readUtf(128),
                readPosition(buffer),
                readPosition(buffer),
                buffer.readVarInt(),
                readPolygon(buffer));
    }

    public static void handle(SaveZoneObjectPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer sender = context.getSender();
        if (sender != null) {
            context.enqueueWork(() -> save(packet, sender));
        }
        context.setPacketHandled(true);
    }

    private static void save(SaveZoneObjectPacket packet, ServerPlayer player) {
        if (!player.hasPermissions(2)
                || packet.first() == null
                || packet.second() == null
                || !TOKEN_PATTERN.matcher(packet.id()).matches()
                || !TOKEN_PATTERN.matcher(packet.type()).matches()) {
            return;
        }

        String dimensionId = player.serverLevel().dimension().location().toString();
        if (!dimensionId.equals(packet.dimensionId())) {
            return;
        }

        String kind = packet.objectKind().toLowerCase(Locale.ROOT);
        String id = packet.id().toLowerCase(Locale.ROOT);
        String type = packet.type().toLowerCase(Locale.ROOT);
        String label = packet.label() == null ? "" : packet.label().trim();
        if (label.length() > MAX_LABEL_LENGTH) {
            return;
        }
        List<BlockPos> requestedPolygon = packet.polygon() == null ? List.of() : packet.polygon();
        if ("region".equals(kind)
                && !requestedPolygon.isEmpty()
                && (requestedPolygon.size() < 3 || requestedPolygon.size() > MAX_POLYGON_POINTS
                || requestedPolygon.stream().anyMatch(java.util.Objects::isNull))) {
            return;
        }

        ZoneRegionStore regions = ZoneRegionStore.get(player.serverLevel());
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(player.serverLevel());
        switch (kind) {
            case "region" -> {
                List<BlockPos> polygon = requestedPolygon;
                if (polygon.size() >= 3) {
                    regions.put(ZoneRegion.polygon(id, type, dimensionId, polygon));
                } else {
                    regions.put(new ZoneRegion(id, type, dimensionId, packet.first(), packet.second()));
                }
            }
            case "point" -> annotations.put(new ZonePoint(
                    id, type, dimensionId, packet.first(), Math.min(64, Math.max(0, packet.radius()))));
            case "marker" -> annotations.put(new ZoneMarker(
                    id, type, label.isEmpty() ? id : label, dimensionId, packet.first()));
            default -> {
                return;
            }
        }

        player.sendSystemMessage(Component.literal(
                "[Project Y] " + kind + " сохранён: " + id));
        ZoneRegionSync.broadcast(player.getServer());
    }

    private static void writePosition(FriendlyByteBuf buffer, BlockPos position) {
        buffer.writeBlockPos(position);
    }

    private static BlockPos readPosition(FriendlyByteBuf buffer) {
        return buffer.readBlockPos();
    }

    private static List<BlockPos> readPolygon(FriendlyByteBuf buffer) {
        int count = Math.max(0, Math.min(buffer.readVarInt(), MAX_POLYGON_POINTS));
        List<BlockPos> polygon = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            polygon.add(readPosition(buffer));
        }
        return polygon;
    }
}
