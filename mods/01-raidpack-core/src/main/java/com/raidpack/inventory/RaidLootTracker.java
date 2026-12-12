package com.raidpack.inventory;

import com.raidpack.content.discovery.DiscoveryStashLoot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Ownership of the loot a player picks up during a raid.
 *
 * <p>Every stack that enters the player's gear while a raid runs is marked
 * with the session of that raid. A raid that ends without an extraction - a
 * crash, a disconnect, a timeout or a death - takes the marked units away
 * again, so an interrupted raid can never be used to keep its haul. A
 * successful extraction releases the mark: the loot becomes ordinary
 * property.</p>
 *
 * <p>The mark counts units, not stacks: a stack of the player's own supplies
 * that absorbed looted units carries the mark on exactly those units
 * ({@link #mergeInto}). A lost raid therefore takes back only what was looted
 * and never the supplies the player brought from the base, while looted and
 * purchased items of the same kind still share one stack
 * ({@link #compatible}). Splitting a partly marked stack keeps the parts
 * proportional ({@link #split}).</p>
 *
 * <p>The session lives in the player's persistent data, so a crash keeps it
 * and the loot can still be claimed when the player comes back.</p>
 */
public final class RaidLootTracker {
    /** NBT key that names the raid a stack's loot belongs to. */
    private static final String TAG_KEY = "project_y_raid_loot";
    /** NBT key that counts the looted units inside the marked stack. */
    private static final String COUNT_KEY = "project_y_raid_loot_count";
    /** Session of the running raid, kept with the player. */
    private static final String KEY_SESSION = "project_y_raid_loot_session";

    private RaidLootTracker() {
    }

    /** Opens a loot session: everything picked up from now on belongs to the raid. */
    public static void begin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        player.getPersistentData().putString(KEY_SESSION, UUID.randomUUID().toString());
    }

    /** Marks every unit of the stack as loot of the running raid. */
    public static void mark(Player player, ItemStack stack) {
        mark(session(player), stack);
    }

    /** Marks every unit of the stack with a given raid session; an empty session marks nothing. */
    static void mark(String session, ItemStack stack) {
        if (session == null || session.isBlank() || stack == null || stack.isEmpty()) {
            return;
        }
        setMarkedCount(stack, session, stack.getCount());
    }

    /** True when the stack carries the mark of the given raid session. */
    static boolean isMarked(ItemStack stack, String session) {
        if (stack == null || stack.isEmpty() || session == null || session.isBlank()) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && session.equals(tag.getString(TAG_KEY));
    }

    /**
     * Number of looted units inside the stack, never more than the stack
     * holds. A mark without a count - a stack saved by an older build - counts
     * as fully looted.
     */
    static int markedCount(ItemStack stack, String session) {
        if (!isMarked(stack, session)) {
            return 0;
        }
        int stored = stack.getTag().getInt(COUNT_KEY);
        if (stored <= 0) {
            return stack.getCount();
        }
        return Math.min(stored, stack.getCount());
    }

    /** Session of the mark a stack carries, or {@code null} when it carries none. */
    private static String markedSession(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return null;
        }
        String session = tag.getString(TAG_KEY);
        return session.isBlank() ? null : session;
    }

    public static boolean hasLootMark(ItemStack stack) { return markedSession(stack) != null; }

    /** Writes the looted unit count of a stack; a count of zero drops the mark. */
    private static void setMarkedCount(ItemStack stack, String session, int count) {
        setMarkedCount(stack, session, count, stack.getCount());
    }

    /**
     * Writes the looted unit count against an explicit capacity.
     *
     * <p>A merge writes the mark before the destination grows, so the capacity
     * has to be the count the stack will hold afterwards; clamping to the
     * current count would swallow the loot of every merge into a small stack.</p>
     */
    private static void setMarkedCount(ItemStack stack, String session, int count, int capacity) {
        if (stack == null || session == null || session.isBlank()) {
            return;
        }
        if (count <= 0) {
            // Also drops the tag an emptied stack kept from its split.
            unmark(stack, session);
            return;
        }
        if (stack.isEmpty()) {
            return;
        }
        CompoundTag tag = stack.getOrCreateTag();
        tag.putString(TAG_KEY, session);
        tag.putInt(COUNT_KEY, Math.min(count, capacity));
    }

    /**
     * Drops the mark from a stack: the loot becomes ordinary property again.
     * Only the owning session may release a mark.
     */
    static void unmark(ItemStack stack, String session) {
        if (stack == null || session == null || session.isBlank()) {
            return;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !session.equals(tag.getString(TAG_KEY))) {
            return;
        }
        tag.remove(TAG_KEY);
        tag.remove(COUNT_KEY);
        if (tag.isEmpty()) {
            stack.setTag(null);
        }
    }

    /**
     * True when two stacks may share one slot. The raid mark is deliberately
     * ignored, so looted and purchased items of the same kind stack together;
     * vanilla tag equality alone would keep them apart.
     */
    public static boolean compatible(ItemStack first, ItemStack second) {
        if (first == null || second == null || first.isEmpty() || second.isEmpty()) {
            return false;
        }
        if (!ItemStack.isSameItem(first, second)) {
            return false;
        }
        return Objects.equals(withoutMark(first.getTag()), withoutMark(second.getTag()));
    }

    /** A copy of the tag without the raid or stash-session keys; {@code null} when nothing else is stored. */
    private static CompoundTag withoutMark(CompoundTag tag) {
        if (tag == null || (!tag.contains(TAG_KEY) && !tag.contains(COUNT_KEY)
                && !tag.contains(DiscoveryStashLoot.BONUS_SESSION))) {
            return tag;
        }
        CompoundTag copy = tag.copy();
        copy.remove(TAG_KEY);
        copy.remove(COUNT_KEY);
        copy.remove(DiscoveryStashLoot.BONUS_SESSION);
        return copy.isEmpty() ? null : copy;
    }

    /**
     * Moves the mark of {@code amount} units that merged from {@code source}
     * onto {@code destination}.
     *
     * <p>Call it before the counts of the two stacks change: the looted share
     * is read from the source as it stands now. Units are fungible, so the
     * share moves as a whole and the total looted count of both stacks stays
     * exactly what it was.</p>
     */
    public static void mergeInto(ItemStack destination, ItemStack source, int amount) {
        if (destination == null || source == null || amount <= 0
                || destination.isEmpty() || source.isEmpty()) {
            return;
        }
        String session = markedSession(source);
        if (session == null) {
            return;
        }
        int share = Math.min(markedCount(source, session), amount);
        if (share <= 0) {
            return;
        }
        setMarkedCount(source, session, markedCount(source, session) - share);
        // A stack carries one mark only. The merged units belong to the raid
        // of the source; a destination marked by another raid is a leftover
        // that can no longer be claimed, and letting it keep the units would
        // launder the loot of the running raid past the next purge.
        String target = markedSession(destination);
        int carried = target != null && target.equals(session)
                ? markedCount(destination, target)
                : 0;
        target = session;
        // The caller grows the destination by this amount right after the call.
        int mergedCapacity = destination.getCount() + amount;
        setMarkedCount(destination, target, carried + share, mergedCapacity);
    }

    /**
     * Splits a stack like {@link ItemStack#split} and keeps the raid mark
     * proportional on both parts. A part that receives no looted unit stays
     * unmarked.
     */
    public static ItemStack split(ItemStack stack, int amount) {
        if (stack == null || stack.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        String session = markedSession(stack);
        int total = stack.getCount();
        int marked = session == null ? 0 : markedCount(stack, session);
        int partMarked = marked <= 0 ? 0
                : (int) ((long) marked * Math.min(amount, total) / total);
        ItemStack part = stack.split(amount);
        if (marked <= 0 || part.isEmpty()) {
            return part;
        }
        setMarkedCount(stack, session, marked - partMarked);
        if (partMarked > 0) {
            setMarkedCount(part, session, partMarked);
        } else {
            unmark(part, session);
        }
        return part;
    }

    /**
     * Marks every stack of a loot container the player opens during a raid.
     * Everything taken out of such a container carries the mark with it.
     */
    public static void markContents(Player player, Container container) {
        if (player == null || container == null || player.level().isClientSide) {
            return;
        }
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            mark(player, container.getItem(slot));
        }
    }

    /**
     * Takes the looted units out of one stack, in place.
     *
     * @return the number of units the raid claims, zero when the stack carries
     *         no loot of this session.
     */
    static int takeLoot(ItemStack stack, String session) {
        int marked = markedCount(stack, session);
        if (marked <= 0) {
            return 0;
        }
        if (marked >= stack.getCount()) {
            stack.setCount(0);
        } else {
            stack.shrink(marked);
            unmark(stack, session);
        }
        return marked;
    }

    /**
     * Takes the loot of the finished raid out of the player's gear. A stack
     * that holds both loot and the player's own supplies loses only the looted
     * units.
     *
     * @return the number of gear cells the raid took loot from.
     */
    public static int purge(ServerPlayer player) {
        String session = session(player);
        if (player != null) {
            player.getPersistentData().remove(KEY_SESSION);
        }
        if (player == null || session.isBlank()) {
            return 0;
        }
        int removed = 0;
        for (GearCell cell : gearCells(player)) {
            ItemStack stack = cell.get();
            if (stack.isEmpty() || takeLoot(stack, session) <= 0) {
                continue;
            }
            removed++;
            if (stack.isEmpty()) {
                cell.set(ItemStack.EMPTY);
            }
            cell.touch();
        }
        return removed;
    }

    /**
     * Strips every piece of carried raid gear on a failed extraction (timeout
     * or disconnect) so leaving the game matches dying in the field. The
     * equipped artefact container stays with the character, degrading its
     * fitted artefacts by one brightness grade just like on death.
     */
    public static int purgeAllGear(ServerPlayer player) {
        if (player == null) {
            return 0;
        }
        player.getPersistentData().remove(KEY_SESSION);
        if (player.isCreative() || player.isSpectator()
                || player.level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)) {
            return purge(player);
        }
        int removed = 0;
        for (GearCell cell : gearCells(player)) {
            if (!cell.get().isEmpty()) {
                removed++;
                cell.set(ItemStack.EMPTY);
                cell.touch();
            }
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            if (!inventory.items.get(slot).isEmpty()) {
                removed++;
                inventory.items.set(slot, ItemStack.EMPTY);
                inventory.setChanged();
            }
        }
        ProjectYWeaponLoadout.loadFor(player).clearContent();
        ProjectYArmorStorage.loadFor(player).clearContent();
        ProjectYNvgStorage.loadFor(player).clearContent();
        ArtefactEquipment artefacts = ArtefactEquipment.of(player);
        ItemStack carried = artefacts.getItem(0);
        if (!carried.isEmpty()) {
            artefacts.setItem(0, com.raidpack.content.artefact.ArtefactContainerItem.degradeBrightnessOnDeath(carried));
        }
        BackpackExtraSync.syncPlayer(player);
        ProjectYArmorSync.syncPlayer(player);
        ProjectYNvgSync.syncPlayer(player);
        WeaponLoadoutSync.syncPlayer(player);
        player.inventoryMenu.broadcastChanges();
        return removed;
    }

    /** Copies of stacks marked as loot of the current raid session (read before release). */
    public static List<ItemStack> extractedLootStacks(ServerPlayer player) {
        if (player == null) return List.of();
        String session = session(player);
        if (session.isBlank()) return List.of();
        List<ItemStack> stacks = new ArrayList<>();
        for (GearCell cell : gearCells(player)) {
            ItemStack stack = cell.get();
            if (markedCount(stack, session) > 0) {
                stacks.add(stack.copy());
            }
        }
        return List.copyOf(stacks);
    }

    /** Fence value of the marked units carried out of the current raid. */
    public static long extractedValue(ServerPlayer player) {
        if (player == null) return 0L;
        String session = session(player);
        if (session.isBlank()) return 0L;
        long value = 0L;
        for (GearCell cell : gearCells(player)) {
            ItemStack stack = cell.get();
            int count = markedCount(stack, session);
            if (count > 0) {
                value += (long) count * com.raidpack.trade.ProjectYFenceCatalog.unitPrice(stack);
            }
        }
        return value;
    }

    /** Drops the mark: the loot of a finished raid stays with the player. */
    public static void release(ServerPlayer player, boolean fromSvalka) {
        String session = session(player);
        if (player != null) {
            player.getPersistentData().remove(KEY_SESSION);
        }
        if (player == null || session.isBlank()) {
            return;
        }
        for (GearCell cell : gearCells(player)) {
            ItemStack stack = cell.get();
            boolean stripped = DiscoveryStashLoot.clearBonusTag(stack);
            if (!isMarked(stack, session)) {
                if (stripped) {
                    cell.touch();
                }
                continue;
            }
            unmark(stack, session);
            if (fromSvalka) com.raidpack.pda.ContractLoot.markExtracted(stack);
            cell.touch();
        }
    }

    private static String session(Player player) {
        return player.getPersistentData().getString(KEY_SESSION);
    }

    /**
     * Every place the player keeps gear: the backpack cells, the armor card,
     * the weapon cards and the vanilla armor and offhand slots.
     */
    private static List<GearCell> gearCells(Player player) {
        List<GearCell> cells = new ArrayList<>();
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            int index = slot;
            cells.add(new GearCell() {
                @Override
                public ItemStack get() {
                    return backpack.getItem(index);
                }

                @Override
                public void set(ItemStack stack) {
                    backpack.setItem(index, stack);
                }

                @Override
                public void touch() {
                    backpack.setChanged();
                }
            });
        }
        ProjectYArmorStorage armor = ProjectYArmorStorage.loadFor(player);
        cells.add(new GearCell() {
            @Override
            public ItemStack get() {
                return armor.getArmor();
            }

            @Override
            public void set(ItemStack stack) {
                armor.setItem(ProjectYArmorStorage.SLOT, stack);
            }

            @Override
            public void touch() {
                armor.setChanged();
            }
        });
        ProjectYNvgStorage nvg = ProjectYNvgStorage.loadFor(player);
        cells.add(new GearCell() {
            @Override
            public ItemStack get() {
                return nvg.getNvg();
            }

            @Override
            public void set(ItemStack stack) {
                nvg.setItem(ProjectYNvgStorage.SLOT, stack);
            }

            @Override
            public void touch() {
                nvg.setChanged();
            }
        });
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        for (int slot = 0; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            int index = slot;
            cells.add(new GearCell() {
                @Override
                public ItemStack get() {
                    return loadout.getItem(index);
                }

                @Override
                public void set(ItemStack stack) {
                    loadout.setItem(index, stack);
                }

                @Override
                public void touch() {
                    loadout.setChanged();
                }
            });
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.armor.size(); slot++) {
            int index = slot;
            cells.add(new GearCell() {
                @Override
                public ItemStack get() {
                    return inventory.armor.get(index);
                }

                @Override
                public void set(ItemStack stack) {
                    inventory.armor.set(index, stack);
                }

                @Override
                public void touch() {
                    inventory.setChanged();
                }
            });
        }
        cells.add(new GearCell() {
            @Override
            public ItemStack get() {
                return inventory.offhand.get(0);
            }

            @Override
            public void set(ItemStack stack) {
                inventory.offhand.set(0, stack);
            }

            @Override
            public void touch() {
                inventory.setChanged();
            }
        });
        return cells;
    }

    /** One readable and writable gear slot. */
    private interface GearCell {
        ItemStack get();

        void set(ItemStack stack);

        /** Persists the change of the cell. */
        void touch();
    }
}
