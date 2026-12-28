package com.raidpack.compat.tacz;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.WeaponLoadoutSync;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Ensures Project Y guns always have a valid fire mode: automatic when available,
 * otherwise the gun's first valid mode (never leaving TaCZ's default {@link FireMode#UNKNOWN}).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class GeneratedGunMode {
    private static final String FIRE_MODE_TAG = "GunFireMode";

    private GeneratedGunMode() {
    }

    /** Chooses AUTO when supported, otherwise the first non-UNKNOWN mode in order. */
    public static FireMode selectDefault(List<FireMode> modes) {
        if (modes == null || modes.isEmpty()) return null;
        if (modes.contains(FireMode.AUTO)) return FireMode.AUTO;
        for (FireMode mode : modes) {
            if (mode != null && mode != FireMode.UNKNOWN) {
                return mode;
            }
        }
        return null;
    }

    /** True when raw NBT has no valid non-UNKNOWN fire mode stored. */
    static boolean isMissingFireModeTag(String rawMode) {
        if (rawMode == null || rawMode.isEmpty() || "UNKNOWN".equals(rawMode)) {
            return true;
        }
        try {
            return FireMode.valueOf(rawMode) == FireMode.UNKNOWN;
        } catch (IllegalArgumentException ignored) {
            return true;
        }
    }

    public static ItemStack preferAutomatic(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        if (!(stack.getItem() instanceof IGun gun)) return stack;
        FireMode resolved = resolveDefaultForStack(gun, stack);
        if (resolved != null) {
            gun.setFireMode(stack, resolved);
        }
        return stack;
    }

    /**
     * Read-only fallback called from TaCZ's {@code GunItemDataAccessor.getFireMode}.
     * Keeps any valid stored mode untouched, and resolves {@link FireMode#UNKNOWN}
     * to the gun's default mode so Lua state machines (such as SPAS-12) never see UNKNOWN.
     */
    public static FireMode resolveMissing(FireMode current, ItemStack stack) {
        if (current != null && current != FireMode.UNKNOWN) {
            return current;
        }
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof IGun gun)) {
            return FireMode.UNKNOWN;
        }
        FireMode resolved = resolveDefaultForStack(gun, stack);
        return resolved != null ? resolved : FireMode.UNKNOWN;
    }

    /**
     * Repairs a legacy gun stack whose NBT still carries missing/UNKNOWN {@code GunFireMode}.
     * Leaves stacks with any valid stored fire mode untouched.
     */
    public static boolean repairIfMissing(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof IGun gun)) return false;
        CompoundTag tag = stack.getTag();
        String raw = tag != null && tag.contains(FIRE_MODE_TAG, Tag.TAG_STRING)
                ? tag.getString(FIRE_MODE_TAG) : null;
        if (!isMissingFireModeTag(raw)) {
            return false;
        }
        FireMode resolved = resolveDefaultForStack(gun, stack);
        if (resolved == null) {
            return false;
        }
        gun.setFireMode(stack, resolved);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        repairPlayerGuns(player);
    }

    /** Repairs legacy UNKNOWN fire-mode tags across a player's loadout, backpack and inventory. */
    public static void repairPlayerGuns(ServerPlayer player) {
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        boolean loadoutChanged = false;
        for (int slot = 0; slot < loadout.getContainerSize(); slot++) {
            if (repairIfMissing(loadout.getItem(slot))) {
                loadoutChanged = true;
            }
        }
        if (loadoutChanged) {
            loadout.setChanged();
            WeaponLoadoutSync.syncPlayer(player);
        }

        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        boolean backpackChanged = false;
        for (int slot = 0; slot < backpack.getContainerSize(); slot++) {
            if (repairIfMissing(backpack.getItem(slot))) {
                backpackChanged = true;
            }
        }
        if (backpackChanged) {
            backpack.setChanged();
        }

        Inventory inv = player.getInventory();
        boolean invChanged = false;
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            if (repairIfMissing(inv.getItem(slot))) {
                invChanged = true;
            }
        }
        if (invChanged) {
            inv.setChanged();
        }
    }

    private static FireMode resolveDefaultForStack(IGun gun, ItemStack stack) {
        try {
            ResourceLocation gunId = gun.getGunId(stack);
            if (gunId == null) return null;
            var index = TimelessAPI.getCommonGunIndex(gunId).orElse(null);
            if (index == null || index.getGunData() == null) return null;
            var modes = UniqueWeapons.fireModes(index.getGunData().getFireModeSet(), stack);
            return selectDefault(modes);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
