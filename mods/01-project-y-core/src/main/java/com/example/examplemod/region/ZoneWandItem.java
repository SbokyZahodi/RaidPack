package com.example.examplemod.region;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenZoneEditorPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Marker item; click behavior is handled by {@link ZoneSelectionEvents}. */
public final class ZoneWandItem extends Item {
    public ZoneWandItem() {
        super(new Item.Properties().stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player.isShiftKeyDown() && !level.isClientSide() && player instanceof ServerPlayer serverPlayer
                && player.hasPermissions(2)) {
            ModNetworking.sendToPlayer(serverPlayer, new OpenZoneEditorPacket());
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }
}
