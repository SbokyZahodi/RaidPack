package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Keeps ordinary TaCZ guns from being drawn through vanilla hotbar paths. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ProjectYHotbarGuard {
    private ProjectYHotbarGuard() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide
                || !(event.player instanceof ServerPlayer player)) {
            return;
        }

        Inventory inventory = player.getInventory();

        // The hand cell is pinned: with the vanilla hotbar hidden the
        // selection is only an implementation detail, and any drift between
        // the client's and the server's selection renders the wrong cell as
        // the hand. Keep both sides on the first hand cell.
        if (inventory.selected != 0) {
            inventory.selected = 0;
            player.connection.send(new ClientboundSetCarriedItemPacket(0));
        }

        ProjectYWeaponLoadout loadout = null;

        // Move every non-active TaCZ weapon out of the nine vanilla hand
        // cells. The custom equipment cards remain the only weapon source.
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!ProjectYWeaponLoadout.isTaCZWeapon(stack)) {
                continue;
            }
            if (loadout == null) {
                loadout = ProjectYWeaponLoadout.loadFor(player);
            }
            if (loadout.isActiveWeaponAt(slot)) {
                continue;
            }

            int backpackSlot = findEmptyBackpackSlot(inventory);
            if (backpackSlot < 0) {
                continue;
            }
            ProjectYBackpackInventory.of(player).setItem(backpackSlot, stack);
            inventory.setItem(slot, ItemStack.EMPTY);
            ProjectYInventoryLayout.relocate(player, slot, backpackSlot);
            ProjectYBackpackInventory.of(player).setChanged();
        }

        // Keep the placement map fresh even while the backpack is closed.
        // Equal stacks are not consolidated on this tick: only an explicit
        // sort or a deliberate drop onto a compatible stack merges counts. An
        // open menu does this before broadcasting its slot contents and
        // placement map together.
        if (!(player.containerMenu instanceof ProjectYInventoryMenu)) {
            ProjectYInventoryLayout.loadFor(player);
        }

        int selected = inventory.selected;
        ItemStack selectedStack = inventory.getItem(selected);
        if (!ProjectYWeaponLoadout.isTaCZWeapon(selectedStack)) {
            return;
        }
        if (loadout == null) {
            loadout = ProjectYWeaponLoadout.loadFor(player);
        }
        if (loadout.isActiveWeaponAt(selected)) {
            return;
        }

        int safeSlot = findSafeHotbarSlot(inventory);
        if (safeSlot >= 0 && safeSlot != selected) {
            inventory.selected = safeSlot;
            player.connection.send(new ClientboundSetCarriedItemPacket(safeSlot));
        }
    }

    private static int findEmptyBackpackSlot(Inventory inventory) {
        for (int slot = Inventory.getSelectionSize(); slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (ProjectYBackpackInventory.of(inventory.player).getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private static int findSafeHotbarSlot(Inventory inventory) {
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (!ProjectYWeaponLoadout.isTaCZWeapon(inventory.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }
}
