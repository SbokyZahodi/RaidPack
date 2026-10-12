package com.example.examplemod.network;

import com.example.examplemod.pda.ProjectYOfferBoard;
import com.example.examplemod.pda.ProjectYReputation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Requests a current PDA board snapshot, optionally buying a reroll of untaken offers. */
public record PdaOfferBoardPacket(boolean refresh, long boardRevision, int displayedPrice) {
    public static void encode(PdaOfferBoardPacket packet, FriendlyByteBuf buffer) {
        buffer.writeBoolean(packet.refresh());
        buffer.writeLong(packet.boardRevision());
        buffer.writeVarInt(packet.displayedPrice());
    }

    public static PdaOfferBoardPacket decode(FriendlyByteBuf buffer) {
        return new PdaOfferBoardPacket(buffer.readBoolean(), buffer.readLong(), buffer.readVarInt());
    }

    public static void handle(PdaOfferBoardPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (packet.refresh()) {
                    var result = ProjectYOfferBoard.paidRefresh(player,
                            packet.boardRevision(), packet.displayedPrice());
                    ProjectYNotifications.notify(player, result.ok()
                            ? "Задания обновлены за " + packet.displayedPrice() + " ₽."
                            : result.message());
                }
                ProjectYReputation.sync(player);
            });
        }
        context.setPacketHandled(true);
    }
}
