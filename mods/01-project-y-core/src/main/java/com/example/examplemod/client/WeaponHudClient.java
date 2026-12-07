package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.SyncWeaponLoadoutPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side mirror of the Project Y active slots (weapons plus quick
 * slots) for the field HUD. The authoritative state lives server-side; this
 * holder only replays the last {@link SyncWeaponLoadoutPacket}.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class WeaponHudClient {
    private static final ItemStack[] STORED = new ItemStack[ProjectYWeaponLoadout.SLOT_COUNT];
    private static int activeSlot = -1;
    private static int activeInventorySlot = -1;

    static {
        for (int slot = 0; slot < STORED.length; slot++) {
            STORED[slot] = ItemStack.EMPTY;
        }
    }

    private WeaponHudClient() {
    }

    public static void acceptSync(SyncWeaponLoadoutPacket packet) {
        for (int slot = 0; slot < STORED.length; slot++) {
            STORED[slot] = packet.storedStack(slot);
        }
        activeSlot = packet.activeSlot();
        activeInventorySlot = packet.activeInventorySlot();
    }

    public static boolean isActive(int slot) {
        return slot == activeSlot;
    }

    public static int getActiveSlot() {
        return activeSlot;
    }

    public static boolean isActiveWeaponAt(int inventorySlot, Player player) {
        return activeSlot >= 0
                && activeInventorySlot == inventorySlot
                && !ProjectYBackpackInventory.of(player).getItem(inventorySlot).isEmpty();
    }

    public static boolean hasItem(int slot, Player player) {
        return slot >= 0 && slot < STORED.length && !displayedItem(slot, player).isEmpty();
    }

    /**
     * The drawn item lives in the player's hand rather than in its loadout
     * slot, so the HUD reads it from the vanilla-synced player inventory.
     */
    public static ItemStack displayedItem(int slot, Player player) {
        ItemStack stored = STORED[slot];
        if (!stored.isEmpty()) {
            return stored;
        }
        if (slot == activeSlot && activeInventorySlot >= 0) {
            ItemStack active = ProjectYBackpackInventory.of(player).getItem(activeInventorySlot);
            if (!active.isEmpty()) {
                return active;
            }
        }
        return ItemStack.EMPTY;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        for (int slot = 0; slot < STORED.length; slot++) {
            STORED[slot] = ItemStack.EMPTY;
        }
        activeSlot = -1;
        activeInventorySlot = -1;
    }
}
