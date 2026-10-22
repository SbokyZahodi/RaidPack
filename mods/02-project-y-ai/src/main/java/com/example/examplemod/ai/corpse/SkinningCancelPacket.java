package com.example.examplemod.ai.corpse;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** A client may cancel only its own action; it cannot award loot or start a cut. */
public record SkinningCancelPacket(long start) {
    public static void encode(SkinningCancelPacket packet, FriendlyByteBuf buffer) { buffer.writeLong(packet.start); }
    public static SkinningCancelPacket decode(FriendlyByteBuf buffer) { return new SkinningCancelPacket(buffer.readLong()); }
    public static void handle(SkinningCancelPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> { if (context.getSender() != null) MutantSkinning.cancel(context.getSender(), packet.start); });
        context.setPacketHandled(true);
    }
}
