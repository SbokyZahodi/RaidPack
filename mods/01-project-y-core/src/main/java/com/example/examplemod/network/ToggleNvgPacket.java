package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYNvgSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to toggle the equipped NVG device on the authoritative server. */
public record ToggleNvgPacket() {
    public static void encode(ToggleNvgPacket packet, FriendlyByteBuf buffer) {
    }

    public static ToggleNvgPacket decode(FriendlyByteBuf buffer) {
        return new ToggleNvgPacket();
    }

    public static void handle(ToggleNvgPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> ProjectYNvgSync.toggle(player));
        }
        context.setPacketHandled(true);
    }
}
