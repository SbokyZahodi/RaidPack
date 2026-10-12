package com.example.examplemod.inventory;

import java.util.ArrayList;
import java.util.List;

/** Visual container packing; indices always refer to the original menu slots. */
public record LootGridLayout(int columns, int rows, List<Cell> slots) {
    public record Cell(int x, int y, int width, int height) { }

    /** Null sizes are empty backing slots, placed after the actual items. */
    public static LootGridLayout pack(int columns, List<InventoryItemSize> sizes) {
        if (columns < 1 || sizes.stream().anyMatch(size -> size != null && size.width() > columns)) {
            throw new IllegalArgumentException("Item footprint exceeds loot grid width");
        }
        int maxRows = Math.max(1, sizes.stream().mapToInt(size -> size == null ? 1 : size.height()).sum());
        boolean[][] occupied = new boolean[maxRows][columns];
        List<Cell> cells = new ArrayList<>(java.util.Collections.nCopies(sizes.size(), null));
        int rows = Math.max(1, (sizes.size() + columns - 1) / columns);
        for (int pass = 0; pass < 2; pass++) {
            for (int slot = 0; slot < sizes.size(); slot++) {
                InventoryItemSize size = sizes.get(slot);
                if ((size == null) != (pass == 1)) {
                    continue;
                }
                int width = size == null ? 1 : size.width();
                int height = size == null ? 1 : size.height();
                Cell cell = firstFree(occupied, width, height);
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

    private static Cell firstFree(boolean[][] occupied, int width, int height) {
        for (int y = 0; y <= occupied.length - height; y++) {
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
        throw new IllegalStateException("Loot grid ran out of rows");
    }
}
