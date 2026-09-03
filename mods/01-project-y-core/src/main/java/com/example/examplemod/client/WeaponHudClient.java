package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.SyncWeaponLoadoutPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side mirror of the two dedicated Project Y weapon slots for the
 * field HUD. The authoritative state lives server-side; this holder only
 * replays the last {@link SyncWeaponLoadoutPacket}.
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
                && ProjectYWeaponLoadout.isTaCZWeapon(player.getInventory().getItem(inventorySlot));
    }

    public static boolean hasWeapon(int slot, Player player) {
        return slot >= 0 && slot < STORED.length && !displayedWeapon(slot, player).isEmpty();
    }

    /**
     * The drawn weapon lives in the player's hand rather than in its loadout
     * slot, so the HUD reads it from the vanilla-synced player inventory.
     */
    public static ItemStack displayedWeapon(int slot, Player player) {
        ItemStack stored = STORED[slot];
        if (!stored.isEmpty()) {
            return stored;
        }
        if (slot == activeSlot && activeInventorySlot >= 0) {
            ItemStack active = player.getInventory().getItem(activeInventorySlot);
            if (ProjectYWeaponLoadout.isTaCZWeapon(active)) {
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
