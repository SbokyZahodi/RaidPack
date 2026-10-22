package com.example.examplemod.hideout;

import com.example.examplemod.hideout.client.HideoutClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record DeliveryMapPacket(boolean active, String dimension, BlockPos pos) {
    public static DeliveryMapPacket empty() { return new DeliveryMapPacket(false, "", BlockPos.ZERO); }
    public static void encode(DeliveryMapPacket p, FriendlyByteBuf b) { b.writeBoolean(p.active); b.writeUtf(p.dimension, 128); b.writeBlockPos(p.pos); }
    public static DeliveryMapPacket decode(FriendlyByteBuf b) { return new DeliveryMapPacket(b.readBoolean(), b.readUtf(128), b.readBlockPos()); }
    public static void handle(DeliveryMapPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HideoutClient.delivery(p)));
        context.setPacketHandled(true);
    }
}
