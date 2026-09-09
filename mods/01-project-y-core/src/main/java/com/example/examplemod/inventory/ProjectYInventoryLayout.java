package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Persistent placement map for the backpack grid. Positions belong to the
 * vanilla inventory slot's current stack and are normalized only when an item
 * has no valid saved placement. The future extraction inventory can reuse the
 * same contract with its own slot ids.
 */
public final class ProjectYInventoryLayout {
    public static final int COLUMNS = 10;
    public static final int ROWS = 5;
    private static final String DATA_KEY = "project_y_inventory_layout";

    private ProjectYInventoryLayout() {
    }

    public static Map<Integer, Placement> loadFor(Player player) {
        Map<Integer, Placement> stored = readStored(player);
        Map<Integer, Placement> normalized = normalize(player, stored);
        if (!player.level().isClientSide && !normalized.equals(stored)) {
            save(player, normalized);
        }
        return normalized;
    }

    public static Map<Integer, Placement> place(Player player, int menuSlot, int x, int y) {
        Map<Integer, Placement> layout = loadFor(player);
        if (menuSlot < 0 || menuSlot >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
            return layout;
        }
        // The drawn weapon physically lives in a vanilla hotbar cell so TaCZ
        // can shoot from the hand, but it must not occupy backpack grid cells.
        if (menuSlot == activeInventorySlot(player)) {
            return layout;
        }

        ItemStack stack = player.getInventory().getItem(menuSlot);
        if (stack.isEmpty()) {
            return layout;
        }
        InventoryItemSize size = InventoryItemSize.resolve(stack);
        Placement requested = new Placement(x, y);
        if (!fits(requested, size)) {
            return layout;
        }

        Inventory inventory = player.getInventory();
        Placement previous = layout.get(menuSlot);
        List<Integer> collisions = collidingSlots(layout, menuSlot, requested, size, inventory);
        Map<Integer, Placement> moved = new HashMap<>(layout);

        if (collisions.isEmpty()) {
            moved.put(menuSlot, requested);
        } else if (collisions.size() == 1 && previous != null) {
            int displacedSlot = collisions.get(0);
            ItemStack displacedStack = inventory.getItem(displacedSlot);

            // Equal stacks merge before the placement/swap rules run. A full
            // destination consumes the source entry; a partial merge leaves
            // the remainder at its original grid position.
            if (ItemStack.isSameItemSameTags(stack, displacedStack)) {
                int freeSpace = displacedStack.getMaxStackSize() - displacedStack.getCount();
                if (freeSpace > 0) {
                    int transferred = Math.min(freeSpace, stack.getCount());
                    displacedStack.grow(transferred);
                    stack.shrink(transferred);
                    if (stack.isEmpty()) {
                        inventory.setItem(menuSlot, ItemStack.EMPTY);
                        moved.remove(menuSlot);
                    } else {
                        moved.put(menuSlot, previous);
                    }
                    inventory.setChanged();
                    save(player, moved);
                    return Map.copyOf(moved);
                }
            }

            // Non-stackable items exchange places when both footprints fit.
            // The vanilla inventory slots themselves remain stable.
            InventoryItemSize displacedSize = InventoryItemSize.resolve(displacedStack);
            if (!fits(previous, displacedSize)
                    || overlapsExcept(layout, displacedSlot, menuSlot, previous, displacedSize, inventory)) {
                return layout;
            }
            moved.put(menuSlot, requested);
            moved.put(displacedSlot, previous);
        } else {
            return layout;
        }

        save(player, moved);
        return Map.copyOf(moved);
    }

    public static void write(Map<Integer, Placement> layout, FriendlyByteBuf buffer) {
        buffer.writeVarInt(layout.size());
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            buffer.writeVarInt(entry.getKey());
            buffer.writeVarInt(entry.getValue().x());
            buffer.writeVarInt(entry.getValue().y());
        }
    }

    public static Map<Integer, Placement> read(FriendlyByteBuf buffer) {
        int count = Math.min(buffer.readVarInt(), ProjectYInventoryMenu.PLAYER_SLOT_COUNT);
        Map<Integer, Placement> layout = new HashMap<>();
        for (int index = 0; index < count; index++) {
            int menuSlot = buffer.readVarInt();
            int x = buffer.readVarInt();
            int y = buffer.readVarInt();
            if (menuSlot >= 0 && menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
                layout.put(menuSlot, new Placement(x, y));
            }
        }
        return Map.copyOf(layout);
    }

    private static Map<Integer, Placement> readStored(Player player) {
        CompoundTag stored = player.getPersistentData().getCompound(DATA_KEY);
        Map<Integer, Placement> layout = new HashMap<>();
        for (int menuSlot = 0; menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; menuSlot++) {
            String key = slotKey(menuSlot);
            if (!stored.contains(key, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag position = stored.getCompound(key);
            layout.put(menuSlot, new Placement(position.getInt("x"), position.getInt("y")));
        }
        return layout;
    }

    private static Map<Integer, Placement> normalize(Player player, Map<Integer, Placement> stored) {
        Inventory inventory = player.getInventory();
        boolean[][] occupied = new boolean[ROWS][COLUMNS];
        Map<Integer, Placement> normalized = new HashMap<>();
        int activeSlot = activeInventorySlot(player);

        for (int menuSlot = 0; menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; menuSlot++) {
            if (menuSlot == activeSlot) {
                continue;
            }
            ItemStack stack = inventory.getItem(menuSlot);
            if (stack.isEmpty()) {
                continue;
            }

            InventoryItemSize size = InventoryItemSize.resolve(stack);
            Placement preferred = stored.get(menuSlot);
            Placement placement = preferred != null && fits(preferred, size)
                    && isFree(occupied, preferred, size) ? preferred : findFree(occupied, size);
            if (placement == null) {
                continue;
            }

            mark(occupied, placement, size, true);
            normalized.put(menuSlot, placement);
        }
        return normalized;
    }

    private static Placement findFree(boolean[][] occupied, InventoryItemSize size) {
        for (int y = 0; y <= ROWS - size.height(); y++) {
            for (int x = 0; x <= COLUMNS - size.width(); x++) {
                Placement placement = new Placement(x, y);
                if (isFree(occupied, placement, size)) {
                    return placement;
                }
            }
        }
        return null;
    }

    private static List<Integer> collidingSlots(Map<Integer, Placement> layout, int targetSlot,
                                                 Placement requested, InventoryItemSize targetSize,
                                                 Inventory inventory) {
        List<Integer> collisions = new ArrayList<>();
        int activeSlot = activeInventorySlot(inventory.player);
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            if (entry.getKey() == targetSlot || entry.getKey() == activeSlot
                    || entry.getKey() < 0
                    || entry.getKey() >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
                continue;
            }
            ItemStack otherStack = inventory.getItem(entry.getKey());
            if (otherStack.isEmpty()) {
                continue;
            }
            InventoryItemSize otherSize = InventoryItemSize.resolve(otherStack);
            if (intersects(requested, targetSize, entry.getValue(), otherSize)) {
                collisions.add(entry.getKey());
            }
        }
        return collisions;
    }

    private static boolean overlapsExcept(Map<Integer, Placement> layout, int targetSlot,
                                           int ignoredSlot, Placement requested,
                                           InventoryItemSize targetSize, Inventory inventory) {
        int activeSlot = activeInventorySlot(inventory.player);
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            int otherSlot = entry.getKey();
            if (otherSlot == targetSlot || otherSlot == ignoredSlot || otherSlot == activeSlot
                    || otherSlot < 0
                    || otherSlot >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
                continue;
            }
            ItemStack otherStack = inventory.getItem(otherSlot);
            if (!otherStack.isEmpty() && intersects(requested, targetSize, entry.getValue(),
                    InventoryItemSize.resolve(otherStack))) {
                return true;
            }
        }
        return false;
    }

    private static boolean intersects(Placement first, InventoryItemSize firstSize,
                                      Placement second, InventoryItemSize secondSize) {
        return first.x() < second.x() + secondSize.width()
                && first.x() + firstSize.width() > second.x()
                && first.y() < second.y() + secondSize.height()
                && first.y() + firstSize.height() > second.y();
    }

    private static boolean fits(Placement placement, InventoryItemSize size) {
        return placement.x() >= 0 && placement.y() >= 0
                && placement.x() + size.width() <= COLUMNS
                && placement.y() + size.height() <= ROWS;
    }

    private static boolean isFree(boolean[][] occupied, Placement placement, InventoryItemSize size) {
        if (!fits(placement, size)) {
            return false;
        }
        for (int y = placement.y(); y < placement.y() + size.height(); y++) {
            for (int x = placement.x(); x < placement.x() + size.width(); x++) {
                if (occupied[y][x]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void mark(boolean[][] occupied, Placement placement, InventoryItemSize size, boolean value) {
        for (int y = placement.y(); y < placement.y() + size.height(); y++) {
            for (int x = placement.x(); x < placement.x() + size.width(); x++) {
                occupied[y][x] = value;
            }
        }
    }

    private static void save(Player player, Map<Integer, Placement> layout) {
        if (player.level().isClientSide) {
            return;
        }
        CompoundTag stored = new CompoundTag();
        for (Map.Entry<Integer, Placement> entry : layout.entrySet()) {
            CompoundTag position = new CompoundTag();
            position.putInt("x", entry.getValue().x());
            position.putInt("y", entry.getValue().y());
            stored.put(slotKey(entry.getKey()), position);
        }
        player.getPersistentData().put(DATA_KEY, stored);
    }

    private static String slotKey(int slot) {
        return "slot_" + slot;
    }

    /**
     * The drawn weapon's vanilla hotbar cell is a TaCZ hand requirement, not
     * backpack content. Layout accounting skips it so equipment never
     * occupies grid cells or collides with stowed loot.
     */
    private static int activeInventorySlot(Player player) {
        try {
            return ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        } catch (Exception ignored) {
            return -1;
        }
    }

    public record Placement(int x, int y) {
    }
}
