package com.example.examplemod.inventory;

import java.util.ArrayList;
import java.util.List;

/** Profile reveal-schedule checks; no client started. */
public final class LootSearchOrderTest {
    public static void main(String[] args) {
        List<InventoryItemSize> sizes = new ArrayList<>();
        for (int slot = 0; slot < 30; slot++) sizes.add(new InventoryItemSize(1, 1));
        LootGridLayout grid = LootGridLayout.pack(LootGridLayout.COLUMNS, sizes);
        require(grid.slots().size() == 30, "a full crate keeps thirty backing slots");

        require(LootContainerKind.CRATE.searchTicks(1) == 23, "crate profile length");
        require(LootContainerKind.BACKPACK.searchTicks(1) == 25, "backpack profile length");
        require(LootContainerKind.BODY.searchTicks(1) == 33, "body profile length");
        require(LootContainerKind.SAFE.searchTicks(1) == 36, "safe profile length");
        require(LootContainerKind.MUTANT.searchTicks(1) == 44, "mutant profile length");
        require(LootContainerKind.CRATE.searchTicks(0) == LootContainerKind.EMPTY_TICKS,
                "empty containers use the short beat");

        boolean[] loot = new boolean[30];
        loot[0] = loot[5] = loot[12] = loot[24] = true;
        LootSearchOrder wave = LootSearchOrder.plan(LootContainerKind.CRATE, grid, 23,
                slot -> loot[slot]);
        require(wave.itemCount() == 4, "only occupied cells are scheduled");
        require(wave.durationTicks() == 23, "the profile owns the window");
        require(wave.revealedCount(0) == 0, "nothing is visible before the first tick");
        require(wave.revealedCount(23) == 4, "the whole route is visible by the deadline");
        for (int slot = 0; slot < 30; slot++) {
            int tick = wave.revealTick(slot);
            if (loot[slot]) {
                require(tick >= 1 && tick < 23, "occupied cells reveal inside the window");
                require(!wave.isRevealed(slot, tick - 1) && wave.isRevealed(slot, tick),
                        "a cell appears exactly on its reveal tick");
            } else {
                require(tick == -1, "empty cells never reveal");
            }
        }
        require(wave.revealTick(0) < wave.revealTick(5), "the wave reads left to right");
        require(wave.revealTick(0) < wave.revealTick(24), "the wave also reads down the grid");

        LootSearchOrder repeated = LootSearchOrder.plan(LootContainerKind.CRATE, grid, 23,
                slot -> loot[slot]);
        for (int slot = 0; slot < 30; slot++) {
            require(repeated.revealTick(slot) == wave.revealTick(slot),
                    "the same container always reveals the same way");
        }

        // Bodies check the pockets before the bag.
        LootSearchOrder body = LootSearchOrder.plan(LootContainerKind.BODY, grid, 33,
                slot -> slot == 0 || slot == 24);
        require(body.revealTick(0) < 16, "the first body pass covers the pockets");
        require(body.revealTick(24) >= 16, "the second body pass covers the bag");
        require(body.revealTick(24) < 33, "the second pass finishes before the deadline");

        // Safes read column by column behind the scanner.
        LootSearchOrder safe = LootSearchOrder.plan(LootContainerKind.SAFE, grid, 36,
                slot -> slot == 0 || slot == 5);
        require(safe.revealTick(0) < safe.revealTick(5), "the safe scanner reads left to right");
        require(safe.revealTick(5) < 36, "the last safe column finishes inside the window");

        LootSearchOrder empty = LootSearchOrder.plan(LootContainerKind.CRATE, grid, 23,
                slot -> false);
        require(empty.itemCount() == 0 && empty.durationTicks() == LootContainerKind.EMPTY_TICKS,
                "an empty container gets a short confirmation beat");
        require(empty.revealedCount(99) == 0, "an empty container reveals nothing");

        // A 3x2 item is inspected once, as a single footprint.
        List<InventoryItemSize> large = new ArrayList<>(java.util.Collections.nCopies(30, null));
        large.set(0, new InventoryItemSize(3, 2));
        LootGridLayout packed = LootGridLayout.pack(LootGridLayout.COLUMNS, large);
        LootSearchOrder heavy = LootSearchOrder.plan(LootContainerKind.CRATE, packed, 23,
                slot -> slot == 0);
        require(heavy.itemCount() == 1, "a large item is one scheduled cell");
        require(heavy.revealTick(0) >= 1 && heavy.revealTick(0) < 23,
                "a large item stays inside the window");

        System.out.println("Loot search profiles: wave, two-pass, scanner, empty beat, "
                + "large footprints and deterministic pacing passed; no game started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
