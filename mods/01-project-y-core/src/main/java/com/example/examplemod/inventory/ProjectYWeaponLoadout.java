package com.example.examplemod.inventory;

import com.tacz.guns.api.item.IGun;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * The two dedicated weapon slots shown by the Project Y equipment screen.
 * Their contents are stored in the player's server-side persistent data so
 * they are not tied to arbitrary hotbar indices.
 */
public final class ProjectYWeaponLoadout implements Container {
    public static final int SLOT_COUNT = 2;
    public static final int PRIMARY_SLOT = 0;
    public static final int SECONDARY_SLOT = 1;

    private static final String DATA_KEY = "project_y_weapon_loadout";
    private static final String SLOT_PREFIX = "slot_";
    private static final String ACTIVE_SLOT_KEY = "active_slot";
    private static final String ACTIVE_INVENTORY_SLOT_KEY = "active_inventory_slot";
    private static final String ACTIVE_TOKEN_KEY = "active_token";
    private static final String ACTIVE_STACK_TOKEN_KEY = "project_y_active_weapon";
    private static final String STORAGE_VERSION_KEY = "storage_version";
    private static final int STORAGE_VERSION = 4;

    private final Player player;
    private final NonNullList<ItemStack> items = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY);
    private final boolean persistent;
    private int activeSlot = -1;
    private int activeInventorySlot = -1;
    private String activeToken = "";

    private ProjectYWeaponLoadout(Player player, boolean persistent) {
        this.player = player;
        this.persistent = persistent;
        if (persistent) {
            load();
        }
    }

    public static ProjectYWeaponLoadout loadFor(Player player) {
        ProjectYWeaponLoadout loadout = new ProjectYWeaponLoadout(player, true);
        if (!player.level().isClientSide) {
            loadout.upgradeStorage();
        }
        return loadout;
    }

    public static ProjectYWeaponLoadout read(Player player, FriendlyByteBuf buffer) {
        ProjectYWeaponLoadout loadout = new ProjectYWeaponLoadout(player, false);
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            loadout.items.set(slot, sanitize(buffer.readItem()));
        }
        loadout.activeSlot = normalizeSlot(buffer.readByte());
        return loadout;
    }

    public static void write(ProjectYWeaponLoadout loadout, FriendlyByteBuf buffer) {
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            buffer.writeItem(loadout.getItem(slot));
        }
        buffer.writeByte(loadout.activeSlot);
    }

    public static boolean isTaCZWeapon(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof IGun;
    }

    public int getActiveSlot() {
        return activeSlot;
    }

    public int getActiveInventorySlot() {
        return activeInventorySlot;
    }

    /**
     * Returns whether the exact inventory cell contains the weapon currently
     * drawn from this loadout. Ordinary TaCZ guns in the hotbar are not
     * allowed to become the player's held item.
     */
    public boolean isActiveWeaponAt(int inventorySlot) {
        return activeInventorySlot == inventorySlot
                && !activeStackInInventory(player.getInventory()).isEmpty();
    }

    /** Applies the server-sent active slot to the client-only menu copy. */
    public void setActiveSlotClient(int slot) {
        activeSlot = normalizeSlot(slot);
    }

    /** Applies the server-sent physical inventory slot to the client menu copy. */
    public void setActiveInventorySlotClient(int slot) {
        activeInventorySlot = normalizeInventorySlot(slot);
    }

    /**
     * Transfers exactly one weapon stack between a dedicated slot and the
     * selected Minecraft hand slot. The dedicated slot is empty while that
     * weapon is active, so there can never be a source copy and a hand copy at
     * the same time.
     */
    public boolean drawToMainHand(Player player, int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return false;
        }

        Inventory inventory = player.getInventory();
        int selectedSlot = inventory.selected;

        // Pressing the active weapon's key again only makes sure it is in the
        // selected hand slot. It must not create another ItemStack.
        if (activeSlot == slot) {
            ItemStack active = activeStackInInventory(inventory);
            if (!active.isEmpty()) {
                int activeInventoryIndex = this.activeInventorySlot;
                if (activeInventoryIndex != selectedSlot) {
                    ItemStack current = inventory.getItem(selectedSlot);
                    if (!current.isEmpty() && !parkInInventory(inventory, current.copy())) {
                        return false;
                    }
                    inventory.setItem(activeInventoryIndex, ItemStack.EMPTY);
                    inventory.setItem(selectedSlot, active);
                    this.activeInventorySlot = selectedSlot;
                    setChanged();
                }
                return true;
            }

            // The active stack was removed externally. Clear stale state so
            // the next key press cannot treat an unrelated item as a weapon.
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
            clearOrphanActiveMarkers(inventory);
            setChanged();
        }

        int previousActiveSlot = activeSlot;
        ItemStack previousActive = activeStackInInventory(inventory);
        int previousActiveInventorySlot = activeInventorySlot;
        ItemStack current = inventory.getItem(selectedSlot);

        if (!previousActive.isEmpty()) {
            // Persist the exact live stack (ammo, attachments and durability)
            // before taking the next weapon out of its dedicated slot.
            if (previousActiveInventorySlot == selectedSlot) {
                current = ItemStack.EMPTY;
            } else {
                inventory.setItem(previousActiveInventorySlot, ItemStack.EMPTY);
            }
            clearActiveMarker(previousActive);
            setItem(previousActiveSlot, previousActive);
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
        }

        ItemStack stored = getItem(slot);
        if (stored.isEmpty()) {
            if (!previousActive.isEmpty()) {
                setItem(previousActiveSlot, ItemStack.EMPTY);
                markActive(previousActive);
                inventory.setItem(previousActiveInventorySlot, previousActive);
                activeSlot = previousActiveSlot;
                activeInventorySlot = previousActiveInventorySlot;
                setChanged();
            }
            return false;
        }

        if (!current.isEmpty() && !parkInInventory(inventory, current.copy())) {
            if (!previousActive.isEmpty()) {
                setItem(previousActiveSlot, ItemStack.EMPTY);
                markActive(previousActive);
                inventory.setItem(previousActiveInventorySlot, previousActive);
                activeSlot = previousActiveSlot;
                activeInventorySlot = previousActiveInventorySlot;
                setChanged();
            }
            return false;
        }

        // Move, rather than copy, the stored stack into the player's selected
        // slot. The source dedicated slot is cleared before the hand changes.
        setItem(slot, ItemStack.EMPTY);
        markActive(stored);
        inventory.setItem(selectedSlot, stored);
        activeSlot = slot;
        activeInventorySlot = selectedSlot;
        setChanged();
        return true;
    }

    /** Removes the one active weapon for the custom menu's cursor. */
    public ItemStack takeForMenu(Player player, int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return ItemStack.EMPTY;
        }
        if (activeSlot == slot) {
            Inventory inventory = player.getInventory();
            ItemStack active = activeStackInInventory(inventory);
            if (!active.isEmpty()) {
                inventory.setItem(activeInventorySlot, ItemStack.EMPTY);
                clearActiveMarker(active);
            }
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
            clearOrphanActiveMarkers(inventory);
            setChanged();
            return active;
        }
        return removeItemNoUpdate(slot);
    }

    /**
     * Replaces the weapon represented by an active equipment card. The live
     * stack is addressed only by its tracked inventory slot; an unrelated gun
     * in the currently selected hotbar cell must never be treated as active.
     */
    public ItemStack swapActiveForMenu(Player player, int slot, ItemStack replacement) {
        if (slot < 0 || slot >= SLOT_COUNT || activeSlot != slot
                || !isTaCZWeapon(replacement)) {
            return ItemStack.EMPTY;
        }
        Inventory inventory = player.getInventory();
        ItemStack active = activeStackInInventory(inventory);
        if (active.isEmpty()) {
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
            clearOrphanActiveMarkers(inventory);
            setChanged();
            return ItemStack.EMPTY;
        }
        clearActiveMarker(active);
        ItemStack liveReplacement = replacement.copy();
        markActive(liveReplacement);
        inventory.setItem(activeInventorySlot, liveReplacement);
        setChanged();
        return active;
    }

    @Override
    public int getContainerSize() {
        return SLOT_COUNT;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < SLOT_COUNT ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < 0 || slot >= SLOT_COUNT || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack current = items.get(slot);
        if (current.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = current.split(amount);
        if (items.get(slot).isEmpty() && activeSlot == slot) {
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
        }
        setChanged();
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = items.get(slot);
        items.set(slot, ItemStack.EMPTY);
        if (activeSlot == slot) {
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
        }
        setChanged();
        return removed;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return;
        }
        ItemStack sanitized = sanitize(stack);
        items.set(slot, sanitized);
        if (activeSlot == slot && sanitized.isEmpty()) {
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
        }
        setChanged();
    }

    @Override
    public void setChanged() {
        if (persistent && !player.level().isClientSide) {
            save();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return this.player == player;
    }

    @Override
    public void clearContent() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            items.set(slot, ItemStack.EMPTY);
        }
        clearOrphanActiveMarkers(player.getInventory());
        activeSlot = -1;
        activeInventorySlot = -1;
        activeToken = "";
        setChanged();
    }

    private void load() {
        CompoundTag stored = player.getPersistentData().getCompound(DATA_KEY);
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            String key = SLOT_PREFIX + slot;
            if (stored.contains(key, Tag.TAG_COMPOUND)) {
                items.set(slot, sanitize(ItemStack.of(stored.getCompound(key))));
            }
        }
        activeSlot = stored.contains(ACTIVE_SLOT_KEY, Tag.TAG_BYTE)
                ? normalizeSlot(stored.getByte(ACTIVE_SLOT_KEY)) : -1;
        activeInventorySlot = stored.contains(ACTIVE_INVENTORY_SLOT_KEY, Tag.TAG_BYTE)
                ? normalizeInventorySlot(stored.getByte(ACTIVE_INVENTORY_SLOT_KEY)) : -1;
        activeToken = stored.contains(ACTIVE_TOKEN_KEY, Tag.TAG_STRING)
                ? stored.getString(ACTIVE_TOKEN_KEY) : "";
    }

    private void save() {
        CompoundTag stored = new CompoundTag();
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ItemStack stack = items.get(slot);
            if (!stack.isEmpty()) {
                stored.put(SLOT_PREFIX + slot, stack.save(new CompoundTag()));
            }
        }
        stored.putInt(STORAGE_VERSION_KEY, STORAGE_VERSION);
        if (activeSlot >= 0 && activeSlot < SLOT_COUNT) {
            stored.putByte(ACTIVE_SLOT_KEY, (byte) activeSlot);
            if (activeInventorySlot >= 0 && activeInventorySlot < Inventory.getSelectionSize() + 27) {
                stored.putByte(ACTIVE_INVENTORY_SLOT_KEY, (byte) activeInventorySlot);
            }
            if (!activeToken.isEmpty()) {
                stored.putString(ACTIVE_TOKEN_KEY, activeToken);
            }
        }
        player.getPersistentData().put(DATA_KEY, stored);
    }

    private int findEmptyInventorySlot(Inventory inventory) {
        for (int slot = 0; slot < Inventory.getSelectionSize() + 27; slot++) {
            if (slot != inventory.selected && inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private boolean parkInInventory(Inventory inventory, ItemStack stack) {
        int emptySlot = findEmptyInventorySlot(inventory);
        if (emptySlot < 0) {
            return false;
        }
        inventory.setItem(emptySlot, stack);
        return true;
    }

    /** Performs legacy conversion once; ordinary backpack guns stay ordinary. */
    private void upgradeStorage() {
        CompoundTag stored = player.getPersistentData().getCompound(DATA_KEY);
        int storageVersion = stored.getInt(STORAGE_VERSION_KEY);
        boolean changed = false;

        // Version 1 kept a source in the loadout and another copy in the
        // selected hotbar slot. Remove only one matching legacy copy per
        // dedicated weapon, then let version 2 use move semantics from now on.
        if (storageVersion < 2) {
            for (int loadoutSlot = 0; loadoutSlot < SLOT_COUNT; loadoutSlot++) {
                ItemStack storedWeapon = items.get(loadoutSlot);
                if (storedWeapon.isEmpty()) {
                    continue;
                }
                int duplicateSlot = findMatchingInventoryWeapon(storedWeapon);
                if (duplicateSlot >= 0) {
                    player.getInventory().setItem(duplicateSlot, ItemStack.EMPTY);
                    changed = true;
                }
            }
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
            changed = true;
        } else if (activeSlot >= 0) {
            Inventory inventory = player.getInventory();
            if (storageVersion < 4 && activeToken.isEmpty()
                    && activeInventorySlot >= 0
                    && isTaCZWeapon(inventory.getItem(activeInventorySlot))) {
                markActive(inventory.getItem(activeInventorySlot));
                changed = true;
            } else if (activeStackInInventory(inventory).isEmpty()) {
                activeSlot = -1;
                activeInventorySlot = -1;
                activeToken = "";
                clearOrphanActiveMarkers(inventory);
                changed = true;
            }
        }

        // Only installations predating dedicated loadout storage get the
        // one-time import. From version 2 onward, moving a gun to the backpack
        // is an explicit unequip and must never refill an empty weapon slot.
        if (storageVersion < 2) {
            for (int loadoutSlot = 0; loadoutSlot < SLOT_COUNT; loadoutSlot++) {
                if (!items.get(loadoutSlot).isEmpty()) {
                    continue;
                }
                for (int inventorySlot = 0; inventorySlot < Inventory.getSelectionSize() + 27;
                     inventorySlot++) {
                    ItemStack candidate = player.getInventory().getItem(inventorySlot);
                    if (!isTaCZWeapon(candidate)) {
                        continue;
                    }
                    items.set(loadoutSlot, candidate.copy());
                    player.getInventory().setItem(inventorySlot, ItemStack.EMPTY);
                    changed = true;
                    break;
                }
            }
        }
        if (storageVersion < STORAGE_VERSION) {
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    private int findMatchingInventoryWeapon(ItemStack storedWeapon) {
        int selected = player.getInventory().selected;
        for (int pass = 0; pass < 2; pass++) {
            for (int inventorySlot = 0; inventorySlot < Inventory.getSelectionSize() + 27;
                 inventorySlot++) {
                if (pass == 0 && inventorySlot != selected) {
                    continue;
                }
                if (pass == 1 && inventorySlot == selected) {
                    continue;
                }
                ItemStack candidate = player.getInventory().getItem(inventorySlot);
                if (isTaCZWeapon(candidate)
                        && (ItemStack.isSameItemSameTags(storedWeapon, candidate)
                        || ItemStack.isSameItem(storedWeapon, candidate))) {
                    return inventorySlot;
                }
            }
        }
        return -1;
    }

    private ItemStack activeStackInInventory(Inventory inventory) {
        if (activeSlot < 0) {
            return ItemStack.EMPTY;
        }
        if (activeInventorySlot >= 0
                && activeInventorySlot < Inventory.getSelectionSize() + 27) {
            ItemStack candidate = inventory.getItem(activeInventorySlot);
            if (isTaCZWeapon(candidate) && !activeToken.isEmpty()
                    && activeToken.equals(candidate.getOrCreateTag().getString(ACTIVE_STACK_TOKEN_KEY))) {
                return candidate.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    private static int normalizeSlot(int slot) {
        return slot >= 0 && slot < SLOT_COUNT ? slot : -1;
    }

    private static int normalizeInventorySlot(int slot) {
        return slot >= 0 && slot < Inventory.getSelectionSize() + 27 ? slot : -1;
    }

    private void markActive(ItemStack stack) {
        activeToken = UUID.randomUUID().toString();
        stack.getOrCreateTag().putString(ACTIVE_STACK_TOKEN_KEY, activeToken);
    }

    private static void clearActiveMarker(ItemStack stack) {
        if (!stack.isEmpty() && stack.hasTag()) {
            stack.getTag().remove(ACTIVE_STACK_TOKEN_KEY);
        }
    }

    private static void clearOrphanActiveMarkers(Inventory inventory) {
        for (int slot = 0; slot < Inventory.getSelectionSize() + 27; slot++) {
            clearActiveMarker(inventory.getItem(slot));
        }
    }

    private static ItemStack sanitize(ItemStack stack) {
        return isTaCZWeapon(stack) ? stack.copy() : ItemStack.EMPTY;
    }
}
