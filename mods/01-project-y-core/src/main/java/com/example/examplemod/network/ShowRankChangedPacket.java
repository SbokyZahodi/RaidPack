package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import com.example.examplemod.pda.RatingProgression;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One server-authoritative rank crossing: the client only renders the card. */
public record ShowRankChangedPacket(RatingProgression.Rank rank, int rating, boolean promoted) {
    public static void encode(ShowRankChangedPacket packet, FriendlyByteBuf buffer) {
        buffer.writeEnum(packet.rank());
        buffer.writeVarInt(packet.rating());
        buffer.writeBoolean(packet.promoted());
    }

    public static ShowRankChangedPacket decode(FriendlyByteBuf buffer) {
        return new ShowRankChangedPacket(buffer.readEnum(RatingProgression.Rank.class),
                buffer.readVarInt(), buffer.readBoolean());
    }

    public static void handle(ShowRankChangedPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showRankChanged(
                        packet.rank(), packet.rating(), packet.promoted())));
        context.setPacketHandled(true);
    }
}
