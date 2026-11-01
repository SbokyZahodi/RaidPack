package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncInventoryGridLayoutPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/**
 * Server-authoritative menu facade over the player's current inventory.
 * The client screen is free to pack these slots into a STALKER-like grid.
 */
public final class ProjectYInventoryMenu extends AbstractContainerMenu {
    public static final int PLAYER_SLOT_COUNT = ProjectYBackpackInventory.SLOT_COUNT;
    /** The single Project Y armor card, backed by detached persistent storage. */
    public static final int ARMOR_SLOT = PLAYER_SLOT_COUNT;
    public static final int ARMOR_SLOT_START = ARMOR_SLOT;
    public static final int ARMOR_SLOT_END = ARMOR_SLOT + 1;
    public static final int PRIMARY_WEAPON_SLOT = ARMOR_SLOT_END;
    public static final int SECONDARY_WEAPON_SLOT = PRIMARY_WEAPON_SLOT + 1;
    /** Quick slots share the loadout container and accept any hand-held item. */
    public static final int QUICK_SLOT_START = SECONDARY_WEAPON_SLOT + 1;
    public static final int QUICK_SLOT_COUNT =
            ProjectYWeaponLoadout.SLOT_COUNT - ProjectYWeaponLoadout.WEAPON_SLOT_COUNT;
    public static final int MENU_SLOT_COUNT = QUICK_SLOT_START + QUICK_SLOT_COUNT;
    public static final int LOOT_SLOT_START = MENU_SLOT_COUNT;
    private static final int MAX_LOOT_SLOTS = 54;

    private final Inventory playerInventory;
    private final ProjectYBackpackInventory backpack;
    private final ProjectYArmorStorage armorStorage;
    private final ProjectYWeaponLoadout weaponLoadout;
    private final int roubles;
    private final Container lootContainer;
    private final BlockPos lootPosition;
    private final Component lootTitle;
    private final boolean lootAlreadySearched;
    private final boolean lootSkinning;
    private final LootNpcIdentity lootNpcIdentity;
    private final LootContainerKind lootKind;
    private Map<Integer, ProjectYInventoryLayout.Placement> layout;
    private boolean initialContentsReceived;
    private LootSearchSession lootSearchSession;
    private boolean lootSearchCompletionRequested;

    public ProjectYInventoryMenu whenLootSearchCompleted(Runnable onComplete) {
        if (hasLootContainer() && !lootAlreadySearched) {
            int count = 0;
            for (int slot = 0; slot < lootContainer.getContainerSize(); slot++) {
                if (!lootContainer.getItem(slot).isEmpty()) count++;
            }
            lootSearchSession = new LootSearchSession(
                    playerInventory.player.level().getGameTime(), lootKind, count, onComplete);
        }
        return this;
    }

    public void completeLootSearch(ServerPlayer player) {
        if (player.containerMenu == this && stillValid(player) && lootSearchSession != null) {
            lootSearchCompletionRequested = true;
            if (lootSearchSession.complete(player.level().getGameTime())) {
                lootSearchCompletionRequested = false;
            }
        }
    }

    @Override
    public void initializeContents(int stateId, List<ItemStack> stacks, ItemStack carried) {
        super.initializeContents(stateId, stacks, carried);
        initialContentsReceived = true;
    }

    public boolean hasInitialContents() {
        return initialContentsReceived;
    }

    public ProjectYInventoryMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, ProjectYCurrency.getRoubles(playerInventory.player),
                ProjectYInventoryLayout.loadFor(playerInventory.player),
                ProjectYArmorStorage.loadFor(playerInventory.player),
                ProjectYWeaponLoadout.loadFor(playerInventory.player), LootData.none());
    }

    public ProjectYInventoryMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, data.readVarInt(), ProjectYInventoryLayout.read(data),
                ProjectYArmorStorage.read(playerInventory.player, data),
                ProjectYWeaponLoadout.read(playerInventory.player, data), readLootData(data));
    }

    private ProjectYInventoryMenu(int containerId, Inventory playerInventory, int roubles,
                                   Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                   ProjectYArmorStorage armorStorage,
                                   ProjectYWeaponLoadout weaponLoadout, LootData lootData) {
        super(ExampleMod.INVENTORY_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.backpack = ProjectYBackpackInventory.of(playerInventory.player);
        this.armorStorage = armorStorage;
        this.weaponLoadout = weaponLoadout;
        this.roubles = Math.max(0, roubles);
        this.lootContainer = lootData.container();
        this.lootPosition = lootData.position();
        this.lootTitle = lootData.title();
        this.lootAlreadySearched = lootData.searched();
        this.lootSkinning = lootData.skinning();
        this.lootNpcIdentity = lootData.identity();
        this.lootKind = lootData.kind();
        this.layout = Map.copyOf(layout);

        // Positions are intentionally neutral. ProjectYInventoryScreen owns
        // the responsive layout and maps clicks back to these menu slot ids.
        for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
            addSlot(new BackpackSlot(backpack, slot));
        }
        // The armor card lives in detached persistent storage, never in the
        // vanilla inventory. Vanilla armor compartments stay empty by way of
        // ProjectYArmorSync so equipment cannot leak into shift-click, death
        // drops or hotbar logic.
        addSlot(new ArmorSlot(armorStorage));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.PRIMARY_SLOT));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.SECONDARY_SLOT));
        for (int quickSlot = 0; quickSlot < QUICK_SLOT_COUNT; quickSlot++) {
            addSlot(new WeaponInventorySlot(weaponLoadout,
                    ProjectYWeaponLoadout.QUICK_SLOT_START + quickSlot));
        }
        if (lootContainer != null) {
            for (int slot = 0; slot < lootContainer.getContainerSize(); slot++) {
                addSlot(new LootContainerSlot(lootContainer, slot));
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
                                                 ProjectYArmorStorage armorStorage,
                                                 ProjectYWeaponLoadout weaponLoadout) {
        return new ProjectYInventoryMenu(containerId, playerInventory, roubles, layout,
                armorStorage, weaponLoadout, LootData.none());
    }

    public static ProjectYInventoryMenu serverLoot(int containerId, Inventory playerInventory,
                                                     int roubles,
                                                     Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                     ProjectYArmorStorage armorStorage,
                                                     ProjectYWeaponLoadout weaponLoadout,
                                                     Container lootContainer, BlockPos lootPosition,
                                                     Component lootTitle, boolean alreadySearched) {
        return serverLoot(containerId, playerInventory, roubles, layout, armorStorage,
                weaponLoadout, lootContainer, lootPosition, lootTitle, alreadySearched,
                false, null, LootContainerKind.CRATE);
    }

    public static ProjectYInventoryMenu serverLoot(int containerId, Inventory playerInventory,
                                                     int roubles,
                                                     Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                     ProjectYArmorStorage armorStorage,
                                                     ProjectYWeaponLoadout weaponLoadout,
                                                     Container lootContainer, BlockPos lootPosition,
                                                     Component lootTitle, boolean alreadySearched,
                                                     boolean skinning) {
        return serverLoot(containerId, playerInventory, roubles, layout, armorStorage,
                weaponLoadout, lootContainer, lootPosition, lootTitle, alreadySearched,
                skinning, null, LootContainerKind.derive(skinning, null));
    }

    public static ProjectYInventoryMenu serverLoot(int containerId, Inventory playerInventory,
                                                     int roubles,
                                                     Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                     ProjectYArmorStorage armorStorage,
                                                     ProjectYWeaponLoadout weaponLoadout,
                                                     Container lootContainer, BlockPos lootPosition,
                                                     Component lootTitle, boolean alreadySearched,
                                                     boolean skinning, LootNpcIdentity identity) {
        return serverLoot(containerId, playerInventory, roubles, layout, armorStorage,
                weaponLoadout, lootContainer, lootPosition, lootTitle, alreadySearched,
                skinning, identity, LootContainerKind.derive(skinning, identity));
    }

    public static ProjectYInventoryMenu serverLoot(int containerId, Inventory playerInventory,
                                                     int roubles,
                                                     Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                                     ProjectYArmorStorage armorStorage,
                                                     ProjectYWeaponLoadout weaponLoadout,
                                                     Container lootContainer, BlockPos lootPosition,
                                                     Component lootTitle, boolean alreadySearched,
                                                     boolean skinning, LootNpcIdentity identity,
                                                     LootContainerKind kind) {
        int slotCount = Math.max(0, Math.min(MAX_LOOT_SLOTS, lootContainer.getContainerSize()));
        if (slotCount != lootContainer.getContainerSize()) {
            throw new IllegalArgumentException("Loot container exceeds " + MAX_LOOT_SLOTS + " slots");
        }
        // Everything in an opened container belongs to the running raid: the
        // mark follows the stack into the player's gear and is taken away
        // again when the raid is lost.
        RaidLootTracker.markContents(playerInventory.player, lootContainer);
        return new ProjectYInventoryMenu(containerId, playerInventory, roubles, layout,
                armorStorage, weaponLoadout, new LootData(lootContainer, lootPosition,
                        lootTitle == null ? Component.literal("КОНТЕЙНЕР") : lootTitle,
                        alreadySearched, skinning, identity,
                        kind == null ? LootContainerKind.CRATE : kind));
    }

    /**
     * Writes the common loot tail. Keeping this in one place prevents the
     * optional legacy fields from drifting away from the reader.
     */
    public static void writeLootData(FriendlyByteBuf buffer, boolean alreadySearched,
                                     boolean skinning, LootNpcIdentity identity,
                                     LootContainerKind kind) {
        buffer.writeBoolean(alreadySearched);
        buffer.writeBoolean(skinning);
        LootNpcIdentity.writeOptional(buffer, identity);
        buffer.writeVarInt((kind == null ? LootContainerKind.CRATE : kind).wireId());
    }

    public int getRoubles() {
        return roubles;
    }

    public Map<Integer, ProjectYInventoryLayout.Placement> getLayout() {
        return layout;
    }

    public ProjectYArmorStorage getArmorStorage() {
        return armorStorage;
    }

    public ProjectYWeaponLoadout getWeaponLoadout() {
        return weaponLoadout;
    }

    public boolean hasLootContainer() {
        return lootContainer != null;
    }

    public int getLootSlotCount() {
        // Backing slot count is also the grid's cell capacity. Large items
        // consume multiple cells; surplus empty backing slots stay hidden.
        return lootContainer == null ? 0 : lootContainer.getContainerSize();
    }

    public int getLootSlotStart() {
        return LOOT_SLOT_START;
    }

    public Component getLootTitle() {
        return lootTitle;
    }

    public LootNpcIdentity getLootNpcIdentity() {
        return lootNpcIdentity;
    }

    public LootContainerKind getLootKind() {
        return lootKind;
    }

    /** True when this player already searched the container: no animation. */
    public boolean isLootAlreadySearched() {
        return lootAlreadySearched;
    }

    /** True for mutant remains: the search plays cutting instead of rustling. */
    public boolean isLootSkinning() {
        return lootSkinning;
    }

    public void applyLayout(Map<Integer, ProjectYInventoryLayout.Placement> newLayout) {
        layout = Map.copyOf(newLayout);
    }

    @Override
    public void broadcastChanges() {
        if (lootSearchCompletionRequested && playerInventory.player instanceof ServerPlayer player) {
            completeLootSearch(player);
        }
        boolean layoutChanged = false;
        if (playerInventory != null && playerInventory.player instanceof ServerPlayer player) {
            Map<Integer, ProjectYInventoryLayout.Placement> updated = ProjectYInventoryLayout.loadFor(player);
            layoutChanged = !updated.equals(layout);
            layout = Map.copyOf(updated);
        }
        super.broadcastChanges();
        if (layoutChanged && playerInventory.player instanceof ServerPlayer player) {
            ModNetworking.sendToPlayer(player, new SyncInventoryGridLayoutPacket(containerId, layout));
        }
    }

    @Override
    protected boolean moveItemStackTo(ItemStack stack, int start, int end, boolean reverse) {
        if (start != 0 || end != PLAYER_SLOT_COUNT) {
            return super.moveItemStackTo(stack, start, end, reverse);
        }
        List<Integer> order = new ArrayList<>();
        for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
            if (slot != weaponLoadout.getActiveInventorySlot()) {
                order.add(slot);
            }
        }
        // Fill visible existing stacks before opening a new backing slot.
        order.sort((first, second) -> {
            var a = layout.get(first);
            var b = layout.get(second);
            int aCell = a == null ? Integer.MAX_VALUE : a.y() * ProjectYInventoryLayout.COLUMNS + a.x();
            int bCell = b == null ? Integer.MAX_VALUE : b.y() * ProjectYInventoryLayout.COLUMNS + b.x();
            return Integer.compare(aCell, bCell);
        });
        int before = stack.getCount();
        for (int slotId : order) {
            Slot slot = slots.get(slotId);
            ItemStack target = slot.getItem();
            if (!target.isEmpty() && slot.mayPlace(stack)
                    && RaidLootTracker.compatible(target, stack)) {
                int moved = Math.min(stack.getCount(), Math.max(0, slot.getMaxStackSize(stack) - target.getCount()));
                if (moved > 0) {
                    RaidLootTracker.mergeInto(target, stack, moved);
                    target.grow(moved);
                    stack.shrink(moved);
                    slot.setChanged();
                }
            }
            if (stack.isEmpty()) {
                return true;
            }
        }
        for (int slotId : order) {
            Slot slot = slots.get(slotId);
            if (slotId != playerInventory.selected && !slot.hasItem() && slot.mayPlace(stack)) {
                int moved = Math.min(stack.getCount(), slot.getMaxStackSize(stack));
                slot.set(RaidLootTracker.split(stack, moved));
                slot.setChanged();
                if (stack.isEmpty()) {
                    break;
                }
            }
        }
        return stack.getCount() != before;
    }

    /**
     * Atomically exchanges a backpack/equipment pair or two equipment cards.
     */
    public boolean equipFromInventory(Player player, int sourceMenuSlot, int targetMenuSlot) {
        if (player != playerInventory.player || !getCarried().isEmpty()
                || sourceMenuSlot < 0 || sourceMenuSlot >= MENU_SLOT_COUNT
                || sourceMenuSlot == weaponLoadout.getActiveInventorySlot()
                || targetMenuSlot == weaponLoadout.getActiveInventorySlot()
                || targetMenuSlot < 0 || targetMenuSlot >= MENU_SLOT_COUNT
                || sourceMenuSlot == targetMenuSlot
                || (sourceMenuSlot < ARMOR_SLOT && targetMenuSlot < ARMOR_SLOT)) {
            return false;
        }

        Slot sourceSlot = slots.get(sourceMenuSlot);
        Slot targetSlot = slots.get(targetMenuSlot);
        ItemStack source = equipmentStack(sourceMenuSlot);
        ItemStack replacement = equipmentStack(targetMenuSlot);
        if (source.isEmpty() || !acceptsExchange(targetMenuSlot, source)
                || !acceptsExchange(sourceMenuSlot, replacement)
                || !sourceSlot.mayPickup(player) || !targetSlot.mayPickup(player)) {
            return false;
        }

        // The active card has no stored stack: exchange its actual hand item
        // first, while its tracking token still addresses the old stack.
        int activeMenuSlot = weaponLoadout.getActiveSlot() < 0 ? -1
                : PRIMARY_WEAPON_SLOT + weaponLoadout.getActiveSlot();
        if (sourceMenuSlot == activeMenuSlot || targetMenuSlot == activeMenuSlot) {
            boolean activeSource = sourceMenuSlot == activeMenuSlot;
            ItemStack incoming = activeSource ? replacement : source;
            ItemStack displaced = incoming.isEmpty()
                    ? weaponLoadout.takeForMenu(player, activeMenuSlot - PRIMARY_WEAPON_SLOT)
                    : weaponLoadout.swapActiveForMenu(player,
                            activeMenuSlot - PRIMARY_WEAPON_SLOT, incoming);
            if (displaced.isEmpty()) return false;
            (activeSource ? targetSlot : sourceSlot).set(displaced);
        } else {
            targetSlot.set(source);
            sourceSlot.set(replacement);
        }

        sourceSlot.setChanged();
        targetSlot.setChanged();
        broadcastChanges();
        return true;
    }

    private ItemStack equipmentStack(int menuSlot) {
        if (loadoutTargetMenuSlot(menuSlot)
                && weaponLoadout.getActiveSlot() == menuSlot - PRIMARY_WEAPON_SLOT) {
            int cell = weaponLoadout.getActiveInventorySlot();
            return cell >= 0 ? backpack.getItem(cell) : ItemStack.EMPTY;
        }
        return slots.get(menuSlot).getItem();
    }

    private boolean acceptsExchange(int menuSlot, ItemStack stack) {
        if (stack.isEmpty()) return true;
        Slot slot = slots.get(menuSlot);
        boolean accepted = loadoutTargetMenuSlot(menuSlot)
                ? ProjectYWeaponLoadout.accepts(menuSlot - PRIMARY_WEAPON_SLOT, stack)
                : slot.mayPlace(stack);
        return accepted && stack.getCount() <= slot.getMaxStackSize(stack);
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
        } else if (RaidLootTracker.compatible(source, target)
                && target.getCount() < target.getMaxStackSize()) {
            int moved = Math.min(source.getCount(), target.getMaxStackSize() - target.getCount());
            RaidLootTracker.mergeInto(target, source, moved);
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
        broadcastChanges();
        return true;
    }

    /**
     * Moves every stack of the open loot container into the backpack.
     *
     * <p>Each stack follows the same shift-click rules as a single click, so
     * oversized loot and a full backpack behave exactly as they do item by
     * item. The client only offers this after the search finished; the server
     * still re-checks the open menu before touching any slot.</p>
     *
     * @return number of stacks that left the container
     */
    public int takeAllLoot(Player player) {
        if (!hasLootContainer() || player != playerInventory.player) {
            return 0;
        }
        int moved = 0;
        for (int slot = 0; slot < getLootSlotCount(); slot++) {
            int menuSlot = LOOT_SLOT_START + slot;
            if (slots.get(menuSlot).getItem().isEmpty()) {
                continue;
            }
            if (!quickMoveStack(player, menuSlot).isEmpty()) {
                moved++;
            }
        }
        if (moved > 0) {
            broadcastChanges();
        }
        return moved;
    }

    /** Non-empty loot stacks; the screen disables "take all" when this is zero. */
    public int countLootItems() {
        if (!hasLootContainer()) {
            return 0;
        }
        int count = 0;
        for (int slot = 0; slot < getLootSlotCount(); slot++) {
            if (!slots.get(LOOT_SLOT_START + slot).getItem().isEmpty()) {
                count++;
            }
        }
        return count;
    }

    /** Moves an exact portion to the cursor, preserving raid-loot accounting. */
    public boolean splitBackpackStack(Player player, int menuSlot, int amount, int expectedCount, ItemStack expected) {
        if (player != playerInventory.player || !getCarried().isEmpty()
                || menuSlot < 0 || menuSlot >= PLAYER_SLOT_COUNT
                || menuSlot == weaponLoadout.getActiveInventorySlot()) return false;
        Slot slot = slots.get(menuSlot);
        ItemStack stack = slot.getItem();
        if (!slot.mayPickup(player) || stack.isEmpty() || stack.getCount() != expectedCount
                || !ItemStack.isSameItemSameTags(stack, expected)
                || amount <= 0 || amount >= stack.getCount()) return false;
        ItemStack portion = slot.remove(amount);
        if (portion.isEmpty()) return false;
        slot.setChanged();
        setCarried(portion);
        return true;
    }

    /** Removes one owned stack from the menu and spawns it in the world. */
    public boolean dropOwnedItem(Player player, int menuSlot) {
        if (menuSlot < 0 || menuSlot >= MENU_SLOT_COUNT
                || menuSlot == weaponLoadout.getActiveInventorySlot()) {
            return false;
        }

        ItemStack dropped;
        if (loadoutTargetMenuSlot(menuSlot)) {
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
            // An open container is the only shift-click destination. If it
            // cannot accept the stack, leave it in the backpack.
            int targetStart = hasLootContainer() ? LOOT_SLOT_START : ARMOR_SLOT_START;
            int targetEnd = hasLootContainer() ? getTotalMenuSlotCount() : MENU_SLOT_COUNT;
            if (!moveItemStackTo(source, targetStart, targetEnd, false)) {
                return ItemStack.EMPTY;
            }
        } else if (isLootSlot(menuSlotIndex)) {
            if (!moveItemStackTo(source, 0, PLAYER_SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        } else if (hasLootContainer()
                && moveItemStackTo(source, LOOT_SLOT_START, getTotalMenuSlotCount(), false)) {
            // Shift+ЛКМ по экипировке при открытом контейнере уносит стак в
            // контейнер, а не обратно в рюкзак.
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
        if (loadoutTargetMenuSlot(slotId)) {
            if (clickType == ClickType.SWAP) {
                if (button >= 0 && button < ProjectYWeaponLoadout.SLOT_COUNT) {
                    // Vanilla SWAP sends the pressed hotbar index, which maps
                    // one-to-one onto the active-slot bar.
                    weaponLoadout.drawToMainHand(player, button);
                    broadcastChanges();
                }
                // Never let vanilla hotbar swapping move a loadout item
                // into the player's ordinary inventory.
                return;
            }
            if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                handleLoadoutPickup(slotId - PRIMARY_WEAPON_SLOT, player);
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
        return (slot.container == backpack || slot.container == lootContainer)
                && slot.index != weaponLoadout.getActiveInventorySlot();
    }

    @Override
    public void removed(Player player) {
        if (lootSearchSession != null) {
            lootSearchSession.cancel();
            lootSearchSession = null;
        }
        lootSearchCompletionRequested = false;
        if (!player.level().isClientSide && player.isAlive() && !getCarried().isEmpty()) {
            // The cursor stack was already owned by the player: putting it back
            // must not turn it into loot of the running raid.
            ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(
                    player.getInventory(), getCarried(), false);
            setCarried(ItemStack.EMPTY);
            if (!remainder.isEmpty()) player.drop(remainder, false);
        }
        if (lootContainer != null) {
            lootContainer.stopOpen(player);
        }
        super.removed(player);
    }

    public static final class BackpackSlot extends Slot {
        private final ProjectYBackpackInventory backpack;
        private final int backpackSlot;

        public BackpackSlot(ProjectYBackpackInventory backpack, int slot) {
            super(backpack, slot, 0, 0);
            this.backpack = backpack;
            this.backpackSlot = slot;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return backpack.player.level().isClientSide
                    || ProjectYInventoryLayout.canInsert(backpack.player, backpackSlot, stack);
        }
    }

    private static final class ArmorSlot extends Slot {
        private ArmorSlot(ProjectYArmorStorage armorStorage) {
            super(armorStorage, ProjectYArmorStorage.SLOT, 0, 0);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return ProjectYArmorStorage.isChestArmor(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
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
            return ProjectYWeaponLoadout.accepts(index, stack)
                    && weaponLoadout.getActiveSlot() != index;
        }
    }

    private void handleLoadoutPickup(int loadoutSlot, Player player) {
        if (!ProjectYWeaponLoadout.isValidSlot(loadoutSlot)) {
            return;
        }
        ItemStack carried = getCarried();
        ItemStack target = weaponLoadout.getItem(loadoutSlot);

        if (carried.isEmpty()) {
            setCarried(weaponLoadout.takeForMenu(player, loadoutSlot));
            return;
        }
        if (!ProjectYWeaponLoadout.accepts(loadoutSlot, carried)) {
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

    /** True for every active-slot menu id: two weapon cards plus quick slots. */
    private static boolean loadoutTargetMenuSlot(int slotId) {
        return slotId >= PRIMARY_WEAPON_SLOT && slotId < MENU_SLOT_COUNT;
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
        boolean searched = data.readBoolean();
        boolean skinning = data.isReadable() && data.readBoolean();
        LootNpcIdentity identity = LootNpcIdentity.readOptional(data);
        LootContainerKind kind = data.isReadable()
                ? LootContainerKind.fromWire(data.readVarInt())
                : LootContainerKind.derive(skinning, identity);
        return new LootData(new SimpleContainer(size), position, title, searched,
                skinning, identity, kind);
    }

    private record LootData(Container container, BlockPos position, Component title,
                            boolean searched, boolean skinning, LootNpcIdentity identity,
                            LootContainerKind kind) {
        private static LootData none() {
            return new LootData(null, null, Component.empty(), false, false, null,
                    LootContainerKind.CRATE);
        }
    }
}
