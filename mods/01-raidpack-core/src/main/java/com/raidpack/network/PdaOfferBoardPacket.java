package com.raidpack.network;

import com.raidpack.pda.ProjectYOfferBoard;
import com.raidpack.pda.ProjectYRating;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Requests a current PDA board snapshot, optionally buying a reroll of untaken offers. */
public record PdaOfferBoardPacket(boolean refresh, long boardRevision, int displayedPrice, String offerId) {
    public PdaOfferBoardPacket(boolean refresh, long boardRevision, int displayedPrice) {
        this(refresh, boardRevision, displayedPrice, "");
    }
    public static void encode(PdaOfferBoardPacket packet, FriendlyByteBuf buffer) {
        buffer.writeBoolean(packet.refresh());
        buffer.writeLong(packet.boardRevision());
        buffer.writeVarInt(packet.displayedPrice());
        buffer.writeUtf(packet.offerId(), 64);
    }

    public static PdaOfferBoardPacket decode(FriendlyByteBuf buffer) {
        return new PdaOfferBoardPacket(buffer.readBoolean(), buffer.readLong(), buffer.readVarInt(), buffer.readUtf(64));
    }

    public static void handle(PdaOfferBoardPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (packet.refresh()) {
                    var result = ProjectYOfferBoard.paidRefresh(player,
                            packet.offerId(), packet.boardRevision(), packet.displayedPrice());
                    ModNetworking.sendToPlayer(player, new PdaTaskResultPacket(result.ok() ? Component.empty() : result.message()));
                }
                ProjectYRating.sync(player);
            });
        }
        context.setPacketHandled(true);
    }
}
