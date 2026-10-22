package com.example.examplemod.hideout;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Supplier;

/** Requests contain identifiers only. Prices, item stacks and permissions come from the server. */
public record HideoutActionPacket(UUID session, int revision, String action, String argument, List<String> cart) {
    public static void encode(HideoutActionPacket p, FriendlyByteBuf b) {
        b.writeUUID(p.session); b.writeVarInt(p.revision); b.writeUtf(p.action, 32); b.writeUtf(p.argument, 64);
        b.writeVarInt(p.cart.size()); for (String id : p.cart) b.writeUtf(id, 64);
    }
    public static HideoutActionPacket decode(FriendlyByteBuf b) {
        UUID session = b.readUUID(); int revision = b.readVarInt(); String action = b.readUtf(32), argument = b.readUtf(64);
        int count = HideoutSnapshotPacket.bounded(b.readVarInt(), 2);
        List<String> cart = new ArrayList<>(); for (int i = 0; i < count; i++) cart.add(b.readUtf(64));
        return new HideoutActionPacket(session, revision, action, argument, List.copyOf(cart));
    }
    public static void handle(HideoutActionPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get(); var player = context.getSender();
        if (player != null) context.enqueueWork(() -> HideoutSessions.action(player, p));
        context.setPacketHandled(true);
    }
}
