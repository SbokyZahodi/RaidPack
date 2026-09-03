package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/**
 * Server-authoritative menu facade over the player's current inventory.
 * The client screen is free to pack these slots into a STALKER-like grid.
 */
public final class ProjectYInventoryMenu extends AbstractContainerMenu {
    public static final int PLAYER_SLOT_COUNT = 36;
    /** The single Project Y armor card, backed by the vanilla chest slot. */
    public static final int ARMOR_SLOT = PLAYER_SLOT_COUNT;
    public static final int ARMOR_SLOT_START = ARMOR_SLOT;
    public static final int ARMOR_SLOT_END = ARMOR_SLOT + 1;
    public static final int PRIMARY_WEAPON_SLOT = ARMOR_SLOT_END;
    public static final int SECONDARY_WEAPON_SLOT = PRIMARY_WEAPON_SLOT + 1;
    public static final int MENU_SLOT_COUNT = SECONDARY_WEAPON_SLOT + 1;
    public static final int LOOT_SLOT_START = MENU_SLOT_COUNT;
    private static final int MAX_LOOT_SLOTS = 54;

    private final Inventory playerInventory;
    private final ProjectYWeaponLoadout weaponLoadout;
    private final int roubles;
    private final Container lootContainer;
    private final BlockPos lootPosition;
    private final Component lootTitle;
    private Map<Integer, ProjectYInventoryLayout.Placement> layout;

    public ProjectYInventoryMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, ProjectYCurrency.getRoubles(playerInventory.player),
                ProjectYInventoryLayout.loadFor(playerInventory.player),
                ProjectYWeaponLoadout.loadFor(playerInventory.player), LootData.none());
    }

    public ProjectYInventoryMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, data.readVarInt(), ProjectYInventoryLayout.read(data),
                ProjectYWeaponLoadout.read(playerInventory.player, data), readLootData(data));
    }

    private ProjectYInventoryMenu(int containerId, Inventory playerInventory, int roubles,
                                  Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                  ProjectYWeaponLoadout weaponLoadout, LootData lootData) {
        super(ExampleMod.INVENTORY_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.weaponLoadout = weaponLoadout;
        this.roubles = Math.max(0, roubles);
        this.lootContainer = lootData.container();
        this.lootPosition = lootData.position();
        this.lootTitle = lootData.title();
        this.layout = Map.copyOf(layout);

        // Positions are intentionally neutral. ProjectYInventoryScreen owns
        // the responsive layout and maps clicks back to these menu slot ids.
        for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
            addSlot(new Slot(playerInventory, slot, 0, 0));
        }
        // Project Y intentionally exposes one armor card. It is a chest slot
        // because the custom armor items are chestplate equipment, while the
        // other vanilla armor compartments stay outside this UI.
        addSlot(new EquipmentInventorySlot(playerInventory, EquipmentSlot.CHEST));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.PRIMARY_SLOT));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.SECONDARY_SLOT));
        if (lootContainer != null) {
            for (int slot = 0; slot < lootContainer.getContainerSize(); slot++) {
                addSlot(new Slot(lootContainer, slot, 0, 0));
            }
        }
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return weaponLoadout.getActiveSlot() + 1;
            }

            @Override
            public void set(int value) {
                weaponLoadout.setActiveSlotClient(value - 1);
            }
        });
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return weaponLoadout.getActiveInventorySlot() + 1;
            }

            @Override
            public void set(int value) {
                weaponLoadout.setActiveInventorySlotClient(value - 1);
            }
        });
    }

    public static ProjectYInventoryMenu server(int containerId, Inventory playerInventory,
                                                int roubles,
                                                Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                ProjectYWeaponLoadout weaponLoadout) {
        return new ProjectYInventoryMenu(containerId, playerInventory, roubles, layout,
                weaponLoadout, LootData.none());
    }

    public static ProjectYInventoryMenu serverLoot(int containerId, Inventory playerInventory,
                                                    int roubles,
                                                    Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                    ProjectYWeaponLoadout weaponLoadout,
                                                    Container lootContainer, BlockPos lootPosition,
                                                    Component lootTitle) {
        int slotCount = Math.max(0, Math.min(MAX_LOOT_SLOTS, lootContainer.getContainerSize()));
        if (slotCount != lootContainer.getContainerSize()) {
            throw new IllegalArgumentException("Loot container exceeds " + MAX_LOOT_SLOTS + " slots");
        }
        return new ProjectYInventoryMenu(containerId, playerInventory, roubles, layout,
                weaponLoadout, new LootData(lootContainer, lootPosition,
                        lootTitle == null ? Component.literal("КОНТЕЙНЕР") : lootTitle));
    }

    public int getRoubles() {
        return roubles;
    }

    public Map<Integer, ProjectYInventoryLayout.Placement> getLayout() {
        return layout;
    }

    public ProjectYWeaponLoadout getWeaponLoadout() {
        return weaponLoadout;
    }

    public boolean hasLootContainer() {
        return lootContainer != null;
    }

    public int getLootSlotCount() {
        // Every loot slot is a real menu slot; the screen owns how many of
        // them are drawn and how they are arranged.
        return lootContainer == null ? 0 : lootContainer.getContainerSize();
    }

    public int getLootSlotStart() {
        return LOOT_SLOT_START;
    }

    public Component getLootTitle() {
        return lootTitle;
    }

    public void applyLayout(Map<Integer, ProjectYInventoryLayout.Placement> newLayout) {
        layout = Map.copyOf(newLayout);
    }

    /**
     * Atomically moves one backpack item into an explicit equipment card.
     * This bypasses vanilla's cursor/hotbar indirection while preserving the
     * real player inventory as the compatible backing store.
     */
    public boolean equipFromInventory(Player player, int sourceMenuSlot, int targetMenuSlot) {
        if (sourceMenuSlot < 0 || sourceMenuSlot >= PLAYER_SLOT_COUNT
                || sourceMenuSlot == weaponLoadout.getActiveInventorySlot()
                || targetMenuSlot < ARMOR_SLOT_START || targetMenuSlot >= MENU_SLOT_COUNT) {
            return false;
        }

        Slot sourceSlot = slots.get(sourceMenuSlot);
        Slot targetSlot = slots.get(targetMenuSlot);
        ItemStack source = sourceSlot.getItem();
        boolean accepted = isWeaponSlot(targetMenuSlot)
                ? ProjectYWeaponLoadout.isTaCZWeapon(source)
                : targetSlot.mayPlace(source);
        if (source.isEmpty() || !accepted) {
            return false;
        }

        if (isWeaponSlot(targetMenuSlot)) {
            int loadoutSlot = targetMenuSlot - PRIMARY_WEAPON_SLOT;
            ItemStack displaced;
            if (weaponLoadout.getActiveSlot() == loadoutSlot) {
                displaced = weaponLoadout.swapActiveForMenu(player, loadoutSlot, source);
                if (displaced.isEmpty()) {
                    return false;
                }
            } else {
                displaced = weaponLoadout.getItem(loadoutSlot);
                weaponLoadout.setItem(loadoutSlot, source);
            }
            sourceSlot.set(displaced);
        } else {
            ItemStack displaced = targetSlot.getItem();
            targetSlot.set(source);
            sourceSlot.set(displaced);
        }

        sourceSlot.setChanged();
        targetSlot.setChanged();
        layout = ProjectYInventoryLayout.loadFor(player);
        broadcastChanges();
        return true;
    }

    /**
     * Moves or swaps an item from the visual backpack into the open loot
     * container. The operation is performed on the server so the chest and
     * the player's real inventory cannot drift apart.
     */
    public boolean transferToLoot(Player player, int sourceMenuSlot, int targetMenuSlot) {
        if (!hasLootContainer()
                || sourceMenuSlot < 0 || sourceMenuSlot >= PLAYER_SLOT_COUNT
                || sourceMenuSlot == weaponLoadout.getActiveInventorySlot()
                || !isLootSlot(targetMenuSlot)) {
            return false;
        }

        Slot sourceSlot = slots.get(sourceMenuSlot);
        Slot targetSlot = slots.get(targetMenuSlot);
        ItemStack source = sourceSlot.getItem();
        ItemStack target = targetSlot.getItem();
        if (source.isEmpty() || !targetSlot.mayPlace(source)) {
            return false;
        }

        if (target.isEmpty()) {
            targetSlot.set(source.copy());
            sourceSlot.set(ItemStack.EMPTY);
        } else if (ItemStack.isSameItemSameTags(source, target)
                && target.getCount() < target.getMaxStackSize()) {
            int moved = Math.min(source.getCount(), target.getMaxStackSize() - target.getCount());
            target.grow(moved);
            source.shrink(moved);
            sourceSlot.set(source);
        } else if (sourceSlot.mayPlace(target)) {
            targetSlot.set(source);
            sourceSlot.set(target);
        } else {
            return false;
        }

        sourceSlot.setChanged();
        targetSlot.setChanged();
        layout = ProjectYInventoryLayout.loadFor(player);
        broadcastChanges();
        return true;
    }

    /** Removes one owned stack from the menu and spawns it in the world. */
    public boolean dropOwnedItem(Player player, int menuSlot) {
        if (menuSlot < 0 || menuSlot >= MENU_SLOT_COUNT
                || menuSlot == weaponLoadout.getActiveInventorySlot()) {
            return false;
        }

        ItemStack dropped;
        if (isWeaponSlot(menuSlot)) {
            dropped = weaponLoadout.takeForMenu(player, menuSlot - PRIMARY_WEAPON_SLOT);
        } else {
            Slot slot = slots.get(menuSlot);
            if (!slot.hasItem()) {
                return false;
            }
            dropped = slot.getItem().copy();
            slot.set(ItemStack.EMPTY);
            slot.setChanged();
        }
        if (dropped.isEmpty()) {
            return false;
        }

        player.drop(dropped, false);
        layout = ProjectYInventoryLayout.loadFor(player);
        broadcastChanges();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int menuSlotIndex) {
        if (!isValidSlotIndex(menuSlotIndex)
                || menuSlotIndex == weaponLoadout.getActiveInventorySlot()) {
            return ItemStack.EMPTY;
        }

        Slot slot = slots.get(menuSlotIndex);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }

        ItemStack source = slot.getItem();
        ItemStack moved = source.copy();
        if (menuSlotIndex < PLAYER_SLOT_COUNT) {
            boolean movedToLoot = hasLootContainer()
                    && moveItemStackTo(source, LOOT_SLOT_START, getTotalMenuSlotCount(), false);
            if (!movedToLoot && !moveItemStackTo(source, ARMOR_SLOT_START, MENU_SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        } else if (isLootSlot(menuSlotIndex)) {
            if (!moveItemStackTo(source, 0, PLAYER_SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(source, 0, PLAYER_SLOT_COUNT, false)) {
            return ItemStack.EMPTY;
        }

        if (source.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, source);
        return moved;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        // The live gun is represented by its equipment card. Do not expose its
        // backing hotbar cell as a second draggable/clickable source.
        if (slotId == weaponLoadout.getActiveInventorySlot()) {
            return;
        }
        if (isWeaponSlot(slotId)) {
            if (clickType == ClickType.SWAP) {
                if (button == 0 || button == 1) {
                    weaponLoadout.drawToMainHand(player, button);
                    broadcastChanges();
                }
                // Never let vanilla hotbar swapping move a loadout weapon
                // into the player's ordinary inventory.
                return;
            }
            if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                handleWeaponPickup(slotId - PRIMARY_WEAPON_SLOT, player);
                broadcastChanges();
                return;
            }
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean stillValid(Player player) {
        if (player != playerInventory.player) {
            return false;
        }
        return lootContainer == null || lootPosition == null
                || (player.distanceToSqr(Vec3.atCenterOf(lootPosition)) <= 64.0D
                && lootContainer.stillValid(player));
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return (slot.container == playerInventory || slot.container == lootContainer)
                && slot.index != weaponLoadout.getActiveInventorySlot();
    }

    @Override
    public void removed(Player player) {
        if (lootContainer != null) {
            lootContainer.stopOpen(player);
        }
        super.removed(player);
    }

    private static final class EquipmentInventorySlot extends Slot {
        private final EquipmentSlot equipmentSlot;

        private EquipmentInventorySlot(Inventory inventory, EquipmentSlot equipmentSlot) {
            // Player inventory's first armor item follows the 36 main
            // inventory items. EquipmentSlot#getIndex() is intentionally the
            // vanilla armor order: feet, legs, chest, head.
            super(inventory, PLAYER_SLOT_COUNT + equipmentSlot.getIndex(), 0, 0);
            this.equipmentSlot = equipmentSlot;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            Equipable equipable = Equipable.get(stack);
            return equipable != null && equipable.getEquipmentSlot() == equipmentSlot;
        }
    }

    private static final class WeaponInventorySlot extends Slot {
        private final ProjectYWeaponLoadout weaponLoadout;
        private final int index;

        private WeaponInventorySlot(ProjectYWeaponLoadout loadout, int index) {
            super(loadout, index, 0, 0);
            this.weaponLoadout = loadout;
            this.index = index;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return ProjectYWeaponLoadout.isTaCZWeapon(stack)
                    && weaponLoadout.getActiveSlot() != index;
        }
    }

    private void handleWeaponPickup(int loadoutSlot, Player player) {
        if (loadoutSlot < 0 || loadoutSlot >= ProjectYWeaponLoadout.SLOT_COUNT) {
            return;
        }
        ItemStack carried = getCarried();
        ItemStack target = weaponLoadout.getItem(loadoutSlot);

        if (carried.isEmpty()) {
            setCarried(weaponLoadout.takeForMenu(player, loadoutSlot));
            return;
        }
        if (!ProjectYWeaponLoadout.isTaCZWeapon(carried)) {
            return;
        }

        if (weaponLoadout.getActiveSlot() == loadoutSlot) {
            ItemStack active = weaponLoadout.swapActiveForMenu(player, loadoutSlot, carried);
            if (!active.isEmpty()) {
                setCarried(active);
            }
            return;
        }

        weaponLoadout.setItem(loadoutSlot, carried);
        setCarried(target);
    }

    private static boolean isWeaponSlot(int slotId) {
        return slotId == PRIMARY_WEAPON_SLOT || slotId == SECONDARY_WEAPON_SLOT;
    }

    private boolean isLootSlot(int slotId) {
        return hasLootContainer()
                && slotId >= LOOT_SLOT_START
                && slotId < getTotalMenuSlotCount();
    }

    private int getTotalMenuSlotCount() {
        return LOOT_SLOT_START + getLootSlotCount();
    }

    private static LootData readLootData(FriendlyByteBuf data) {
        if (!data.isReadable() || !data.readBoolean()) {
            return LootData.none();
        }
        int size = Math.max(0, Math.min(MAX_LOOT_SLOTS, data.readVarInt()));
        BlockPos position = data.readBlockPos();
        Component title = data.readComponent();
        return new LootData(new SimpleContainer(size), position, title);
    }

    private record LootData(Container container, BlockPos position, Component title) {
        private static LootData none() {
            return new LootData(null, null, Component.empty());
        }
    }
}
