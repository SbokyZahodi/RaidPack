package com.raidpack.trade;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncInventoryGridLayoutPacket;
import net.minecraft.server.level.ServerPlayer;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.phys.Vec3;

/**
 * Server-authoritative sell menu of the fence. Player slots mirror the
 * combined backpack; the next thirty slots form the sell staging area, where
 * {@code mayPlace} only accepts items listed in {@link ProjectYFenceCatalog}.
 * The screen owns the responsive layout and maps clicks back to these menu
 * slot ids through the vanilla container-click machinery.
 */
public final class ProjectYFenceMenu extends AbstractContainerMenu {
    public static final int PLAYER_SLOT_COUNT = ProjectYBackpackInventory.SLOT_COUNT;
    public static final int SELL_SLOT_COUNT = 30;
    public static final int SELL_SLOT_START = PLAYER_SLOT_COUNT;
    /** The buyer must stay within 8 blocks of the fence, squared. */
    private static final double MAX_FENCE_DISTANCE_SQR = 64.0D;

    private final Inventory playerInventory;
    private final SimpleContainer sellContainer;
    private final Vec3 fencePosition;
    private int clientRoubles;
    private int activeInventorySlot;
    private Map<Integer, ProjectYInventoryLayout.Placement> layout;

    public ProjectYFenceMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, new SimpleContainer(SELL_SLOT_COUNT),
                new FenceData(null, Map.of(), -1));
    }

    public ProjectYFenceMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, new SimpleContainer(SELL_SLOT_COUNT),
                readFenceData(data));
    }

    public static ProjectYFenceMenu server(int containerId, Inventory playerInventory,
                                           Vec3 fencePosition) {
        return new ProjectYFenceMenu(containerId, playerInventory,
                new SimpleContainer(SELL_SLOT_COUNT), new FenceData(fencePosition,
                        ProjectYInventoryLayout.loadFor(playerInventory.player),
                        ProjectYWeaponLoadout.loadFor(playerInventory.player).getActiveInventorySlot()));
    }

    private ProjectYFenceMenu(int containerId, Inventory playerInventory,
                              SimpleContainer sellContainer, FenceData data) {
        super(ExampleMod.FENCE_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.sellContainer = sellContainer;
        this.fencePosition = data.position();
        this.layout = Map.copyOf(data.layout());
        this.activeInventorySlot = data.activeInventorySlot();

        // Positions are intentionally neutral. ProjectYFenceScreen owns the
        // responsive layout and maps clicks back to these menu slot ids.
        for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
            addSlot(new ProjectYInventoryMenu.BackpackSlot(
                    ProjectYBackpackInventory.of(playerInventory.player), slot));
        }
        for (int slot = 0; slot < SELL_SLOT_COUNT; slot++) {
            addSlot(new SellSlot(sellContainer, slot));
        }
        // Live wallet readout: the server side reports the real currency
        // value, the client side only caches the last synced figure so its
        // own broadcastChanges pass cannot echo a bogus balance back.
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return playerInventory.player.level().isClientSide
                        ? ProjectYFenceMenu.this.clientRoubles
                        : ProjectYCurrency.getRoubles(playerInventory.player);
            }

            @Override
            public void set(int value) {
                ProjectYFenceMenu.this.clientRoubles = value;
            }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() {
                return playerInventory.player.level().isClientSide ? activeInventorySlot + 1
                        : ProjectYWeaponLoadout.loadFor(playerInventory.player).getActiveInventorySlot() + 1;
            }
            @Override public void set(int value) { activeInventorySlot = value - 1; }
        });
    }

    public Map<Integer, ProjectYInventoryLayout.Placement> getLayout() { return layout; }
    public void applyLayout(Map<Integer, ProjectYInventoryLayout.Placement> updated) { layout = Map.copyOf(updated); }
    public int getActiveInventorySlot() { return activeInventorySlot; }

    @Override
    public void broadcastChanges() {
        boolean changed = false;
        if (playerInventory.player instanceof ServerPlayer player) {
            var updated = ProjectYInventoryLayout.loadFor(player);
            changed = !layout.equals(updated);
            applyLayout(updated);
            activeInventorySlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        }
        super.broadcastChanges();
        if (changed && playerInventory.player instanceof ServerPlayer player) {
            ModNetworking.sendToPlayer(player, new SyncInventoryGridLayoutPacket(containerId, layout));
        }
    }

    /** Last rouble balance pushed to this menu (client display value). */
    public int getRoubles() {
        return clientRoubles;
    }

    /** Sell slots as seen by the screen for the projected payout. */
    public Container getSellContainer() {
        return sellContainer;
    }

    public int getSellSlotStart() {
        return SELL_SLOT_START;
    }

    /** Sells everything staged in the sell area. Server-side only. */
    public int sellAll(Player player) {
        if (player.level().isClientSide) {
            return 0;
        }
        int payout = 0;
        for (int slot = 0; slot < SELL_SLOT_COUNT; slot++) {
            ItemStack stack = sellContainer.getItem(slot);
            if (!stack.isEmpty()) {
                payout += ProjectYFenceCatalog.priceFor(stack);
                sellContainer.setItem(slot, ItemStack.EMPTY);
            }
        }
        if (payout <= 0) {
            return 0;
        }
        ProjectYCurrency.addRoubles(player, payout);
        broadcastChanges();
        return payout;
    }

    /** Stages bulk-sellable backpack stacks (id 0) or returns all staged stacks (id 1). */
    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (player.level().isClientSide || !stillValid(player)) return false;
        if (buttonId == 0) {
            int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
            for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
                if (slot != activeSlot && ProjectYFenceCatalog.isBulkSellable(slots.get(slot).getItem())) {
                    quickMoveStack(player, slot);
                }
            }
            broadcastChanges();
            return true;
        }
        if (buttonId == 1) {
            boolean movedAny = false;
            for (int slot = 0; slot < SELL_SLOT_COUNT; slot++) {
                if (!sellContainer.getItem(slot).isEmpty()) {
                    ItemStack moved = quickMoveStack(player, SELL_SLOT_START + slot);
                    if (!moved.isEmpty()) {
                        movedAny = true;
                    }
                }
            }
            if (movedAny) {
                broadcastChanges();
            }
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack source = slot.getItem();
        ItemStack moved = source.copy();
        if (index >= SELL_SLOT_START) {
            if (!moveItemStackTo(source, 0, PLAYER_SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            // The catalog filter matches SellSlot.mayPlace so shift-click
            // cannot smuggle unsellable junk into the staging area.
            if (!ProjectYFenceCatalog.isSellable(source)
                    || !moveItemStackTo(source, SELL_SLOT_START,
                            SELL_SLOT_START + SELL_SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        }
        if (source.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return moved;
    }

    @Override
    public boolean stillValid(Player player) {
        if (player != playerInventory.player) {
            return false;
        }
        return fencePosition == null || player.distanceToSqr(
                fencePosition.x, fencePosition.y, fencePosition.z) <= MAX_FENCE_DISTANCE_SQR;
    }

    public Vec3 fencePosition() {
        return fencePosition;
    }

    @Override
    public void removed(Player player) {
        if (!player.level().isClientSide) {
            // Closing without selling hands the staged loot back instead of
            // silently pocketing it.
            for (int slot = 0; slot < SELL_SLOT_COUNT; slot++) {
                ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(
                        player.getInventory(), sellContainer.removeItemNoUpdate(slot));
                if (!remainder.isEmpty()) player.drop(remainder, false);
            }
            if (player instanceof ServerPlayer serverPlayer && fencePosition != null) {
                TraderTrade.notifyFenceClose(serverPlayer, fencePosition);
            }
        }
        super.removed(player);
    }

    private static FenceData readFenceData(FriendlyByteBuf data) {
        if (!data.isReadable()) {
            return new FenceData(null, Map.of(), -1);
        }
        Vec3 position = new Vec3(data.readDouble(), data.readDouble(), data.readDouble());
        return new FenceData(position, ProjectYInventoryLayout.read(data), data.readVarInt() - 1);
    }

    private record FenceData(Vec3 position, Map<Integer, ProjectYInventoryLayout.Placement> layout,
                             int activeInventorySlot) {}

    private static final class SellSlot extends Slot {
        private SellSlot(Container container, int index) {
            super(container, index, 0, 0);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return ProjectYFenceCatalog.isSellable(stack);
        }
    }
}
