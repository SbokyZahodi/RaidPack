package com.example.examplemod.ai.ambient;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** Only presentation travels over the wire; weapon inventory always stays intact. */
public record NpcActivityPacket(UUID entity, int activity, long since) {
    public static void encode(NpcActivityPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.entity); buffer.writeByte(packet.activity); buffer.writeLong(packet.since);
    }
    public static NpcActivityPacket decode(FriendlyByteBuf buffer) {
        return new NpcActivityPacket(buffer.readUUID(), buffer.readUnsignedByte(), buffer.readLong());
    }
    public static void handle(NpcActivityPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.example.examplemod.ai.compat.tacznpcs.client.NpcActivityClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
