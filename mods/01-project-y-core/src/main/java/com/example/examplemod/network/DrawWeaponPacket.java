package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.inventory.WeaponLoadoutSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Requests drawing one Project Y active slot (weapon or quick slot) into the main hand. */
public record DrawWeaponPacket(int loadoutSlot) {
    public static void encode(DrawWeaponPacket packet, FriendlyByteBuf buffer) {
        buffer.writeByte(packet.loadoutSlot);
    }

    public static DrawWeaponPacket decode(FriendlyByteBuf buffer) {
        return new DrawWeaponPacket(buffer.readUnsignedByte());
    }

    public static void handle(DrawWeaponPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                ProjectYWeaponLoadout loadout = player.containerMenu instanceof ProjectYInventoryMenu menu
                        ? menu.getWeaponLoadout()
                        : ProjectYWeaponLoadout.loadFor(player);
                loadout.drawToMainHand(player, packet.loadoutSlot);
                // The open custom menu owns the same loadout instance, so its
                // weapon cards update without waiting for reopen.
                player.containerMenu.broadcastChanges();
                if (player.containerMenu != player.inventoryMenu) {
                    // The field hand renders from the id-0 inventory menu; a
                    // container broadcast alone never updates those cells on
                    // a client that has this menu closed.
                    player.inventoryMenu.broadcastChanges();
                }
                // The field HUD tracks the loadout; push it right away so the
                // slot icons follow the draw key without a tick delay.
                WeaponLoadoutSync.syncPlayer(player);
            });
        }
        context.setPacketHandled(true);
    }
}
