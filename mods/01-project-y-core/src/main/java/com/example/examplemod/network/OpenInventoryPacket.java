package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYNvgStorage;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;

import java.util.function.Supplier;

/** Client request to open the inventory on the authoritative server. */
public record OpenInventoryPacket() {
    public static void encode(OpenInventoryPacket packet, FriendlyByteBuf buffer) {
    }

    public static OpenInventoryPacket decode(FriendlyByteBuf buffer) {
        return new OpenInventoryPacket();
    }

    public static void handle(OpenInventoryPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                int roubles = ProjectYCurrency.getRoubles(player);
                var layout = ProjectYInventoryLayout.loadFor(player);
                var armor = ProjectYArmorStorage.loadFor(player);
                var nvg = ProjectYNvgStorage.loadFor(player);
                var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
                MenuProvider provider = new net.minecraft.world.SimpleMenuProvider(
                        (containerId, inventory, menuPlayer) -> ProjectYInventoryMenu.server(
                                containerId, inventory, roubles, layout, armor, weaponLoadout),
                        Component.translatable("screen.examplemod.inventory"));
                NetworkHooks.openScreen(player, provider, buffer -> {
                    buffer.writeVarInt(roubles);
                    ProjectYInventoryLayout.write(layout, buffer);
                    ProjectYArmorStorage.write(armor, buffer);
                    ProjectYNvgStorage.write(nvg, buffer);
                    ProjectYWeaponLoadout.write(weaponLoadout, buffer);
                    buffer.writeBoolean(false);
                });
            });
        }
        context.setPacketHandled(true);
    }
}
