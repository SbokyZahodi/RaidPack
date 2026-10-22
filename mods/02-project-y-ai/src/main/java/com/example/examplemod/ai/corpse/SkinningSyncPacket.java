package com.example.examplemod.ai.corpse;

import com.example.examplemod.ai.corpse.client.SkinningClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

public record SkinningSyncPacket(UUID player, long start, boolean cancel) {
    public static void encode(SkinningSyncPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.player); buffer.writeLong(packet.start); buffer.writeBoolean(packet.cancel);
    }
    public static SkinningSyncPacket decode(FriendlyByteBuf buffer) {
        return new SkinningSyncPacket(buffer.readUUID(), buffer.readLong(), buffer.readBoolean());
    }
    public static void handle(SkinningSyncPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> SkinningClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
