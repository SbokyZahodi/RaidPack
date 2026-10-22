package com.example.examplemod.compat.tacz;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** The client requests a toggle; attachment, state and aim remain server-owned. */
public record ToggleWeaponFlashlightPacket() {
    public static void encode(ToggleWeaponFlashlightPacket packet, FriendlyByteBuf buffer) {}
    public static ToggleWeaponFlashlightPacket decode(FriendlyByteBuf buffer) { return new ToggleWeaponFlashlightPacket(); }
    public static void handle(ToggleWeaponFlashlightPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) context.enqueueWork(() -> WeaponFlashlight.toggle(player));
        context.setPacketHandled(true);
    }
}
