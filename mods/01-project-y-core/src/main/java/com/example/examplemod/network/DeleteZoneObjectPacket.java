package com.example.examplemod.network;

import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Locale;
import java.util.function.Supplier;

/** Server-authoritative deletion request from the native editor. */
public record DeleteZoneObjectPacket(String objectKind, String id) {
    public static void encode(DeleteZoneObjectPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.objectKind(), 16);
        buffer.writeUtf(packet.id(), 32);
    }

    public static DeleteZoneObjectPacket decode(FriendlyByteBuf buffer) {
        return new DeleteZoneObjectPacket(buffer.readUtf(16), buffer.readUtf(32));
    }

    public static void handle(DeleteZoneObjectPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer sender = context.getSender();
        if (sender != null) {
            context.enqueueWork(() -> remove(packet, sender));
        }
        context.setPacketHandled(true);
    }

    private static void remove(DeleteZoneObjectPacket packet, ServerPlayer player) {
        if (!player.hasPermissions(2) || packet.id().isBlank()) {
            return;
        }

        String kind = packet.objectKind().toLowerCase(Locale.ROOT);
        String id = packet.id().toLowerCase(Locale.ROOT);
        boolean removed = switch (kind) {
            case "region" -> ZoneRegionStore.get(player.serverLevel()).remove(id);
            case "point" -> ZoneAnnotationStore.get(player.serverLevel()).removePoint(id);
            case "marker" -> ZoneAnnotationStore.get(player.serverLevel()).removeMarker(id);
            default -> false;
        };
        if (removed) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "[Project Y] " + kind + " удалён: " + id));
            ZoneRegionSync.broadcast(player.getServer());
        }
    }
}
