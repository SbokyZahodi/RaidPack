package com.example.examplemod.network;

import com.example.examplemod.client.RaidHudClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server snapshot for the compact raid panel in the field HUD. */
public record SyncRaidHudPacket(boolean active, String result, int remainingSeconds,
                                String channelExit, int channelRemainingSeconds) {
    public static void encode(SyncRaidHudPacket packet, FriendlyByteBuf buffer) {
        buffer.writeBoolean(packet.active());
        buffer.writeUtf(packet.result(), 96);
        buffer.writeVarInt(Math.max(0, packet.remainingSeconds()));
        buffer.writeUtf(packet.channelExit(), 32);
        buffer.writeVarInt(Math.max(0, packet.channelRemainingSeconds()));
    }

    public static SyncRaidHudPacket decode(FriendlyByteBuf buffer) {
        return new SyncRaidHudPacket(
                buffer.readBoolean(),
                buffer.readUtf(96),
                Math.max(0, buffer.readVarInt()),
                buffer.readUtf(32),
                Math.max(0, buffer.readVarInt()));
    }

    public static void handle(SyncRaidHudPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> RaidHudClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
