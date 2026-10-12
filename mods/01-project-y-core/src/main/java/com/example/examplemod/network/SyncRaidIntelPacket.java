package com.example.examplemod.network;

import com.example.examplemod.client.RaidIntelClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Only the disclosed search area travels to the client, never the actual cache position. */
public record SyncRaidIntelPacket(String session, String dimension, int x, int z,
                                 int radius, boolean found) {
    public static SyncRaidIntelPacket empty() {
        return new SyncRaidIntelPacket("", "", 0, 0, 0, false);
    }

    public static void encode(SyncRaidIntelPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.session(), 36);
        buffer.writeUtf(packet.dimension(), 128);
        buffer.writeInt(packet.x());
        buffer.writeInt(packet.z());
        buffer.writeVarInt(packet.radius());
        buffer.writeBoolean(packet.found());
    }

    public static SyncRaidIntelPacket decode(FriendlyByteBuf buffer) {
        return new SyncRaidIntelPacket(buffer.readUtf(36), buffer.readUtf(128),
                buffer.readInt(), buffer.readInt(), Math.min(40, Math.max(0, buffer.readVarInt())),
                buffer.readBoolean());
    }

    public static void handle(SyncRaidIntelPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RaidIntelClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
