package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Persistent placement map for the backpack grid. Positions belong to the
 * combined backpack slot's current stack and are normalized only when an item
 * has no valid saved placement. Other inventory screens reuse the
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
        if (!player.level().isClientSide) {
            // Opening or ticking the backpack must not consolidate stacks:
            // a split portion would be swallowed back on the very next tick.
            // Only an explicit sort (or a deliberate drop onto a compatible
            // stack) merges counts.
            sanitizeLegacyTags(ProjectYBackpackInventory.of(player));
        }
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

        ItemStack stack = ProjectYBackpackInventory.of(player).getItem(menuSlot);
        if (stack.isEmpty()) {
            return layout;
        }
        InventoryItemSize size = InventoryItemSize.resolve(stack);
        Placement requested = new Placement(x, y);
        if (!fits(requested, size)) {
            return layout;
        }

        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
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
            if (RaidLootTracker.compatible(stack, displacedStack)) {
                int freeSpace = displacedStack.getMaxStackSize() - displacedStack.getCount();
                if (freeSpace > 0) {
                    int transferred = Math.min(freeSpace, stack.getCount());
                    RaidLootTracker.mergeInto(displacedStack, stack, transferred);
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

    /** A new stack must have a real free footprint, not just an empty backing slot. */
    public static boolean canInsert(Player player, int targetSlot, ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (targetSlot == player.getInventory().selected) return false;
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        List<Integer> order = new ArrayList<>();
        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (slot == targetSlot || slot == player.getInventory().selected) continue;
            ItemStack existing = inventory.getItem(slot);
            if (!existing.isEmpty()) {
                order.add(slot);
                sizes.put(slot, InventoryItemSize.resolve(existing));
            }
        }
        return hasSpace(order, sizes, readStored(player), InventoryItemSize.resolve(stack));
    }

    static boolean hasSpace(List<Integer> order, Map<Integer, InventoryItemSize> sizes,
                            Map<Integer, Placement> stored, InventoryItemSize incoming) {
        Map<Integer, Placement> placed = normalizeLayout(order, sizes, stored);
        if (placed.size() != order.size()) return false;
        boolean[][] occupied = new boolean[ROWS][COLUMNS];
        for (int slot : order) mark(occupied, placed.get(slot), sizes.get(slot), true);
        return findFree(occupied, incoming) != null;
    }

    /** Shared footprint check for menus that project backing slots into the grid. */
    public static boolean canPlaceAt(Map<Integer, Placement> positions, Map<Integer, InventoryItemSize> sizes,
                                     int excludedSlot, Placement requested, InventoryItemSize size) {
        if (!fits(requested, size)) return false;
        for (var entry : positions.entrySet()) {
            InventoryItemSize other = sizes.get(entry.getKey());
            if (entry.getKey() != excludedSlot && other != null
                    && intersects(requested, size, entry.getValue(), other)) return false;
        }
        return true;
    }

    /**
     * Server-side backpack sorting: first merges partial stacks of the same
     * item, then repacks the visual grid top-left to bottom-right so equal
     * items sit together. This is the one place where stacks are consolidated
     * without the player dropping one onto another, so splitting stays usable
     * between sorts. Vanilla slot contents stay in their slots (only counts
     * move during the merge); only the placement map is rewritten. The active
     * weapon's hand cell is excluded like everywhere else.
     */
    public static Map<Integer, Placement> sort(Player player) {
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        int activeSlot = activeInventorySlot(player);
        sanitizeLegacyTags(inventory);
        mergeStacks(inventory, activeSlot, readStored(player));
        inventory.setChanged();

        List<Integer> occupiedSlots = new ArrayList<>();
        for (int menuSlot = 0; menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; menuSlot++) {
            if (menuSlot == activeSlot) {
                continue;
            }
            if (!inventory.getItem(menuSlot).isEmpty()) {
                occupiedSlots.add(menuSlot);
            }
        }
        occupiedSlots.sort((first, second) ->
                compareStacks(inventory.getItem(first), inventory.getItem(second)));

        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        for (int menuSlot : occupiedSlots) {
            sizes.put(menuSlot, InventoryItemSize.resolve(inventory.getItem(menuSlot)));
        }
        Map<Integer, Placement> sorted = packInOrder(occupiedSlots, sizes);
        save(player, sorted);
        return Map.copyOf(sorted);
    }

    /**
     * Pure first-fit packing used by sorting and covered by a framework-free
     * unit test. Slots are placed in the given order, scanning rows top to
     * bottom and columns left to right. Items that do not fit are skipped.
     */
    static Map<Integer, Placement> packInOrder(List<Integer> orderedSlots,
                                               Map<Integer, InventoryItemSize> sizes) {
        boolean[][] occupied = new boolean[ROWS][COLUMNS];
        Map<Integer, Placement> packed = new HashMap<>();
        for (int menuSlot : orderedSlots) {
            InventoryItemSize size = sizes.get(menuSlot);
            if (size == null) {
                continue;
            }
            Placement placement = findFree(occupied, size);
            if (placement == null) {
                continue;
            }
            mark(occupied, placement, size, true);
            packed.put(menuSlot, placement);
        }
        return packed;
    }

    static int compareStacks(ItemStack first, ItemStack second) {
        boolean firstEmpty = first == null || first.isEmpty();
        boolean secondEmpty = second == null || second.isEmpty();
        if (firstEmpty && secondEmpty) {
            return 0;
        }
        if (firstEmpty) {
            return 1;
        }
        if (secondEmpty) {
            return -1;
        }
        InventoryItemSize firstSize = InventoryItemSize.resolve(first);
        InventoryItemSize secondSize = InventoryItemSize.resolve(second);
        int area = Integer.compare(
                secondSize.width() * secondSize.height(),
                firstSize.width() * firstSize.height());
        if (area != 0) {
            return area;
        }
        int width = Integer.compare(secondSize.width(), firstSize.width());
        if (width != 0) {
            return width;
        }
        int id = itemId(first).compareTo(itemId(second));
        if (id != 0) {
            return id;
        }
        String firstTag = first.hasTag() ? String.valueOf(first.getTag()) : "";
        String secondTag = second.hasTag() ? String.valueOf(second.getTag()) : "";
        int tag = firstTag.compareTo(secondTag);
        if (tag != 0) {
            return tag;
        }
        int count = Integer.compare(second.getCount(), first.getCount());
        if (count != 0) {
            return count;
        }
        return Integer.compare(first.getDamageValue(), second.getDamageValue());
    }

    private static String itemId(ItemStack stack) {
        try {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null) {
                return key.toString();
            }
        } catch (Exception ignored) {
        }
        return stack.getDescriptionId();
    }

    /**
     * Explicit sort: consolidate partial stacks of the same item, then repack
     * the visual grid top-left to bottom-right. Merging lives here only, so
     * the player's split stacks survive ordinary menu ticks until they ask
     * for a sort.
     */
    private static void mergeStacks(ProjectYBackpackInventory inventory, int activeSlot, Map<Integer, Placement> stored) {
        List<Integer> order = new ArrayList<>();
        for (int slot = 0; slot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (slot != activeSlot && !(inventory.player.isUsingItem() && slot == inventory.player.getInventory().selected)
                    && !stack.isEmpty()) {
                order.add(slot);
            }
        }
        // Keep existing icons as merge destinations. New pickups fill those
        // stacks first, even if vanilla put them in an earlier backing slot.
        order.sort((first, second) -> {
            Placement a = stored.get(first);
            Placement b = stored.get(second);
            if (a == null || b == null) {
                return a == b ? Integer.compare(first, second) : a == null ? 1 : -1;
            }
            int row = Integer.compare(a.y(), b.y());
            return row != 0 ? row : Integer.compare(a.x(), b.x());
        });
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot : order) {
            stacks.add(inventory.getItem(slot));
        }
        boolean changed = InventoryStackMerge.merge(stacks, new InventoryStackMerge.Access<ItemStack>() {
            public int count(ItemStack stack) { return stack.getCount(); }
            public int limit(ItemStack stack) { return stack.getMaxStackSize(); }
            public boolean compatible(ItemStack first, ItemStack second) {
                return RaidLootTracker.compatible(first, second);
            }
            public void transfer(ItemStack destination, ItemStack incoming, int amount) {
                RaidLootTracker.mergeInto(destination, incoming, amount);
            }
            public void setCount(ItemStack stack, int count) { stack.setCount(count); }
        });
        if (changed) {
            for (int slot : order) {
                if (inventory.getItem(slot).isEmpty()) {
                    inventory.setItem(slot, ItemStack.EMPTY);
                }
            }
            inventory.setChanged();
        }
    }

    /**
     * Older quick-slot items retained an empty tag after their active marker
     * was removed. Normalizing them keeps them compatible with fresh pickups
     * when stacks are merged by hand or by a sort.
     */
    private static void sanitizeLegacyTags(ProjectYBackpackInventory inventory) {
        boolean changed = false;
        for (int slot = 0; slot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.getTag() != null && stack.getTag().isEmpty()) {
                stack.setTag(null);
                changed = true;
            }
        }
        if (changed) {
            inventory.setChanged();
        }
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
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        List<Integer> order = new ArrayList<>();
        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        int activeSlot = activeInventorySlot(player);

        for (int menuSlot = 0; menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; menuSlot++) {
            if (menuSlot == activeSlot) {
                continue;
            }
            ItemStack stack = inventory.getItem(menuSlot);
            if (stack.isEmpty()) {
                continue;
            }

            order.add(menuSlot);
            sizes.put(menuSlot, InventoryItemSize.resolve(stack));
        }
        return normalizeLayout(order, sizes, stored);
    }

    /** Reserve ALL saved footprints before placing new or displaced items. */
    public static Map<Integer, Placement> normalizeLayout(List<Integer> order,
                                                         Map<Integer, InventoryItemSize> sizes,
                                                         Map<Integer, Placement> stored) {
        boolean[][] occupied = new boolean[ROWS][COLUMNS];
        Map<Integer, Placement> normalized = new HashMap<>();
        for (int slot : order) {
            InventoryItemSize size = sizes.get(slot);
            Placement saved = stored.get(slot);
            if (size != null && saved != null && isFree(occupied, saved, size)) {
                mark(occupied, saved, size, true);
                normalized.put(slot, saved);
            }
        }
        for (int slot : order) {
            InventoryItemSize size = sizes.get(slot);
            if (size == null || normalized.containsKey(slot)) {
                continue;
            }
            Placement placement = findFree(occupied, size);
            if (placement != null) {
                mark(occupied, placement, size, true);
                normalized.put(slot, placement);
            }
        }
        return normalized;
    }

    /** Carry the visual position along when a guard relocates a backing slot. */
    public static void relocate(Player player, int sourceSlot, int targetSlot) {
        Map<Integer, Placement> stored = readStored(player);
        Placement placement = stored.remove(sourceSlot);
        stored.remove(targetSlot);
        if (placement != null) {
            stored.put(targetSlot, placement);
        }
        save(player, stored);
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
                                                 ProjectYBackpackInventory inventory) {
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
                                           InventoryItemSize targetSize, ProjectYBackpackInventory inventory) {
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
