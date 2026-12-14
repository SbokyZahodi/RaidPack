package com.raidpack.network;

import com.raidpack.client.AnomalyReactionClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server signal notifying nearby clients that a player entered or was struck by an anomaly,
 * synchronizing third-person, first-person, and on-model VFX reactions across local and remote players.
 */
public record AnomalyReactionPacket(int entityId, String typeId, byte phaseCode) {
    private static final int MAX_TYPE_ID_LENGTH = 32;

    public static void encode(AnomalyReactionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId());
        buffer.writeUtf(packet.typeId(), MAX_TYPE_ID_LENGTH);
        buffer.writeByte(packet.phaseCode());
    }

    public static AnomalyReactionPacket decode(FriendlyByteBuf buffer) {
        return new AnomalyReactionPacket(
                buffer.readVarInt(),
                buffer.readUtf(MAX_TYPE_ID_LENGTH),
                buffer.readByte());
    }

    public static void handle(AnomalyReactionPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> AnomalyReactionClient.onReaction(
                        packet.entityId(), packet.typeId(), packet.phaseCode())));
        context.setPacketHandled(true);
    }
}
