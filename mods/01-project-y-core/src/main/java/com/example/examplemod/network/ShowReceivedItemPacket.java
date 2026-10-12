package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-confirmed receipt: item appearance, actual count and useful context. */
public record ShowReceivedItemPacket(ItemStack stack, Component detail) {
    public static void encode(ShowReceivedItemPacket packet, FriendlyByteBuf buffer) {
        buffer.writeItem(packet.stack());
        buffer.writeComponent(packet.detail());
    }

    public static ShowReceivedItemPacket decode(FriendlyByteBuf buffer) {
        return new ShowReceivedItemPacket(buffer.readItem(), buffer.readComponent());
    }

    public static void handle(ShowReceivedItemPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> TaskNotificationClient.showReceivedItem(packet.stack(), packet.detail())));
        context.setPacketHandled(true);
    }
}
