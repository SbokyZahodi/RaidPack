package com.example.examplemod.inventory;

import java.util.ArrayList;
import java.util.List;

/** Fixed-capacity container grid; indices always refer to the original menu slots. */
public record LootGridLayout(int columns, int rows, List<Cell> slots) {
    public static final int COLUMNS = 6;
    public static final int DEFAULT_CAPACITY = COLUMNS * 5;
    public static final int MAX_CAPACITY = 72;
    private static final Cell HIDDEN = new Cell(-1, -1, 0, 0);

    public record Cell(int x, int y, int width, int height) {
        public boolean visible() { return width > 0 && height > 0; }
    }

    public int capacityRows() {
        return Math.max(1, (slots.size() + columns - 1) / columns);
    }

    /** Existing overfilled loot stays withdrawable, but cannot enlarge admission capacity. */
    public boolean hasOverflow() {
        return rows > capacityRows();
    }

    /** Padding and packing holes have no backing inventory slot. */
    public boolean hasSlotAt(int x, int y) {
        for (Cell cell : slots) {
            if (x >= cell.x() && x < cell.x() + cell.width()
                    && y >= cell.y() && y < cell.y() + cell.height()) return true;
        }
        return false;
    }

    /**
     * Each backing slot grants one cell of capacity. Large items consume several
     * cells, leaving fewer visible empty slots. Unused backing slots are hidden.
     * Overflow contains only existing items, never writable empty cells.
     */
    public static LootGridLayout pack(int columns, List<InventoryItemSize> sizes) {
        if (columns < 1 || sizes.stream().anyMatch(size -> size != null && size.width() > columns)) {
            throw new IllegalArgumentException("Item footprint exceeds loot grid width");
        }
        int capacityRows = Math.max(1, (sizes.size() + columns - 1) / columns);
        int maxRows = capacityRows + 1
                + sizes.stream().mapToInt(size -> size == null ? 0 : size.height()).sum();
        boolean[][] occupied = new boolean[maxRows][columns];
        // Last-row padding is not extra capacity (e.g. a legacy 27-cell crate).
        for (int index = sizes.size(); index < capacityRows * columns; index++) {
            occupied[index / columns][index % columns] = true;
        }
        List<Cell> cells = new ArrayList<>(java.util.Collections.nCopies(sizes.size(), HIDDEN));
        int rows = capacityRows;
        for (int pass = 0; pass < 2; pass++) {
            for (int slot = 0; slot < sizes.size(); slot++) {
                InventoryItemSize size = sizes.get(slot);
                if ((size == null) != (pass == 1)) {
                    continue;
                }
                int width = size == null ? 1 : size.width();
                int height = size == null ? 1 : size.height();
                Cell cell = firstFree(occupied, width, height, 0, capacityRows);
                if (cell == null && size != null) {
                    // Keep incompatible old saves and generated loot intact.
                    cell = firstFree(occupied, width, height, capacityRows + 1, maxRows);
                }
                if (cell == null) continue;
                cells.set(slot, cell);
                rows = Math.max(rows, cell.y() + height);
                for (int y = cell.y(); y < cell.y() + height; y++) {
                    for (int x = cell.x(); x < cell.x() + width; x++) {
                        occupied[y][x] = true;
                    }
                }
            }
        }
        return new LootGridLayout(columns, rows, List.copyOf(cells));
    }

    public static boolean canInsert(int columns, List<InventoryItemSize> sizes,
                                    int targetSlot, InventoryItemSize incoming) {
        if (targetSlot < 0 || targetSlot >= sizes.size()) return false;
        List<InventoryItemSize> replacement = new ArrayList<>(sizes);
        replacement.set(targetSlot, incoming);
        return !pack(columns, replacement).hasOverflow();
    }

    private static Cell firstFree(boolean[][] occupied, int width, int height, int startRow, int endRow) {
        for (int y = startRow; y <= endRow - height; y++) {
            for (int x = 0; x <= occupied[0].length - width; x++) {
                boolean free = true;
                for (int dy = 0; dy < height && free; dy++) {
                    for (int dx = 0; dx < width; dx++) {
                        if (occupied[y + dy][x + dx]) {
                            free = false;
                            break;
                        }
                    }
                }
                if (free) {
                    return new Cell(x, y, width, height);
                }
            }
        }
        return null;
    }
}
