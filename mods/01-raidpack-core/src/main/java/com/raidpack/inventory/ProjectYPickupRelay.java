package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.content.discovery.DiscoveryStashLoot;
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
 * the backpack cells before vanilla placement runs; the reserved hand cell is
 * never used to accept overflow from a full backpack.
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
            // The hand is reserved for equipment, not a hidden 51st cell.
            event.setCanceled(true);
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
     *
     * <p>The received stack belongs to the running raid and is marked as such:
     * a raid that is lost takes it away again. The mark counts units, so loot
     * still merges into the player's own supplies of the same kind: only the
     * looted units are marked and a lost raid takes back exactly those, never
     * the gear the player brought into the field.</p>
     */
    public static ItemStack addBackpackFirst(Inventory inventory, ItemStack stack) {
        return addBackpackFirst(inventory, stack, true);
    }

    /**
     * Same insertion without the raid mark.
     *
     * <p>Used for a stack that the player already owns and only puts back into
     * the gear, for example the cursor stack of a closed inventory screen: it
     * was never loot of the running raid and must not become one.</p>
     */
    public static ItemStack addBackpackFirst(Inventory inventory, ItemStack stack, boolean raidLoot) {
        ItemStack remainder = stack.copy();
        DiscoveryStashLoot.clearBonusTag(remainder);
        if (raidLoot) {
            RaidLootTracker.mark(inventory.player, remainder);
        }
        int handCells = Inventory.getSelectionSize();
        int totalCells = ProjectYBackpackInventory.SLOT_COUNT;
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(inventory.player);
        boolean changed = false;

        if (remainder.isStackable()) {
            for (int pass = 0; pass < 2 && !remainder.isEmpty(); pass++) {
                // The backpack goes first so a received item never merges into
                // the hand cell; hotbar merges are a secondary convenience.
                int from = pass == 0 ? handCells : 0;
                int to = pass == 0 ? totalCells : handCells;
                for (int slot = from; slot < to && !remainder.isEmpty(); slot++) {
                    ItemStack existing = backpack.getItem(slot);
                    if (slot != inventory.selected && hasRemainingSpaceFor(existing, remainder)) {
                        int transfer = Math.min(remainder.getCount(),
                                existing.getMaxStackSize() - existing.getCount());
                        RaidLootTracker.mergeInto(existing, remainder, transfer);
                        existing.grow(transfer);
                        remainder.shrink(transfer);
                        changed = true;
                    }
                }
            }
        }
        for (int step = 0; step < totalCells && !remainder.isEmpty(); step++) {
            int slot = (step + handCells) % totalCells;
            if (slot == inventory.selected) continue;
            if (backpack.getItem(slot).isEmpty()
                    && ProjectYInventoryLayout.canInsert(inventory.player, slot, remainder)) {
                backpack.setItem(slot, RaidLootTracker.split(remainder, Math.min(
                        remainder.getMaxStackSize(), remainder.getCount())));
                changed = true;
            }
        }
        if (changed) {
            backpack.setChanged();
        }
        return remainder;
    }

    private static boolean hasRemainingSpaceFor(ItemStack existing, ItemStack incoming) {
        return !existing.isEmpty()
                && existing.getCount() < existing.getMaxStackSize()
                && (!existing.isDamageableItem()
                        || existing.getDamageValue() == incoming.getDamageValue())
                && RaidLootTracker.compatible(existing, incoming);
    }
}
