package com.raidpack.inventory;

import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Equipable;

import java.util.UUID;

/**
 * The dedicated active slots shown by the Project Y equipment screen: two
 * weapon slots, a dedicated hand slot (keys 1-3) and seven quick slots
 * accessed from the quick-access radial menu. Their contents are stored in
 * the player's server-side persistent data so they are not tied to arbitrary
 * hotbar indices. Every slot draws its stack into the main hand through the
 * same move semantics.
 */
public final class ProjectYWeaponLoadout implements Container {
    public static final int SLOT_COUNT = 10;
    /** The first two slots are the dedicated weapon equipment cards. */
    public static final int WEAPON_SLOT_COUNT = 2;
    public static final int PRIMARY_SLOT = 0;
    public static final int SECONDARY_SLOT = 1;
    /** Dedicated hand slot (hotkey 3): placing an item here immediately draws it. */
    public static final int HAND_SLOT = 2;
    public static final int HAND_SLOT_COUNT = 1;
    /** Numbered hotkeys 1-3 address primary, secondary and hand slots. */
    public static final int HOTKEY_SLOT_COUNT = WEAPON_SLOT_COUNT + HAND_SLOT_COUNT;
    /** Slots from this index on are quick slots for the radial menu. */
    public static final int QUICK_SLOT_START = HAND_SLOT + HAND_SLOT_COUNT;

    private static final String DATA_KEY = "project_y_weapon_loadout";
    private static final String SLOT_PREFIX = "slot_";
    private static final String ACTIVE_SLOT_KEY = "active_slot";
    private static final String ACTIVE_INVENTORY_SLOT_KEY = "active_inventory_slot";
    private static final String ACTIVE_TOKEN_KEY = "active_token";
    private static final String ACTIVE_STACK_TOKEN_KEY = "project_y_active_weapon";
    private static final String STORAGE_VERSION_KEY = "storage_version";
    private static final int STORAGE_VERSION = 6;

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
            loadout.items.set(slot, sanitizeFor(slot, buffer.readItem()));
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

    /** True for the two dedicated weapon equipment cards. */
    public static boolean isWeaponSlot(int loadoutSlot) {
        return loadoutSlot >= PRIMARY_SLOT && loadoutSlot < WEAPON_SLOT_COUNT;
    }

    /** True for the dedicated hand equipment card. */
    public static boolean isHandSlot(int loadoutSlot) {
        return loadoutSlot == HAND_SLOT;
    }

    /** True for slots bound to hotkeys 1-3 (primary, secondary, hand). */
    public static boolean isHotkeySlot(int loadoutSlot) {
        return loadoutSlot >= PRIMARY_SLOT && loadoutSlot < HOTKEY_SLOT_COUNT;
    }

    /** True for quick slots accessed through the radial wheel. */
    public static boolean isQuickSlot(int loadoutSlot) {
        return loadoutSlot >= QUICK_SLOT_START && loadoutSlot < SLOT_COUNT;
    }

    /** True when every loadout index belongs to the active-slot bar. */
    public static boolean isValidSlot(int loadoutSlot) {
        return loadoutSlot >= 0 && loadoutSlot < SLOT_COUNT;
    }

    /**
     * What a loadout slot accepts: weapon slots only take TaCZ guns, quick
     * slots take any hand-held item except weapons and armor, which belong to
     * their dedicated equipment cards.
     */
    public static boolean accepts(int loadoutSlot, ItemStack stack) {
        if (!isValidSlot(loadoutSlot) || stack.isEmpty()) {
            return false;
        }
        if (isWeaponSlot(loadoutSlot)) {
            return isTaCZWeapon(stack);
        }
        return !isTaCZWeapon(stack) && !isArmor(stack) && !ProjectYNvgStorage.isHeadDevice(stack);
    }

    /** Armor pieces: everything wearable in a humanoid armor slot. */
    public static boolean isArmor(ItemStack stack) {
        Equipable equipable = Equipable.get(stack);
        return equipable != null
                && equipable.getEquipmentSlot().getType() == EquipmentSlot.Type.ARMOR;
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
     * Transfers exactly one active-slot stack between its dedicated slot and
     * the selected Minecraft hand slot. The dedicated slot is empty while that
     * item is active, so there can never be a source copy and a hand copy at
     * the same time.
     */
    public boolean drawToMainHand(Player player, int slot) {
        boolean drawn = drawToMainHandInternal(player, slot);
        // The hand cell (Inventory.selected) can drift apart between the
        // client and the server: vanilla only pushes it lazily before its own
        // interaction packets, which DrawWeaponPacket never triggers. Without
        // this push the first key press can repair the state server-side
        // while the hand keeps rendering a neighbouring backpack cell.
        if (!player.level().isClientSide && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            serverPlayer.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(
                            serverPlayer.getInventory().selected));
        }
        return drawn;
    }

    private boolean drawToMainHandInternal(Player player, int slot) {
        Inventory inventory = player.getInventory();
        // The vanilla hotbar selection is an implementation detail: both sides
        // pin it to the first hand cell, so the drawn stack and the rendered
        // hand can never disagree about which cell is the hand.
        inventory.selected = 0;
        int selectedSlot = 0;

        // Pressing the active weapon's key again only makes sure it is in the
        // selected hand slot. It must not create another ItemStack.
        if (activeSlot == slot) {
            ItemStack active = activeStackInInventory(inventory);
            if (!active.isEmpty()) {
                int activeInventoryIndex = findActiveCell(inventory);
                if (activeInventoryIndex >= 0 && activeInventoryIndex != selectedSlot) {
                    ItemStack current = ProjectYBackpackInventory.of(inventory.player).getItem(selectedSlot);
                    if (!current.isEmpty() && !parkInInventory(inventory, current.copy())) {
                        return false;
                    }
                    ProjectYBackpackInventory.of(inventory.player).setItem(activeInventoryIndex, ItemStack.EMPTY);
                    ProjectYBackpackInventory.of(inventory.player).setItem(selectedSlot, active);
                    this.activeInventorySlot = selectedSlot;
                    setChanged();
                } else if (activeInventoryIndex >= 0
                        && activeInventoryIndex != this.activeInventorySlot) {
                    // The stack moved to another cell; repair the tracking so
                    // the HUD and the guards follow the real location.
                    this.activeInventorySlot = activeInventoryIndex;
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
        int previousActiveCell = previousActive.isEmpty() ? -1 : findActiveCell(inventory);
        ItemStack current = ProjectYBackpackInventory.of(inventory.player).getItem(selectedSlot);

        if (!previousActive.isEmpty()) {
            // Persist the exact live stack (ammo, attachments and durability)
            // before taking the next weapon out of its dedicated slot. The
            // cell is always emptied, even when it is the hand cell itself,
            // otherwise a failed draw would leave a duplicate behind.
            ProjectYBackpackInventory.of(inventory.player).setItem(previousActiveCell, ItemStack.EMPTY);
            if (previousActiveCell == selectedSlot) {
                current = ItemStack.EMPTY;
            }
            clearActiveMarker(previousActive);
            setItem(previousActiveSlot, previousActive);
            activeSlot = -1;
            activeInventorySlot = -1;
            activeToken = "";
        }

        ItemStack stored = getItem(slot);
        if (stored.isEmpty()) {
            // An empty active slot is a valid selection: the drawn item stays
            // stowed in its card (done above) and the hand is emptied, so
            // crates, doors and other world interaction work without a held
            // item. If the hand cell cannot be emptied, the previous active
            // stack is drawn back instead.
            if (!current.isEmpty()) {
                if (!parkInInventory(inventory, current.copy())) {
                    if (!previousActive.isEmpty()) {
                        returnActiveToHand(inventory, previousActiveSlot,
                                previousActive, previousActiveCell);
                    }
                    return false;
                }
                ProjectYBackpackInventory.of(inventory.player).setItem(selectedSlot, ItemStack.EMPTY);
            }
            setChanged();
            return true;
        }

        if (!current.isEmpty() && !parkInInventory(inventory, current.copy())) {
            if (!previousActive.isEmpty()) {
                returnActiveToHand(inventory, previousActiveSlot,
                        previousActive, previousActiveCell);
            }
            return false;
        }

        // Move, rather than copy, the stored stack into the player's selected
        // slot. The source dedicated slot is cleared before the hand changes.
        if (!player.level().isClientSide) {
            com.raidpack.compat.tacz.GeneratedGunMode.repairIfMissing(stored);
        }
        setItem(slot, ItemStack.EMPTY);
        markActive(stored);
        ProjectYBackpackInventory.of(inventory.player).setItem(selectedSlot, stored);
        activeSlot = slot;
        activeInventorySlot = selectedSlot;
        setChanged();
        return true;
    }

    /**
     * Stows the currently held weapon back into its dedicated loadout card so
     * a later {@link #drawToMainHand} plays a genuine empty-to-drawn transition.
     * Returns the stowed weapon slot index (0 or 1), or {@code -1} when no
     * loadout weapon was actively held.
     */
    public int stowActiveWeapon(Player player) {
        if (!isWeaponSlot(activeSlot)) {
            return -1;
        }
        Inventory inventory = player.getInventory();
        ItemStack active = activeStackInInventory(inventory);
        int activeCell = active.isEmpty() ? -1 : findActiveCell(inventory);
        if (active.isEmpty() || activeCell < 0 || !isTaCZWeapon(active) || !getItem(activeSlot).isEmpty()) {
            return -1;
        }
        int previousSlot = activeSlot;
        ProjectYBackpackInventory.of(inventory.player).setItem(activeCell, ItemStack.EMPTY);
        clearActiveMarker(active);
        setItem(previousSlot, active);
        activeSlot = -1;
        activeInventorySlot = -1;
        activeToken = "";
        setChanged();
        if (!player.level().isClientSide && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            serverPlayer.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(
                            serverPlayer.getInventory().selected));
        }
        return previousSlot;
    }

    /** Puts a just-stowed active stack back into its inventory cell. */
    private void returnActiveToHand(Inventory inventory, int previousActiveSlot,
                                    ItemStack previousActive, int previousActiveCell) {
        setItem(previousActiveSlot, ItemStack.EMPTY);
        markActive(previousActive);
        ProjectYBackpackInventory.of(inventory.player).setItem(previousActiveCell, previousActive);
        activeSlot = previousActiveSlot;
        activeInventorySlot = previousActiveCell;
        setChanged();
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
                ProjectYBackpackInventory.of(inventory.player).setItem(findActiveCell(inventory), ItemStack.EMPTY);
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
                || !accepts(slot, replacement)) {
            return ItemStack.EMPTY;
        }
        Inventory inventory = player.getInventory();
        // Resolve the old token before markActive replaces it. Looking up the
        // cell afterwards returns -1, leaving the old stack in the hand while
        // the menu returns another copy and consumes the replacement.
        int activeCell = findActiveCell(inventory);
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        ItemStack active = activeCell >= 0 ? backpack.getItem(activeCell).copy() : ItemStack.EMPTY;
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
        backpack.setItem(activeCell, liveReplacement);
        activeInventorySlot = activeCell;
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
        ItemStack sanitized = sanitizeFor(slot, stack);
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
                items.set(slot, sanitizeFor(slot, ItemStack.of(stored.getCompound(key))));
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
            if (activeInventorySlot >= 0 && activeInventorySlot < ProjectYBackpackInventory.SLOT_COUNT) {
                stored.putByte(ACTIVE_INVENTORY_SLOT_KEY, (byte) activeInventorySlot);
            }
            if (!activeToken.isEmpty()) {
                stored.putString(ACTIVE_TOKEN_KEY, activeToken);
            }
        }
        player.getPersistentData().put(DATA_KEY, stored);
    }

    private int findEmptyInventorySlot(Inventory inventory) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (slot != inventory.selected && ProjectYBackpackInventory.of(inventory.player).getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private boolean parkInInventory(Inventory inventory, ItemStack stack) {
        int emptySlot = findEmptyInventorySlot(inventory);
        if (emptySlot < 0 || !ProjectYInventoryLayout.canInsert(player, emptySlot, stack)) {
            return false;
        }
        ProjectYBackpackInventory.of(inventory.player).setItem(emptySlot, stack);
        ProjectYInventoryLayout.relocate(player, inventory.selected, emptySlot);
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
                    ProjectYBackpackInventory.of(player).setItem(duplicateSlot, ItemStack.EMPTY);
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
                    && isTaCZWeapon(ProjectYBackpackInventory.of(inventory.player).getItem(activeInventorySlot))) {
                markActive(ProjectYBackpackInventory.of(inventory.player).getItem(activeInventorySlot));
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
            for (int loadoutSlot = 0; loadoutSlot < WEAPON_SLOT_COUNT; loadoutSlot++) {
                if (!items.get(loadoutSlot).isEmpty()) {
                    continue;
                }
                for (int inventorySlot = 0; inventorySlot < ProjectYBackpackInventory.SLOT_COUNT;
                     inventorySlot++) {
                    ItemStack candidate = ProjectYBackpackInventory.of(player).getItem(inventorySlot);
                    if (!isTaCZWeapon(candidate)) {
                        continue;
                    }
                    items.set(loadoutSlot, candidate.copy());
                    ProjectYBackpackInventory.of(player).setItem(inventorySlot, ItemStack.EMPTY);
                    changed = true;
                    break;
                }
            }
        }

        // Version 6 inserted the dedicated hand slot at index 2; shift existing
        // quick-slot contents (formerly indices 2..8) up by one to 3..9 so
        // saved characters keep their quick-access gear.
        if (storageVersion >= 2 && storageVersion < 6) {
            for (int slot = SLOT_COUNT - 1; slot > HAND_SLOT; slot--) {
                items.set(slot, items.get(slot - 1));
            }
            items.set(HAND_SLOT, ItemStack.EMPTY);
            if (activeSlot >= HAND_SLOT && activeSlot < SLOT_COUNT - 1) {
                activeSlot++;
            }
            changed = true;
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
            for (int inventorySlot = 0; inventorySlot < ProjectYBackpackInventory.SLOT_COUNT;
                 inventorySlot++) {
                if (pass == 0 && inventorySlot != selected) {
                    continue;
                }
                if (pass == 1 && inventorySlot == selected) {
                    continue;
                }
                ItemStack candidate = ProjectYBackpackInventory.of(player).getItem(inventorySlot);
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
        int cell = findActiveCell(inventory);
        return cell >= 0 ? ProjectYBackpackInventory.of(inventory.player).getItem(cell).copy() : ItemStack.EMPTY;
    }

    /**
     * Locates the drawn stack by its token. The tracked cell is only a hint:
     * if the stack moved to another inventory cell (parking, guards, menu
     * clicks), the scan still finds it, so one draw can never desync from the
     * visible hand.
     */
    private int findActiveCell(Inventory inventory) {
        if (activeSlot < 0 || activeToken.isEmpty()) {
            return -1;
        }
        int size = ProjectYBackpackInventory.SLOT_COUNT;
        if (activeInventorySlot >= 0 && activeInventorySlot < size
                && hasActiveToken(ProjectYBackpackInventory.of(inventory.player).getItem(activeInventorySlot))) {
            return activeInventorySlot;
        }
        for (int cell = 0; cell < size; cell++) {
            if (hasActiveToken(ProjectYBackpackInventory.of(inventory.player).getItem(cell))) {
                return cell;
            }
        }
        return -1;
    }

    private boolean hasActiveToken(ItemStack stack) {
        return !stack.isEmpty() && stack.hasTag() && activeToken.equals(stack.getTag()
                .getString(ACTIVE_STACK_TOKEN_KEY));
    }

    private static int normalizeSlot(int slot) {
        return slot >= 0 && slot < SLOT_COUNT ? slot : -1;
    }

    private static int normalizeInventorySlot(int slot) {
        return slot >= 0 && slot < ProjectYBackpackInventory.SLOT_COUNT ? slot : -1;
    }

    private void markActive(ItemStack stack) {
        activeToken = UUID.randomUUID().toString();
        stack.getOrCreateTag().putString(ACTIVE_STACK_TOKEN_KEY, activeToken);
    }

    /** A detached component must not inherit the tracking identity of the item in the hand. */
    public static ItemStack copyWithoutActiveMarker(ItemStack stack) {
        ItemStack copy = stack.copy();
        clearActiveMarker(copy);
        return copy;
    }

    private static void clearActiveMarker(ItemStack stack) {
        if (!stack.isEmpty() && stack.hasTag()) {
            stack.getTag().remove(ACTIVE_STACK_TOKEN_KEY);
            if (stack.getTag().isEmpty()) {
                stack.setTag(null);
            }
        }
    }

    private static void clearOrphanActiveMarkers(Inventory inventory) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            clearActiveMarker(ProjectYBackpackInventory.of(inventory.player).getItem(slot));
        }
    }

    /**
     * Slot-aware storage filter. Weapon slots keep only guns; quick slots
     * keep whatever they already hold — accepts() gates new placements, so
     * items stored before a restriction change are never deleted on load.
     */
    private static ItemStack sanitizeFor(int slot, ItemStack stack) {
        if (!isValidSlot(slot) || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (isWeaponSlot(slot) && !isTaCZWeapon(stack)) {
            return ItemStack.EMPTY;
        }
        ItemStack copy = stack.copy();
        DiscoveryStashLoot.clearBonusTag(copy);
        return copy;
    }
}
