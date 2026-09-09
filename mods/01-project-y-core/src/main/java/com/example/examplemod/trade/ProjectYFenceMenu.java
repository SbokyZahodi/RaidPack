package com.example.examplemod.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYCurrency;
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
 * Server-authoritative sell menu of the fence. Slots 0-35 mirror the
 * vanilla player inventory; slots 36-44 form the sell staging area, where
 * {@code mayPlace} only accepts items listed in {@link ProjectYFenceCatalog}.
 * The screen owns the responsive layout and maps clicks back to these menu
 * slot ids through the vanilla container-click machinery.
 */
public final class ProjectYFenceMenu extends AbstractContainerMenu {
    public static final int PLAYER_SLOT_COUNT = 36;
    public static final int SELL_SLOT_COUNT = 9;
    public static final int SELL_SLOT_START = PLAYER_SLOT_COUNT;
    /** The buyer must stay within 8 blocks of the fence, squared. */
    private static final double MAX_FENCE_DISTANCE_SQR = 64.0D;

    private final Inventory playerInventory;
    private final SimpleContainer sellContainer;
    private final Vec3 fencePosition;
    private int clientRoubles;

    public ProjectYFenceMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, new SimpleContainer(SELL_SLOT_COUNT), null);
    }

    public ProjectYFenceMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, new SimpleContainer(SELL_SLOT_COUNT),
                readFencePosition(data));
    }

    public static ProjectYFenceMenu server(int containerId, Inventory playerInventory,
                                           Vec3 fencePosition) {
        return new ProjectYFenceMenu(containerId, playerInventory,
                new SimpleContainer(SELL_SLOT_COUNT), fencePosition);
    }

    private ProjectYFenceMenu(int containerId, Inventory playerInventory,
                              SimpleContainer sellContainer, Vec3 fencePosition) {
        super(ExampleMod.FENCE_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.sellContainer = sellContainer;
        this.fencePosition = fencePosition;

        // Positions are intentionally neutral. ProjectYFenceScreen owns the
        // responsive layout and maps clicks back to these menu slot ids.
        for (int slot = 0; slot < PLAYER_SLOT_COUNT; slot++) {
            addSlot(new Slot(playerInventory, slot, 0, 0));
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

    @Override
    public void removed(Player player) {
        if (!player.level().isClientSide) {
            // Closing without selling hands the staged loot back instead of
            // silently pocketing it.
            clearContainer(player, sellContainer);
        }
        super.removed(player);
    }

    private static Vec3 readFencePosition(FriendlyByteBuf data) {
        if (!data.isReadable()) {
            return null;
        }
        return new Vec3(data.readDouble(), data.readDouble(), data.readDouble());
    }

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
