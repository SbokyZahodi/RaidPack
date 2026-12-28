package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Keeps the real hand pinned and receives items written directly by vanilla containers. */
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

        // Initialize legacy storage before checking for new direct writes.
        ProjectYBackpackInventory.of(player);
        for (int slot = 1; slot < inventory.items.size(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(inventory, stack, false);
            inventory.setItem(slot, ItemStack.EMPTY);
            if (!remainder.isEmpty()) {
                player.drop(remainder, false);
            }
        }

        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        if (loadout.getActiveInventorySlot() > ProjectYBackpackInventory.HAND_SLOT) {
            loadout.drawToMainHand(player, loadout.getActiveSlot());
        }
        ItemStack held = inventory.getSelected();
        if (com.raidpack.compat.tacz.GeneratedGunMode.repairIfMissing(held)) {
            inventory.setChanged();
        }
        if (ProjectYWeaponLoadout.isTaCZWeapon(held)
                && !loadout.isActiveWeaponAt(ProjectYBackpackInventory.HAND_SLOT)) {
            var stow = BackpackInsertion.prepareRefit(player, -1, ItemStack.EMPTY, java.util.List.of(held));
            if (stow != null) {
                stow.commit(player);
            }
        }

        // Keep the placement map fresh even while the backpack is closed.
        // Equal stacks are not consolidated on this tick: only an explicit
        // sort or a deliberate drop onto a compatible stack merges counts. An
        // open menu does this before broadcasting its slot contents and
        // placement map together.
        if (!(player.containerMenu instanceof ProjectYInventoryMenu)) {
            ProjectYInventoryLayout.loadFor(player);
        }
    }
}
