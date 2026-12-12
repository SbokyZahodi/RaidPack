package com.raidpack.inventory;

import com.raidpack.inventory.ProjectYInventoryLayout.Placement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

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

        checkStablePlacement();
        checkStackMerging();
        checkLootPacking();

        System.out.println("Inventory sort packing: " + checks + " checks passed (no Minecraft started).");
    }

    private static void checkStablePlacement() {
        Map<Integer, InventoryItemSize> sizes = Map.of(
                0, new InventoryItemSize(3, 2),
                9, new InventoryItemSize(2, 2),
                35, new InventoryItemSize(1, 1));
        Map<Integer, Placement> saved = Map.of(9, new Placement(0, 0), 35, new Placement(9, 4));
        Map<Integer, Placement> added = ProjectYInventoryLayout.normalizeLayout(List.of(0, 9, 35), sizes, saved);
        check(saved.get(9).equals(added.get(9)), "new earlier slot cannot displace existing armor");
        check(saved.get(35).equals(added.get(35)), "manually placed last slot stays pinned");
        check(new Placement(2, 0).equals(added.get(0)), "new gun uses free space after reserved armor");
        assertNoOverlap(added, sizes);
        check(added.equals(ProjectYInventoryLayout.normalizeLayout(List.of(35, 9, 0), sizes, added)),
                "saved layout stays stable even with a different slot traversal order");
        check(added.equals(ProjectYInventoryLayout.normalizeLayout(List.of(0, 9, 35), sizes, added)),
                "repeated updates never repack existing icons");

        Map<Integer, Placement> removed = ProjectYInventoryLayout.normalizeLayout(List.of(0, 35), sizes, added);
        check(removed.get(0).equals(added.get(0)) && removed.get(35).equals(added.get(35)),
                "removing an item leaves other icons in place and retains the gap");
        Map<Integer, Placement> invalid = ProjectYInventoryLayout.normalizeLayout(List.of(0, 9, 35), sizes,
                Map.of(0, new Placement(-1, 0), 9, new Placement(0, 0), 35, new Placement(10, 4)));
        check(new Placement(0, 0).equals(invalid.get(9)), "invalid saved entries cannot steal valid positions");
        assertNoOverlap(invalid, sizes);
        assertInsideGrid(invalid, sizes);
        check(ProjectYInventoryLayout.normalizeLayout(List.of(), Map.of(), added).isEmpty(),
                "empty slots release saved positions");
    }

    private static final InventoryStackMerge.Access<TestStack> STACK_ACCESS = new InventoryStackMerge.Access<>() {
        public int count(TestStack stack) { return stack.count; }
        public int limit(TestStack stack) { return stack.limit; }
        public boolean compatible(TestStack first, TestStack second) {
            return first.item.equals(second.item) && first.tag.equals(second.tag);
        }
        public void setCount(TestStack stack, int count) { stack.count = count; }
        // The fixture carries no ownership of its own; the hook is implemented
        // only to satisfy the interface the production access uses.
        public void transfer(TestStack destination, TestStack incoming, int amount) {
        }
    };

    private static void checkStackMerging() {
        TestStack existing = new TestStack("medkit", "", 4, 16);
        TestStack incoming = new TestStack("medkit", "", 7, 16);
        List<TestStack> stacks = List.of(existing, incoming);
        check(InventoryStackMerge.merge(stacks, STACK_ACCESS), "pickup merges into an existing medical stack");
        check(existing.count == 11 && incoming.count == 0, "existing icon survives and the source empties");
        check(!InventoryStackMerge.merge(stacks, STACK_ACCESS), "merge is idempotent instead of bouncing counts back");

        TestStack first = new TestStack("painkiller", "", 14, 16);
        TestStack second = new TestStack("painkiller", "", 10, 16);
        TestStack third = new TestStack("painkiller", "", 9, 16);
        InventoryStackMerge.merge(List.of(first, second, third), STACK_ACCESS);
        check(first.count == 16 && second.count == 16 && third.count == 1,
                "overflow fills earlier stacks to the limit and preserves the remainder");

        TestStack plain = new TestStack("medkit", "", 4, 16);
        TestStack named = new TestStack("medkit", "custom-name", 4, 16);
        TestStack painkiller = new TestStack("painkiller", "", 4, 16);
        TestStack gun = new TestStack("gun", "", 1, 1);
        TestStack anotherGun = new TestStack("gun", "", 1, 1);
        check(!InventoryStackMerge.merge(List.of(plain, named, painkiller, gun, anotherGun), STACK_ACCESS),
                "different item data and nonstackable items remain separate");
        TestStack full = new TestStack("medkit", "", 16, 16);
        TestStack partial = new TestStack("medkit", "", 2, 16);
        check(!InventoryStackMerge.merge(List.of(full, partial), STACK_ACCESS),
                "a full destination must not be drained back into a later partial stack");

        Random random = new Random(93271);
        for (int trial = 0; trial < 100; trial++) {
            List<TestStack> randomStacks = new ArrayList<>();
            Map<String, Integer> before = new HashMap<>();
            for (int slot = 0; slot < 36; slot++) {
                TestStack stack = new TestStack("medical-" + random.nextInt(3), "tag-" + random.nextInt(2),
                        random.nextInt(17), 16);
                randomStacks.add(stack);
                before.merge(stack.item + stack.tag, stack.count, Integer::sum);
            }
            InventoryStackMerge.merge(randomStacks, STACK_ACCESS);
            Map<String, Integer> after = new HashMap<>();
            for (TestStack stack : randomStacks) {
                check(stack.count >= 0 && stack.count <= stack.limit, "merge respects stack limits");
                after.merge(stack.item + stack.tag, stack.count, Integer::sum);
            }
            check(before.equals(after), "merge preserves counts for each item and tag combination");
            check(!InventoryStackMerge.merge(randomStacks, STACK_ACCESS), "consolidated stacks stay stable");
        }
    }

    private static void checkLootPacking() {
        LootGridLayout oldCrate = LootGridLayout.pack(6,
                java.util.Collections.nCopies(27, new InventoryItemSize(1, 1)));
        check(oldCrate.hasSlotAt(2, 4) && !oldCrate.hasSlotAt(3, 4)
                && !oldCrate.hasSlotAt(5, 4), "padding after a full legacy crate is not a writable cell");
        LootGridLayout expandedCrate = LootGridLayout.pack(6,
                java.util.Collections.nCopies(30, new InventoryItemSize(1, 1)));
        check(expandedCrate.rows() == 5 && expandedCrate.hasSlotAt(5, 4),
                "all thirty cells in the expanded crate have backing slots");

        List<InventoryItemSize> crateSizes = new ArrayList<>(java.util.Collections.nCopies(30, null));
        crateSizes.set(0, new InventoryItemSize(1, 1));
        crateSizes.set(1, new InventoryItemSize(1, 1));
        crateSizes.set(2, new InventoryItemSize(1, 1));
        LootGridLayout beforeGun = LootGridLayout.pack(6, crateSizes);
        crateSizes.set(3, new InventoryItemSize(3, 2));
        LootGridLayout afterGun = LootGridLayout.pack(6, crateSizes);
        check(beforeGun.rows() == 5 && afterGun.rows() == 5 && !afterGun.hasOverflow(),
                "moving a 3x2 gun into the screenshot's crate cannot add a row");
        check(afterGun.slots().stream().filter(cell -> !cell.visible()).count() == 5,
                "gun consumes five additional empty cells instead of creating capacity");
        assertLootLayout(afterGun, crateSizes);

        List<InventoryItemSize> rifles = new ArrayList<>(java.util.Collections.nCopies(30, null));
        for (int slot = 0; slot < 5; slot++) rifles.set(slot, new InventoryItemSize(3, 2));
        check(!LootGridLayout.canInsert(6, rifles, 5, new InventoryItemSize(3, 2)),
                "six rifles cannot occupy thirty cells");
        // Even below the area budget, the rectangular footprint must fit.
        List<InventoryItemSize> fragmented = new ArrayList<>(java.util.Collections.nCopies(12, null));
        fragmented.set(0, new InventoryItemSize(4, 2));
        check(!LootGridLayout.canInsert(6, fragmented, 1, new InventoryItemSize(3, 1)),
                "four free cells in a two-column strip cannot accept a three-column item");
        check(LootGridLayout.canInsert(6, fragmented, 1, new InventoryItemSize(2, 2)),
                "matching free rectangle accepts armor");

        List<InventoryItemSize> mixed = new ArrayList<>();
        mixed.add(null);
        mixed.add(new InventoryItemSize(2, 2));
        mixed.add(new InventoryItemSize(3, 2));
        mixed.add(new InventoryItemSize(1, 1));
        LootGridLayout layout = LootGridLayout.pack(6, mixed);
        check(layout.hasOverflow(), "eleven occupied cells cannot fit a four-cell container");
        check(layout.slots().get(2).equals(new LootGridLayout.Cell(0, 2, 3, 2)),
                "larger rifle packs first in overflow");
        check(layout.slots().get(1).equals(new LootGridLayout.Cell(3, 2, 2, 2)),
                "old armor remains withdrawable next to rifle in overflow");
        assertLootLayout(layout, mixed);

        // Gun-cabinet scenario: small items in early backing slots must not
        // fragment rifles and armor into staggered rows with trapped holes.
        List<InventoryItemSize> cabinet = new ArrayList<>(java.util.Collections.nCopies(36, null));
        cabinet.set(0, new InventoryItemSize(1, 1));
        cabinet.set(1, new InventoryItemSize(1, 1));
        cabinet.set(2, new InventoryItemSize(3, 2));
        cabinet.set(3, new InventoryItemSize(2, 2));
        cabinet.set(4, new InventoryItemSize(2, 2));
        cabinet.set(5, new InventoryItemSize(2, 2));
        cabinet.set(6, new InventoryItemSize(3, 2));
        cabinet.set(7, new InventoryItemSize(2, 2));
        LootGridLayout packedCabinet = LootGridLayout.pack(6, cabinet);
        check(!packedCabinet.hasOverflow(), "gun cabinet fits without overflow");
        check(packedCabinet.slots().get(2).equals(new LootGridLayout.Cell(0, 0, 3, 2)),
                "first rifle takes top-left");
        check(packedCabinet.slots().get(6).equals(new LootGridLayout.Cell(3, 0, 3, 2)),
                "second rifle pairs beside the first rifle in the top row");
        check(packedCabinet.slots().get(3).equals(new LootGridLayout.Cell(0, 2, 2, 2))
                        && packedCabinet.slots().get(4).equals(new LootGridLayout.Cell(2, 2, 2, 2))
                        && packedCabinet.slots().get(5).equals(new LootGridLayout.Cell(4, 2, 2, 2)),
                "first three armors fill row 2-3 cleanly with zero holes");
        check(packedCabinet.slots().get(7).equals(new LootGridLayout.Cell(0, 4, 2, 2)),
                "fourth armor starts row 4-5 cleanly");
        check(packedCabinet.slots().get(0).equals(new LootGridLayout.Cell(2, 4, 1, 1))
                        && packedCabinet.slots().get(1).equals(new LootGridLayout.Cell(3, 4, 1, 1)),
                "small items follow large gear instead of leaving holes above");
        assertLootLayout(packedCabinet, cabinet);

        // Size-first packing prevents early 1x1 slots from blocking a rifle.
        List<InventoryItemSize> dense = new ArrayList<>(java.util.Collections.nCopies(30, null));
        dense.set(0, new InventoryItemSize(1, 1));
        dense.set(1, new InventoryItemSize(1, 1));
        dense.set(2, new InventoryItemSize(3, 2));
        dense.set(3, new InventoryItemSize(2, 2));
        dense.set(4, new InventoryItemSize(2, 2));
        check(LootGridLayout.canInsert(6, dense, 5, new InventoryItemSize(3, 2)),
                "two early small items cannot block a second rifle when space allows it");

        checkSortKeyOrder();

        List<InventoryItemSize> full = java.util.Collections.nCopies(54, new InventoryItemSize(4, 4));
        LootGridLayout large = LootGridLayout.pack(6, full);
        assertLootLayout(large, full);
        check(large.hasOverflow() && large.rows() >= 216,
                "overfilled existing loot stays visible for recovery without dropping stacks");

        Random random = new Random(54132);
        for (int trial = 0; trial < 100; trial++) {
            List<InventoryItemSize> sizes = new ArrayList<>();
            for (int slot = 0; slot < 54; slot++) {
                sizes.add(random.nextBoolean() ? null
                        : new InventoryItemSize(1 + random.nextInt(4), 1 + random.nextInt(4)));
            }
            for (int columns = 4; columns <= 6; columns++) {
                LootGridLayout packed = LootGridLayout.pack(columns, sizes);
                assertLootLayout(packed, sizes);
                check(packed.equals(LootGridLayout.pack(columns, sizes)), "loot packing is deterministic");
            }
        }
        check(LootGridLayout.pack(3, List.of()).rows() == 1, "empty loot keeps one grid row");
    }

    private static void checkSortKeyOrder() {
        var rifle = new InventoryItemOrder.SortKey(new InventoryItemSize(3, 2),
                InventoryItemOrder.Category.WEAPON, 0, 0, "tacz:m4a1", 30, 1, 1, 1, "");
        var rifleEmpty = new InventoryItemOrder.SortKey(new InventoryItemSize(3, 2),
                InventoryItemOrder.Category.WEAPON, 0, 0, "tacz:m4a1", 0, 1, 1, 1, "");
        var otherRifle = new InventoryItemOrder.SortKey(new InventoryItemSize(3, 2),
                InventoryItemOrder.Category.WEAPON, 0, 0, "tacz:scar_l", 20, 1, 1, 1, "");
        var armorFresh = new InventoryItemOrder.SortKey(new InventoryItemSize(2, 2),
                InventoryItemOrder.Category.ARMOR, 0, 3, "berill", 0, 91, 100, 1, "");
        var armorWorn = new InventoryItemOrder.SortKey(new InventoryItemSize(2, 2),
                InventoryItemOrder.Category.ARMOR, 0, 3, "berill", 0, 41, 100, 1, "");
        var ammoBig = new InventoryItemOrder.SortKey(new InventoryItemSize(1, 1),
                InventoryItemOrder.Category.AMMO, 0, 0, "tacz:556x45", 0, 1, 1, 300, "");
        var ammoSmall = new InventoryItemOrder.SortKey(new InventoryItemSize(1, 1),
                InventoryItemOrder.Category.AMMO, 0, 0, "tacz:556x45", 0, 1, 1, 60, "");
        var med = new InventoryItemOrder.SortKey(new InventoryItemSize(1, 1),
                InventoryItemOrder.Category.MEDICAL, 0, 0, "raidpack:medkit", 0, 1, 1, 2, "");
        var food = new InventoryItemOrder.SortKey(new InventoryItemSize(1, 1),
                InventoryItemOrder.Category.FOOD, 0, 0, "raidpack:canned_food", 0, 1, 1, 6, "");
        var loot = new InventoryItemOrder.SortKey(new InventoryItemSize(1, 1),
                InventoryItemOrder.Category.TRADE_LOOT, 0, 0, "raidpack:wire", 0, 1, 1, 4, "");

        check(rifle.compareTo(rifleEmpty) < 0, "loaded rifle sorts before empty copy of the same model");
        check(rifleEmpty.compareTo(otherRifle) < 0, "same rifle model stays grouped regardless of loaded ammo");
        check(otherRifle.compareTo(armorFresh) < 0, "3x2 rifles sort before 2x2 armor");
        check(armorFresh.compareTo(armorWorn) < 0, "healthier armor sorts before worn armor of the same suit");
        check(armorWorn.compareTo(ammoBig) < 0, "2x2 armor sorts before 1x1 items");
        check(ammoBig.compareTo(ammoSmall) < 0, "larger ammo stack sorts before smaller stack of same caliber");
        check(ammoSmall.compareTo(med) < 0, "ammo sorts before medicine");
        check(med.compareTo(food) < 0, "medicine sorts before food");
        check(food.compareTo(loot) < 0, "food sorts before trade loot");
        check(InventoryItemOrder.compareSize(new InventoryItemSize(2, 2), new InventoryItemSize(4, 1)) < 0,
                "taller footprint sorts before equal-area flat strip");
    }

    private static void assertLootLayout(LootGridLayout layout, List<InventoryItemSize> sizes) {
        check(layout.slots().size() == sizes.size(), "all backing slots remain addressable");
        boolean[][] occupied = new boolean[layout.rows()][layout.columns()];
        for (int slot = 0; slot < sizes.size(); slot++) {
            InventoryItemSize size = sizes.get(slot);
            LootGridLayout.Cell cell = layout.slots().get(slot);
            if (!cell.visible()) {
                check(size == null, "only surplus empty backing slots may be hidden");
                continue;
            }
            check(cell.width() == (size == null ? 1 : size.width())
                    && cell.height() == (size == null ? 1 : size.height()), "loot footprint preserved");
            check(cell.x() >= 0 && cell.x() + cell.width() <= layout.columns()
                    && cell.y() >= 0 && cell.y() + cell.height() <= layout.rows(), "loot fits grid");
            for (int y = cell.y(); y < cell.y() + cell.height(); y++) {
                for (int x = cell.x(); x < cell.x() + cell.width(); x++) {
                    if (y < layout.capacityRows()) {
                        check(y * layout.columns() + x < sizes.size(), "last-row padding cannot add capacity");
                    } else {
                        check(size != null && y > layout.capacityRows(), "overflow has items only after its label row");
                    }
                    check(!occupied[y][x], "loot cards and empty backing slots never overlap");
                    occupied[y][x] = true;
                }
            }
        }
        if (!layout.hasOverflow()) {
            int drawnCells = 0;
            for (boolean[] row : occupied) for (boolean cell : row) if (cell) drawnCells++;
            check(drawnCells == sizes.size(), "valid containers retain exactly their fixed cell capacity");
        }
    }

    private static final class TestStack {
        final String item;
        final String tag;
        final int limit;
        int count;

        TestStack(String item, String tag, int count, int limit) {
            this.item = item;
            this.tag = tag;
            this.count = count;
            this.limit = limit;
        }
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
