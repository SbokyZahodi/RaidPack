package com.raidpack.inventory;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Offline registry and slot checks; no client, server or world is launched. */
public final class LootContainerSlotTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        LootGridLayout large = LootGridLayout.pack(LootGridLayout.COLUMNS,
                java.util.Collections.nCopies(LootGridLayout.MAX_CAPACITY, null));
        LootGridLayout.Cell last = large.slots().get(LootGridLayout.MAX_CAPACITY - 1);
        require(large.capacityRows() == 24 && last.visible() && last.x() == 5 && last.y() == 23,
                "144-cell container places its last cell in the twenty-fourth row");

        SimpleContainer crate = new SimpleContainer(30);
        ItemStack rifle = sized(3, 2);
        require(new LootContainerSlot(crate, 0).mayPlace(rifle), "empty crate accepts a rifle");
        crate.setItem(0, rifle);
        for (int slot = 1; slot <= 24; slot++) crate.setItem(slot, new ItemStack(Items.STONE, 32));
        LootContainerSlot empty = new LootContainerSlot(crate, 25);
        require(!empty.mayPlace(new ItemStack(Items.STONE)), "full cell area rejects even a small stack in an empty backing slot");
        require(!empty.mayPlace(rifle), "full cell area rejects shift-click's large stack");
        require(new LootContainerSlot(crate, 1).mayPlace(new ItemStack(Items.STONE)), "compatible partial stack can still merge");
        require(!new LootContainerSlot(crate, 1).mayPlace(sized(2, 2)), "cursor swap cannot enlarge an occupied footprint past capacity");
        require(new LootContainerSlot(crate, 0).mayPlace(new ItemStack(Items.STONE)), "smaller replacement releases cells");
        TransferFixture transfer = new TransferFixture(crate);
        ItemStack rejected = new ItemStack(Items.DIRT, 4);
        require(!transfer.move(rejected) && rejected.getCount() == 4,
                "vanilla shift-click leaves rejected source count unchanged");
        ItemStack merging = new ItemStack(Items.STONE, 7);
        require(transfer.move(merging) && merging.isEmpty() && crate.getItem(1).getCount() == 39,
                "vanilla shift-click merges a compatible stack while cell capacity is full");
        crate.removeItemNoUpdate(24);
        require(empty.mayPlace(new ItemStack(Items.STONE)), "withdrawing a small stack releases exactly enough room for one new stack");
        require(!empty.mayPlace(sized(2, 1)), "one released cell cannot fit a two-cell item");
        ItemStack accepted = new ItemStack(Items.DIRT, 4);
        require(transfer.move(accepted) && accepted.isEmpty() && crate.getItem(24).getCount() == 4,
                "vanilla shift-click uses the released cell and conserves item count");

        SimpleContainer overflow = new SimpleContainer(30);
        for (int slot = 0; slot < 30; slot++) overflow.setItem(slot, sized(4, 4));
        List<InventoryItemSize> sizes = new ArrayList<>();
        for (int slot = 0; slot < 30; slot++) sizes.add(InventoryItemSize.resolve(overflow.getItem(slot)));
        LootGridLayout packed = LootGridLayout.pack(LootGridLayout.COLUMNS, sizes);
        require(packed.hasOverflow() && packed.slots().stream().allMatch(LootGridLayout.Cell::visible),
                "all existing overfilled items remain visible and addressable");
        require(new LootContainerSlot(overflow, 29).mayPlace(sized(4, 4)), "compatible merge adds no cells even in old overflow");
        require(!new LootContainerSlot(overflow, 29).mayPlace(new ItemStack(Items.DIRT)), "old overflow cannot grant new admission capacity");
        require(new LootContainerSlot(overflow, 29).mayPickup(null), "overflow remains withdrawable");
        for (int slot = 0; slot < 30; slot++) require(overflow.getItem(slot).getCount() == 1,
                "admission and display never modify saved stacks");

        SimpleContainer restricted = new SimpleContainer(30) {
            @Override public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
        };
        require(!new LootContainerSlot(restricted, 0).mayPlace(new ItemStack(Items.STONE)), "underlying container restrictions remain enforced");

        // Live stack sorting in containers: larger items first, then category,
        // then healthier condition / larger stack count, while matching canInsert.
        List<ItemStack> liveStacks = new ArrayList<>(java.util.Collections.nCopies(18, ItemStack.EMPTY));
        liveStacks.set(0, new ItemStack(Items.STONE, 10));
        liveStacks.set(1, new ItemStack(Items.APPLE, 4));
        liveStacks.set(2, new ItemStack(Items.APPLE, 12));
        ItemStack wornArmor = new ItemStack(Items.IRON_CHESTPLATE);
        wornArmor.setDamageValue(120);
        ItemStack freshArmor = new ItemStack(Items.IRON_CHESTPLATE);
        freshArmor.setDamageValue(10);
        liveStacks.set(3, wornArmor);
        liveStacks.set(4, freshArmor);
        LootGridLayout stackLayout = LootGridLayout.packStacks(LootGridLayout.COLUMNS, liveStacks);
        require(stackLayout.slots().get(4).equals(new LootGridLayout.Cell(0, 0, 2, 2)),
                "healthier armor takes top-left before worn armor and small items");
        require(stackLayout.slots().get(3).equals(new LootGridLayout.Cell(2, 0, 2, 2)),
                "worn armor sits right beside healthier armor");
        require(stackLayout.slots().get(2).equals(new LootGridLayout.Cell(4, 0, 1, 1)),
                "food sorts before misc blocks, largest stack first");
        require(stackLayout.slots().get(1).equals(new LootGridLayout.Cell(5, 0, 1, 1)),
                "smaller food stack follows larger stack of the same food");
        require(stackLayout.slots().get(0).equals(new LootGridLayout.Cell(4, 1, 1, 1)),
                "misc block follows food without leaving trapped gaps");

        System.out.println("Loot slots: fixed capacity, footprint admission, replacement, merging, sorting and overflow recovery passed; no game launched.");
    }

    private static ItemStack sized(int width, int height) {
        ItemStack stack = new ItemStack(Items.STONE);
        stack.getOrCreateTag().putInt("project_y_size_w", width);
        stack.getOrCreateTag().putInt("project_y_size_h", height);
        return stack;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Runs only the vanilla transfer algorithm over isolated storage, without a player or UI. */
    private static final class TransferFixture extends AbstractContainerMenu {
        private TransferFixture(SimpleContainer container) {
            super(null, 0);
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                addSlot(new LootContainerSlot(container, slot));
            }
        }
        private boolean move(ItemStack stack) { return moveItemStackTo(stack, 0, slots.size(), false); }
        @Override public boolean stillValid(Player player) { return true; }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    }
}
