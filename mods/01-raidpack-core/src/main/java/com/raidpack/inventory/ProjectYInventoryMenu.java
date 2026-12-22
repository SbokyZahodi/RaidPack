package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.item.CooldownConsumable;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncInventoryGridLayoutPacket;
import com.raidpack.pda.ProjectYQuestDirector;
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
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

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
    /** Dedicated NVG card, backed by detached persistent storage. */
    public static final int NVG_SLOT = ARMOR_SLOT_END;
    public static final int NVG_SLOT_END = NVG_SLOT + 1;
    public static final int PRIMARY_WEAPON_SLOT = NVG_SLOT_END;
    public static final int SECONDARY_WEAPON_SLOT = PRIMARY_WEAPON_SLOT + 1;
    /** Dedicated hand slot (hotkey 3); placing an item here immediately draws it. */
    public static final int HAND_SLOT = SECONDARY_WEAPON_SLOT + 1;
    /** Quick slots share the loadout container and accept any hand-held item. */
    public static final int QUICK_SLOT_START = HAND_SLOT + 1;
    public static final int QUICK_SLOT_COUNT =
            ProjectYWeaponLoadout.SLOT_COUNT - ProjectYWeaponLoadout.QUICK_SLOT_START;
    public static final int ARTEFACT_CONTAINER_SLOT = QUICK_SLOT_START + QUICK_SLOT_COUNT;
    public static final int MENU_SLOT_COUNT = ARTEFACT_CONTAINER_SLOT + 1;
    public static final int LOOT_SLOT_START = MENU_SLOT_COUNT;

    private final Inventory playerInventory;
    private final ProjectYBackpackInventory backpack;
    private final ProjectYArmorStorage armorStorage;
    private final ProjectYNvgStorage nvgStorage;
    private boolean artefactEditingAllowed;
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
    // ServerboundContainerButtonClickPacket carries a signed byte, not a VarInt.
    public static final int OPEN_ITEM_BUTTON = 0;
    private int openItemResult;
    private int artefactResult;
    private boolean lootSearchCompletionRequested;
    private Consumer<ItemStack> lootTaken;
    private boolean throwingLoot;

    public ProjectYInventoryMenu whenLootTaken(Consumer<ItemStack> onTaken) {
        lootTaken = onTaken;
        return this;
    }

    private void onLootTaken(ItemStack stack) {
        if (lootTaken != null && !throwingLoot) lootTaken.accept(stack);
    }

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
                ProjectYNvgStorage.loadFor(playerInventory.player),
                ProjectYWeaponLoadout.loadFor(playerInventory.player), LootData.none());
    }

    public ProjectYInventoryMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, data.readVarInt(), ProjectYInventoryLayout.read(data),
                ProjectYArmorStorage.read(playerInventory.player, data),
                ProjectYNvgStorage.read(playerInventory.player, data),
                ProjectYWeaponLoadout.read(playerInventory.player, data), readLootData(data));
    }

    private ProjectYInventoryMenu(int containerId, Inventory playerInventory, int roubles,
                                   Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                   ProjectYArmorStorage armorStorage,
                                   ProjectYNvgStorage nvgStorage,
                                   ProjectYWeaponLoadout weaponLoadout, LootData lootData) {
        super(ExampleMod.INVENTORY_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.backpack = ProjectYBackpackInventory.of(playerInventory.player);
        this.armorStorage = armorStorage;
        this.nvgStorage = nvgStorage;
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
        addSlot(new NvgSlot(nvgStorage));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.PRIMARY_SLOT));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.SECONDARY_SLOT));
        addSlot(new WeaponInventorySlot(weaponLoadout, ProjectYWeaponLoadout.HAND_SLOT));
        for (int quickSlot = 0; quickSlot < QUICK_SLOT_COUNT; quickSlot++) {
            addSlot(new WeaponInventorySlot(weaponLoadout,
                    ProjectYWeaponLoadout.QUICK_SLOT_START + quickSlot));
        }
        addSlot(new ArtefactEquipmentSlot(ArtefactEquipment.of(playerInventory.player)));
        addDataSlot(new DataSlot() {
            @Override public int get() { return canEditArtefactEquipment() ? 1 : 0; }
            @Override public void set(int value) { artefactEditingAllowed = value != 0; }
        });
        if (lootContainer != null) {
            for (int slot = 0; slot < lootContainer.getContainerSize(); slot++) {
                addSlot(new LootContainerSlot(lootContainer, slot, this::onLootTaken));
            }
        }
        addDataSlot(new DataSlot() {
            @Override public int get() { return openItemResult; }
            @Override public void set(int value) { openItemResult = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return artefactResult; }
            @Override public void set(int value) { artefactResult = value; }
        });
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
                armorStorage, ProjectYNvgStorage.loadFor(playerInventory.player),
                weaponLoadout, LootData.none());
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
        int slotCount = Math.max(0, Math.min(LootGridLayout.MAX_CAPACITY, lootContainer.getContainerSize()));
        if (slotCount != lootContainer.getContainerSize()) {
            throw new IllegalArgumentException("Loot container exceeds " + LootGridLayout.MAX_CAPACITY + " slots");
        }
        // Everything in an opened container belongs to the running raid: the
        // mark follows the stack into the player's gear and is taken away
        // again when the raid is lost.
        RaidLootTracker.markContents(playerInventory.player, lootContainer);
        return new ProjectYInventoryMenu(containerId, playerInventory, roubles, layout,
                armorStorage, ProjectYNvgStorage.loadFor(playerInventory.player),
                weaponLoadout, new LootData(lootContainer, lootPosition,
                        lootTitle == null ? Component.translatable("g5.inventory.container_default") : lootTitle,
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
        writeLootData(buffer, alreadySearched, skinning, identity, kind, com.raidpack.decor.CrateFilter.NONE);
    }

    public static void writeLootData(FriendlyByteBuf buffer, boolean alreadySearched,
                                     boolean skinning, LootNpcIdentity identity,
                                     LootContainerKind kind, com.raidpack.decor.CrateFilter filter) {
        buffer.writeBoolean(alreadySearched);
        buffer.writeBoolean(skinning);
        LootNpcIdentity.writeOptional(buffer, identity);
        buffer.writeVarInt((kind == null ? LootContainerKind.CRATE : kind).wireId());
        buffer.writeVarInt((filter == null ? com.raidpack.decor.CrateFilter.NONE : filter).wireId());
    }

    public int getRoubles() {
        return roubles;
    }

    public Component inventoryActionError() {
        var results = InventoryOpenableItem.Result.values();
        return openItemResult > 0 && openItemResult < results.length
                ? Component.translatable(results[openItemResult].translationKey()) : Component.empty();
    }

    /** Refusal codes of a chamber move; the ordinal travels through a data slot. */
    public enum ArtefactActionResult {
        NONE, HIDEOUT, TIER, DUPLICATE, BACKPACK_FULL, UNAVAILABLE;

        public Component message() {
            return this == NONE ? Component.empty() : Component.translatable(
                    "artefact.raidpack.result." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public Component artefactActionError() {
        ArtefactActionResult[] results = ArtefactActionResult.values();
        return artefactResult > 0 && artefactResult < results.length
                ? results[artefactResult].message() : Component.empty();
    }

    /**
     * Server-authoritative chamber move, carried over from the removed
     * container window: a negative backpack slot extracts the chamber stack,
     * any other slot swaps it with that backpack slot in one atomic step.
     */
    public void moveArtefact(int chamber, int backpackSlot) {
        artefactResult = ArtefactActionResult.NONE.ordinal();
        openItemResult = 0;
        if (!(playerInventory.player instanceof ServerPlayer player) || player.containerMenu != this
                || chamber < 0 || chamber >= ArtefactProperties.CAPACITY
                || backpackSlot < -1 || backpackSlot >= PLAYER_SLOT_COUNT) {
            artefactResult = ArtefactActionResult.UNAVAILABLE.ordinal();
            return;
        }
        if (!canEditArtefactEquipment()) {
            artefactResult = ArtefactActionResult.HIDEOUT.ordinal();
            return;
        }
        ArtefactEquipment equipment = ArtefactEquipment.of(player);
        ItemStack current = equipment.getItem(0);
        if (!(current.getItem() instanceof ArtefactContainerItem container)) {
            artefactResult = ArtefactActionResult.UNAVAILABLE.ordinal();
            return;
        }
        var contents = ArtefactContainerItem.contents(current);
        ItemStack previous = contents.get(chamber);
        if (backpackSlot < 0) {
            if (previous.isEmpty()) {
                return;
            }
            BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(previous));
            if (insertion == null) {
                artefactResult = ArtefactActionResult.BACKPACK_FULL.ordinal();
                return;
            }
            contents.set(chamber, ItemStack.EMPTY);
            insertion.commit(player);
        } else {
            if (!availableArtefactBackpackSlot(backpackSlot, player)) {
                artefactResult = ArtefactActionResult.UNAVAILABLE.ordinal();
                return;
            }
            ItemStack incoming = backpack.getItem(backpackSlot);
            if (!container.accepts(incoming)) {
                artefactResult = ArtefactActionResult.TIER.ordinal();
                return;
            }
            if (ArtefactContainerItem.hasDuplicate(current, incoming, chamber)) {
                artefactResult = ArtefactActionResult.DUPLICATE.ordinal();
                return;
            }
            contents.set(chamber, incoming.copy());
            backpack.setItem(backpackSlot, previous);
            backpack.setChanged();
        }
        equipment.setItem(0, ArtefactContainerItem.withContents(current, contents));
    }

    private boolean availableArtefactBackpackSlot(int slot, ServerPlayer player) {
        if (slot < 0 || slot >= PLAYER_SLOT_COUNT || slot == player.getInventory().selected) {
            return false;
        }
        ItemStack stack = backpack.getItem(slot);
        return stack.getItem() instanceof ArtefactItem && stack.getCount() == 1
                && !RaidLootTracker.hasLootMark(stack) && !ProjectYQuestDirector.isQuestBound(stack);
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        int index = button - OPEN_ITEM_BUTTON;
        if (!(player instanceof ServerPlayer server) || player.containerMenu != this
                || !player.isAlive() || player.isSpectator() || !stillValid(player)
                || !getCarried().isEmpty() || index < 0 || index >= MENU_SLOT_COUNT) return false;
        if (loadoutTargetMenuSlot(index) && index - PRIMARY_WEAPON_SLOT == weaponLoadout.getActiveSlot()) {
            index = weaponLoadout.getActiveInventorySlot();
            if (index < 0 || index >= PLAYER_SLOT_COUNT) return false;
        }
        var slot = getSlot(index);
        if (!(slot.getItem().getItem() instanceof InventoryOpenableItem openable)
                || !slot.mayPickup(player)) return false;
        // Resolve only the owned server slot. Loot slots and replayed menu IDs cannot open cases.
        artefactResult = 0;
        openItemResult = openable.openFromInventory(server, slot.getItem()).ordinal();
        if (player.containerMenu == this) {
            slot.setChanged();
            broadcastChanges();
        }
        return true;
    }

    public Map<Integer, ProjectYInventoryLayout.Placement> getLayout() {
        return layout;
    }

    public ProjectYArmorStorage getArmorStorage() {
        return armorStorage;
    }

    public boolean canEditArtefactEquipment() {
        return !hasLootContainer() && (playerInventory.player instanceof ServerPlayer server
                ? AgropromRaid.canEditArtefactLoadout(server) : artefactEditingAllowed);
    }

    public ProjectYNvgStorage getNvgStorage() {
        return nvgStorage;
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

    /** Authoritative opening position, also used to resolve the visible container's material. */
    public BlockPos getLootPosition() {
        return lootPosition;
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
                    DiscoveryStashLoot.clearBonusTag(target);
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
                ItemStack placed = RaidLootTracker.split(stack, moved);
                DiscoveryStashLoot.clearBonusTag(placed);
                slot.set(placed);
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

        if ((sourceMenuSlot == ARTEFACT_CONTAINER_SLOT || targetMenuSlot == ARTEFACT_CONTAINER_SLOT)
                && (!canEditArtefactEquipment() || player.containerMenu != this || !stillValid(player))) return false;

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
        if ((sourceMenuSlot == HAND_SLOT || targetMenuSlot == HAND_SLOT)
                && weaponLoadout.getActiveSlot() != ProjectYWeaponLoadout.HAND_SLOT
                && !weaponLoadout.getItem(ProjectYWeaponLoadout.HAND_SLOT).isEmpty()) {
            weaponLoadout.drawToMainHand(player, ProjectYWeaponLoadout.HAND_SLOT);
        }
        broadcastChanges();
        syncHandMutation(player);
        return true;
    }

    /**
     * Dedicated equipment slot for a backpack stack, or -1 when the stack
     * has no one-click destination. Chest armor goes to the armor card and
     * NVGs to the NVG card; everything else keeps the ordinary move.
     */
    public static int quickEquipTarget(ItemStack stack) {
        if (ProjectYArmorStorage.isChestArmor(stack)) {
            return ARMOR_SLOT;
        }
        if (ProjectYNvgStorage.isHeadDevice(stack)) {
            return NVG_SLOT;
        }
        return -1;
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
            DiscoveryStashLoot.clearBonusTag(target);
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
        int slotCount = getLootSlotCount();
        List<Integer> order = new ArrayList<>();
        InventoryItemOrder.SortKey[] keys = new InventoryItemOrder.SortKey[slotCount];
        for (int slot = 0; slot < slotCount; slot++) {
            ItemStack stack = slots.get(LOOT_SLOT_START + slot).getItem();
            if (!stack.isEmpty()) {
                order.add(slot);
                keys[slot] = InventoryItemOrder.keyOf(stack);
            }
        }
        order.sort((first, second) -> {
            int cmp = keys[first].compareTo(keys[second]);
            return cmp != 0 ? cmp : Integer.compare(first, second);
        });
        int moved = 0;
        for (int slot : order) {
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
                || menuSlot == weaponLoadout.getActiveInventorySlot()
                || (menuSlot == ARTEFACT_CONTAINER_SLOT && !canEditArtefactEquipment())) {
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

    /** True when the stack is consumed in place by holding the use key. */
    public static boolean isConsumable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        if (item.getUseDuration(stack) <= 0) return false;
        return item instanceof CooldownConsumable || stack.isEdible()
                || stack.getUseAnimation() == UseAnim.DRINK;
    }

    /**
     * Moves one owned consumable stack into the hand cell. The client closes
     * the screen and starts the ordinary use pipeline; nothing is consumed here.
     */
    public static boolean isFurniture(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof net.minecraft.world.item.BlockItem)) return false;
        var id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && (id.getNamespace().equals("zcraft_decorations")
                || com.raidpack.content.HideoutStorageContent.isStorageId(id));
    }

    public boolean useConsumableFromSlot(ServerPlayer player, int menuSlot) {
        return moveItemToHand(player, menuSlot, false);
    }

    public boolean moveItemToHand(ServerPlayer player, int menuSlot, boolean furniture) {
        if (player.containerMenu != this || !stillValid(player)
                || !player.isAlive() || player.isSpectator() || !getCarried().isEmpty()
                || menuSlot < 0 || menuSlot >= PLAYER_SLOT_COUNT
                || menuSlot == weaponLoadout.getActiveInventorySlot()) {
            return false;
        }
        Slot slot = slots.get(menuSlot);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || (furniture ? !isFurniture(stack) : !isConsumable(stack))
                || (!furniture && player.getCooldowns().isOnCooldown(stack.getItem()))) {
            return false;
        }
        if (menuSlot != 0) {
            // Stow the drawn weapon and park whatever occupied the hand. A
            // failed draw must abort: overwriting the hand would delete a live
            // stack when the backpack has no free cell.
            if (!weaponLoadout.drawToMainHand(player, -1)) return false;
            ItemStack moved = stack.copy();
            slots.get(0).set(moved);
            slot.set(ItemStack.EMPTY);
            slots.get(0).setChanged();
            slot.setChanged();
        }
        broadcastChanges();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int menuSlotIndex) {
        if (!isValidSlotIndex(menuSlotIndex)
                || menuSlotIndex == weaponLoadout.getActiveInventorySlot()) {
            return ItemStack.EMPTY;
        }
        // The hand and quick cards obey the ordinary Shift+ЛКМ expectation: the
        // stack leaves the card for the backpack. A drawn item is not in its
        // empty card but in the tracked hand cell, so that case is handled
        // before the generic slot move below.
        if (isNonWeaponLoadoutMenuSlot(menuSlotIndex)) {
            return quickMoveQuickSlot(player, menuSlotIndex - PRIMARY_WEAPON_SLOT);
        }

        Slot slot = slots.get(menuSlotIndex);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }

        ItemStack source = slot.getItem();
        ItemStack moved = source.copy();
        if (menuSlotIndex == ARTEFACT_CONTAINER_SLOT) {
            if (!canEditArtefactEquipment()) return ItemStack.EMPTY;
            BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(moved));
            if (insertion == null) {
                openItemResult = InventoryOpenableItem.Result.BACKPACK_FULL.ordinal();
                return ItemStack.EMPTY;
            }
            insertion.commit(player);
            slot.set(ItemStack.EMPTY);
            return moved;
        }
        if (menuSlotIndex < PLAYER_SLOT_COUNT && !hasLootContainer()) {
            if (source.getItem() instanceof ArtefactContainerItem) {
                return equipFromInventory(player, menuSlotIndex, ARTEFACT_CONTAINER_SLOT) ? moved : ItemStack.EMPTY;
            }
            int equipTarget = quickEquipTarget(source);
            if (equipTarget >= 0) {
                return equipFromInventory(player, menuSlotIndex, equipTarget) ? moved : ItemStack.EMPTY;
            }
        }
        if (menuSlotIndex < PLAYER_SLOT_COUNT) {
            // An open container is the only shift-click destination. If it
            // cannot accept the stack, leave it in the backpack.
            int targetStart = hasLootContainer() ? LOOT_SLOT_START : ARMOR_SLOT_START;
            int targetEnd = hasLootContainer() ? getTotalMenuSlotCount() : MENU_SLOT_COUNT;
            boolean handWasEmpty = weaponLoadout.getItem(ProjectYWeaponLoadout.HAND_SLOT).isEmpty()
                    && weaponLoadout.getActiveSlot() != ProjectYWeaponLoadout.HAND_SLOT;
            if (!moveItemStackTo(source, targetStart, targetEnd, false)) {
                return ItemStack.EMPTY;
            }
            if (!hasLootContainer() && handWasEmpty
                    && !weaponLoadout.getItem(ProjectYWeaponLoadout.HAND_SLOT).isEmpty()) {
                weaponLoadout.drawToMainHand(player, ProjectYWeaponLoadout.HAND_SLOT);
                syncHandMutation(player);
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
        slot.onTake(player, isLootSlot(menuSlotIndex)
                ? moved.copyWithCount(moved.getCount() - source.getCount()) : source);
        return moved;
    }

    /**
     * Shift+ЛКМ on a quick card. A stored stack follows vanilla shift-click
     * rules; a drawn stack is stowed out of its tracked hand cell so the card
     * and the physical hand never keep a second copy.
     */
    private ItemStack quickMoveQuickSlot(Player player, int loadoutSlot) {
        if (weaponLoadout.getActiveSlot() != loadoutSlot) {
            Slot slot = slots.get(PRIMARY_WEAPON_SLOT + loadoutSlot);
            if (!slot.hasItem()) {
                return ItemStack.EMPTY;
            }
            ItemStack source = slot.getItem();
            ItemStack moved = source.copy();
            if (!moveItemStackTo(source, 0, PLAYER_SLOT_COUNT, false)) {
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

        ItemStack live = weaponLoadout.takeForMenu(player, loadoutSlot);
        if (live.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack moved = live.copy();
        if (!moveItemStackTo(live, 0, PLAYER_SLOT_COUNT, false)) {
            // A full backpack must not consume the item or leave it in the
            // hand cell as an ordinary hotbar stack: restore the card exactly.
            weaponLoadout.setItem(loadoutSlot, moved);
            weaponLoadout.drawToMainHand(player, loadoutSlot);
            return ItemStack.EMPTY;
        }
        if (!live.isEmpty()) {
            // Room for only part of a stack: keep the remainder assigned to
            // the card, with the hand cell already emptied.
            weaponLoadout.setItem(loadoutSlot, live);
        }
        return moved.copyWithCount(moved.getCount() - live.getCount());
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        openItemResult = 0;
        artefactResult = 0;
        // The live gun is represented by its equipment card. Do not expose its
        // backing hotbar cell as a second draggable/clickable source.
        if (slotId == weaponLoadout.getActiveInventorySlot()) {
            return;
        }
        if (slotId == ARTEFACT_CONTAINER_SLOT) {
            if (!player.level().isClientSide && clickType == ClickType.QUICK_MOVE) {
                quickMoveStack(player, slotId);
                broadcastChanges();
            }
            return;
        }
        if (loadoutTargetMenuSlot(slotId)) {
            if (clickType == ClickType.QUICK_MOVE) {
                // The server packet path enters this override instead of
                // AbstractContainerMenu#doClick, so Shift+ЛКМ must be routed
                // here explicitly. The client stays untouched to keep the
                // authoritative server stack as the only quick-slot source.
                if (!player.level().isClientSide && isNonWeaponLoadoutMenuSlot(slotId)) {
                    quickMoveStack(player, slotId);
                    broadcastChanges();
                    syncHandMutation(player);
                }
                return;
            }
            if (clickType == ClickType.SWAP) {
                if (button >= 0 && button < ProjectYWeaponLoadout.HOTKEY_SLOT_COUNT) {
                    // Vanilla SWAP sends the pressed hotbar index; only 1-3
                    // (primary, secondary, hand) remain active hotkeys.
                    weaponLoadout.drawToMainHand(player, button);
                    broadcastChanges();
                    syncHandMutation(player);
                }
                // Never let vanilla hotbar swapping move a loadout item
                // into the player's ordinary inventory.
                return;
            }
            if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                handleLoadoutPickup(slotId - PRIMARY_WEAPON_SLOT, player);
                broadcastChanges();
                syncHandMutation(player);
                return;
            }
            return;
        }
        // A stack thrown straight from a loot slot is still on the ground.
        throwingLoot = clickType == ClickType.THROW;
        try {
            super.clicked(slotId, button, clickType, player);
        } finally {
            throwingLoot = false;
        }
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

    private final class ArtefactEquipmentSlot extends Slot {
        ArtefactEquipmentSlot(ArtefactEquipment equipment) { super(equipment, 0, 0, 0); }

        @Override public boolean mayPlace(ItemStack stack) {
            return canEditArtefactEquipment() && stack.getItem() instanceof ArtefactContainerItem
                    && !RaidLootTracker.hasLootMark(stack);
        }

        @Override public boolean mayPickup(Player player) { return canEditArtefactEquipment(); }
        @Override public int getMaxStackSize() { return 1; }
    }

    private static final class NvgSlot extends Slot {
        private NvgSlot(ProjectYNvgStorage nvgStorage) {
            super(nvgStorage, ProjectYNvgStorage.SLOT, 0, 0);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return ProjectYNvgStorage.isHeadDevice(stack);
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
        if (loadoutSlot == ProjectYWeaponLoadout.HAND_SLOT) {
            weaponLoadout.drawToMainHand(player, ProjectYWeaponLoadout.HAND_SLOT);
        }
    }

    private void syncHandMutation(Player player) {
        if (!player.level().isClientSide && player instanceof ServerPlayer serverPlayer) {
            if (serverPlayer.containerMenu != serverPlayer.inventoryMenu) {
                serverPlayer.inventoryMenu.broadcastChanges();
            }
            WeaponLoadoutSync.syncPlayer(serverPlayer);
        }
    }

    /** True for every active-slot menu id: two weapon cards, hand and quick slots. */
    private static boolean loadoutTargetMenuSlot(int slotId) {
        return slotId >= PRIMARY_WEAPON_SLOT && slotId < ARTEFACT_CONTAINER_SLOT;
    }

    /** True for the hand card and the seven quick cards after the two weapon cards. */
    private static boolean isNonWeaponLoadoutMenuSlot(int slotId) {
        return slotId >= HAND_SLOT && slotId < ARTEFACT_CONTAINER_SLOT;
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
        int size = Math.max(0, Math.min(LootGridLayout.MAX_CAPACITY, data.readVarInt()));
        BlockPos position = data.readBlockPos();
        Component title = data.readComponent();
        boolean searched = data.readBoolean();
        boolean skinning = data.isReadable() && data.readBoolean();
        LootNpcIdentity identity = LootNpcIdentity.readOptional(data);
        LootContainerKind kind = data.isReadable()
                ? LootContainerKind.fromWire(data.readVarInt())
                : LootContainerKind.derive(skinning, identity);
        com.raidpack.decor.CrateFilter filter = data.isReadable()
                ? com.raidpack.decor.CrateFilter.fromWire(data.readVarInt())
                : com.raidpack.decor.CrateFilter.NONE;
        Container container = filter == com.raidpack.decor.CrateFilter.NONE
                ? new SimpleContainer(size)
                : new SimpleContainer(size) {
                    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return filter.allows(stack); }
                };
        return new LootData(container, position, title, searched,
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
