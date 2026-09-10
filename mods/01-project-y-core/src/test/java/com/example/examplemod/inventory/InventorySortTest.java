package com.example.examplemod.inventory;

import com.example.examplemod.inventory.ProjectYInventoryLayout.Placement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Framework-free regression check for the backpack sorting packer.
 * Deliberately pure: no Minecraft bootstrap, only grid coordinates.
 */
public final class InventorySortTest {
    private static int checks;

    private InventorySortTest() {
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        check(ProjectYInventoryLayout.packInOrder(List.of(), Map.of()).isEmpty(),
                "empty order packs to empty layout");

        Map<Integer, Placement> single = ProjectYInventoryLayout.packInOrder(
                List.of(5), Map.of(5, new InventoryItemSize(1, 1)));
        check(new Placement(0, 0).equals(single.get(5)), "first 1x1 lands at origin");

        Map<Integer, InventoryItemSize> bigThenSmall = Map.of(
                7, new InventoryItemSize(2, 2),
                3, new InventoryItemSize(1, 1));
        Map<Integer, Placement> packed = ProjectYInventoryLayout.packInOrder(
                List.of(7, 3), bigThenSmall);
        check(new Placement(0, 0).equals(packed.get(7)), "2x2 keeps the origin");
        check(new Placement(2, 0).equals(packed.get(3)), "1x1 follows the 2x2 footprint");
        assertNoOverlap(packed, bigThenSmall);

        // Row wrap: ten 1x1 fill the first row, the eleventh starts the second.
        List<Integer> row = new ArrayList<>();
        Map<Integer, InventoryItemSize> rowSizes = new HashMap<>();
        for (int slot = 0; slot < 11; slot++) {
            row.add(slot);
            rowSizes.put(slot, new InventoryItemSize(1, 1));
        }
        Map<Integer, Placement> rowPacked =
                ProjectYInventoryLayout.packInOrder(row, rowSizes);
        check(rowPacked.size() == 11, "eleven 1x1 all fit");
        check(new Placement(9, 0).equals(rowPacked.get(9)), "tenth cell ends the first row");
        check(new Placement(0, 1).equals(rowPacked.get(10)), "eleventh cell wraps to row 1");
        assertNoOverlap(rowPacked, rowSizes);

        // Order is honoured: placements follow the requested slot order.
        Map<Integer, InventoryItemSize> orderSizes = Map.of(
                9, new InventoryItemSize(1, 1),
                1, new InventoryItemSize(1, 1),
                4, new InventoryItemSize(1, 1));
        Map<Integer, Placement> orderPacked =
                ProjectYInventoryLayout.packInOrder(List.of(9, 1, 4), orderSizes);
        check(new Placement(0, 0).equals(orderPacked.get(9)), "first ordered slot takes origin");
        check(new Placement(1, 0).equals(orderPacked.get(1)), "second ordered slot follows");
        check(new Placement(2, 0).equals(orderPacked.get(4)), "third ordered slot follows");

        // Overflow: the 10x5 grid holds exactly 50 cells; extras are skipped.
        List<Integer> many = new ArrayList<>();
        Map<Integer, InventoryItemSize> manySizes = new HashMap<>();
        for (int slot = 0; slot < 52; slot++) {
            many.add(slot);
            manySizes.put(slot, new InventoryItemSize(1, 1));
        }
        Map<Integer, Placement> manyPacked =
                ProjectYInventoryLayout.packInOrder(many, manySizes);
        check(manyPacked.size() == 50, "grid overflows are skipped, 50 cells max");
        assertNoOverlap(manyPacked, manySizes);
        assertInsideGrid(manyPacked, manySizes);

        System.out.println("Inventory sort packing: " + checks + " checks passed (no Minecraft started).");
    }

    private static void assertNoOverlap(Map<Integer, Placement> layout,
                                        Map<Integer, InventoryItemSize> sizes) {
        boolean[][] occupied =
                new boolean[ProjectYInventoryLayout.ROWS][ProjectYInventoryLayout.COLUMNS];
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            InventoryItemSize size = sizes.get(entry.getKey());
            Placement placement = entry.getValue();
            check(size != null, "packed slot has a size: " + entry.getKey());
            for (int y = placement.y(); y < placement.y() + size.height(); y++) {
                for (int x = placement.x(); x < placement.x() + size.width(); x++) {
                    check(y >= 0 && y < ProjectYInventoryLayout.ROWS
                            && x >= 0 && x < ProjectYInventoryLayout.COLUMNS,
                            "placement inside grid: slot " + entry.getKey());
                    check(!occupied[y][x], "no overlap at cell " + x + "," + y);
                    occupied[y][x] = true;
                }
            }
        }
    }

    private static void assertInsideGrid(Map<Integer, Placement> layout,
                                         Map<Integer, InventoryItemSize> sizes) {
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            InventoryItemSize size = sizes.get(entry.getKey());
            Placement placement = entry.getValue();
            check(placement.x() >= 0 && placement.y() >= 0
                    && placement.x() + size.width() <= ProjectYInventoryLayout.COLUMNS
                    && placement.y() + size.height() <= ProjectYInventoryLayout.ROWS,
                    "placement fits grid: slot " + entry.getKey());
        }
    }
}
