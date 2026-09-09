package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Incoming item entry point. The vanilla inventory fills the hotbar first and
 * the hand cell is the pinned first hotbar cell, so any received item would
 * instantly become the held item. This relay redirects everything it can into
 * the backpack cells before the vanilla placement runs; the hand cell stays a
 * last-resort fallback for the case when the backpack is full.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ProjectYPickupRelay {
    private ProjectYPickupRelay() {
    }

    @SubscribeEvent
    public static void onEntityItemPickup(EntityItemPickupEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || player.isSpectator()) {
            return;
        }
        ItemEntity itemEntity = event.getItem();
        ItemStack stack = itemEntity.getItem();
        if (stack.isEmpty()) {
            return;
        }

        ItemStack remainder = addBackpackFirst(player.getInventory(), stack);
        if (remainder.getCount() == stack.getCount()) {
            // The backpack cannot take the stack: let the vanilla placement
            // decide, the hand cell remains the last resort.
            return;
        }

        int taken = stack.getCount() - remainder.getCount();
        ItemStack pickedUp = stack.copy();
        pickedUp.setCount(taken);
        event.setCanceled(true);
        ForgeEventFactory.firePlayerItemPickupEvent(player, itemEntity, pickedUp);
        player.take(itemEntity, taken);
        if (remainder.isEmpty()) {
            itemEntity.discard();
        } else {
            itemEntity.setItem(remainder);
        }
        player.awardStat(Stats.ITEM_PICKED_UP.get(stack.getItem()), taken);
        player.onItemPickup(itemEntity);
    }

    /**
     * Vanilla-style stack insertion that fills the backpack cells first: tops
     * up matching backpack stacks, then matching hotbar stacks, then empty
     * backpack cells. Empty hand cells are never used, so a received item can
     * not appear in the hand through this path. Returns the part that did not
     * fit; the input stack itself is left untouched.
     */
    public static ItemStack addBackpackFirst(Inventory inventory, ItemStack stack) {
        ItemStack remainder = stack.copy();
        int handCells = Inventory.getSelectionSize();
        int totalCells = handCells + 27;
        boolean changed = false;

        if (remainder.isStackable()) {
            for (int pass = 0; pass < 2 && !remainder.isEmpty(); pass++) {
                // The backpack goes first so a received item never merges into
                // the hand cell; hotbar merges are a secondary convenience.
                int from = pass == 0 ? handCells : 0;
                int to = pass == 0 ? totalCells : handCells;
                for (int slot = from; slot < to && !remainder.isEmpty(); slot++) {
                    ItemStack existing = inventory.getItem(slot);
                    if (hasRemainingSpaceFor(existing, remainder)) {
                        int transfer = Math.min(remainder.getCount(),
                                existing.getMaxStackSize() - existing.getCount());
                        existing.grow(transfer);
                        remainder.shrink(transfer);
                        changed = true;
                    }
                }
            }
        }
        for (int slot = handCells; slot < totalCells && !remainder.isEmpty(); slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                inventory.setItem(slot, remainder.split(Math.min(
                        remainder.getMaxStackSize(), remainder.getCount())));
                changed = true;
            }
        }
        if (changed) {
            inventory.setChanged();
        }
        return remainder;
    }

    private static boolean hasRemainingSpaceFor(ItemStack existing, ItemStack incoming) {
        return !existing.isEmpty()
                && existing.getCount() < existing.getMaxStackSize()
                && (!existing.isDamageableItem()
                        || existing.getDamageValue() == incoming.getDamageValue())
                && ItemStack.isSameItemSameTags(existing, incoming);
    }
}
