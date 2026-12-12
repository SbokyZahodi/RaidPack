package com.raidpack.inventory;

import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.decor.DecorCrateInventory;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;

/**
 * Offline regression of the raid loot mark; starts no client, world or server.
 *
 * <p>The mark is what separates the haul of a raid from the gear the player
 * brought into the field. It has to survive a save/load round trip, because a
 * crash keeps the loot in the saved inventory, and it has to be removable
 * again after a successful extraction.</p>
 *
 * <p>The mark counts looted units, so looted and purchased items of the same
 * kind share one stack while a lost raid still takes back only the looted
 * units.</p>
 */
public final class RaidLootTrackerTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        // Registry-only fixture: Forge's full Bootstrap also opens networking
        // channels, which require the game launcher's event transformations.
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        verifySessionOwnership();
        verifySaveAndLoad();
        verifyRelease();
        verifyLootStacksWithOwnGear();
        verifyMergeKeepsLootedUnits();
        verifySplitKeepsLootedUnits();
        verifyTakeLoot();
        verifyDiscoveryBonusDoesNotBlockStacking();

        System.out.println("Raid loot mark: session ownership, save/load persistence, "
                + "release, stacking with own gear, merge, split and partial claim passed; "
                + "no game launched.");
    }

    private static void verifySessionOwnership() {
        ItemStack stack = new ItemStack(Items.STONE, 24);
        require(!RaidLootTracker.isMarked(stack, "raid-a"), "a plain stack is not raid loot");
        RaidLootTracker.mark("raid-a", stack);
        require(RaidLootTracker.isMarked(stack, "raid-a"), "the mark identifies the loot of its raid");
        require(!RaidLootTracker.isMarked(stack, "raid-b"),
                "a foreign raid session never claims the loot");
        require(stack.getCount() == 24 && stack.is(Items.STONE), "the marked stack keeps its content");
        require(RaidLootTracker.markedCount(stack, "raid-a") == 24,
                "a fresh mark covers every unit of the stack");

        ItemStack outsideRaid = new ItemStack(Items.DIRT);
        RaidLootTracker.mark("", outsideRaid);
        require(!outsideRaid.hasTag(), "outside a raid nothing is marked");
    }

    private static void verifySaveAndLoad() {
        ItemStack stack = new ItemStack(Items.IRON_INGOT, 7);
        RaidLootTracker.mark("raid-a", stack);
        CompoundTag saved = stack.save(new CompoundTag());
        ItemStack reloaded = ItemStack.of(saved);
        require(RaidLootTracker.isMarked(reloaded, "raid-a"),
                "the mark survives save/load, so a crash can still claim the loot");
        require(RaidLootTracker.markedCount(reloaded, "raid-a") == 7,
                "the looted unit count survives save/load");
        require(reloaded.getCount() == 7 && reloaded.is(Items.IRON_INGOT),
                "the saved stack keeps its content");
    }

    private static void verifyRelease() {
        ItemStack stack = new ItemStack(Items.GOLD_INGOT, 3);
        RaidLootTracker.mark("raid-a", stack);
        RaidLootTracker.unmark(stack, "raid-a");
        require(!RaidLootTracker.isMarked(stack, "raid-a"),
                "a released stack is ordinary property again");
        require(stack.getCount() == 3 && stack.is(Items.GOLD_INGOT),
                "releasing the mark never changes the stack");
        require(!stack.hasTag(), "a released stack carries no leftovers");

        ItemStack foreign = new ItemStack(Items.DIAMOND);
        RaidLootTracker.mark("raid-a", foreign);
        RaidLootTracker.unmark(foreign, "raid-b");
        require(RaidLootTracker.isMarked(foreign, "raid-a"),
                "another raid cannot release the loot of this one");
    }

    /** The reported bug: looted and purchased items of one kind must stack. */
    private static void verifyLootStacksWithOwnGear() {
        ItemStack looted = new ItemStack(Items.STONE, 3);
        RaidLootTracker.mark("raid-a", looted);
        ItemStack purchased = new ItemStack(Items.STONE, 5);
        require(RaidLootTracker.compatible(looted, purchased),
                "raid loot merges with the gear the player brought into the field");
        require(!ItemStack.isSameItemSameTags(looted, purchased),
                "the raid mark itself still differs from an unmarked stack");
        require(!RaidLootTracker.compatible(looted, new ItemStack(Items.DIRT)),
                "different items never merge");
        ItemStack enchanted = new ItemStack(Items.STONE, 5);
        enchanted.getOrCreateTag().putString("display", "kept");
        require(!RaidLootTracker.compatible(looted, enchanted),
                "ordinary item data still separates stacks");
    }

    private static void verifyMergeKeepsLootedUnits() {
        ItemStack own = new ItemStack(Items.STONE, 5);
        ItemStack looted = new ItemStack(Items.STONE, 3);
        RaidLootTracker.mark("raid-a", looted);

        RaidLootTracker.mergeInto(own, looted, 3);
        own.grow(3);
        looted.shrink(3);
        require(own.getCount() == 8, "the merged stack holds both parts");
        require(RaidLootTracker.markedCount(own, "raid-a") == 3,
                "only the looted units of the merged stack belong to the raid");
        require(!RaidLootTracker.isMarked(looted, "raid-a"), "the drained stack loses its mark");

        ItemStack ownAfterRaid = own.copy();
        require(RaidLootTracker.takeLoot(ownAfterRaid, "raid-a") == 3,
                "a lost raid claims the looted units of a mixed stack");
        require(ownAfterRaid.getCount() == 5 && !RaidLootTracker.isMarked(ownAfterRaid, "raid-a"),
                "the player's own supplies stay behind and are ordinary property again");

        ItemStack first = new ItemStack(Items.ARROW, 2);
        ItemStack second = new ItemStack(Items.ARROW, 4);
        RaidLootTracker.mark("raid-a", first);
        RaidLootTracker.mark("raid-a", second);
        RaidLootTracker.mergeInto(second, first, 2);
        second.grow(2);
        first.shrink(2);
        require(RaidLootTracker.markedCount(second, "raid-a") == 6,
                "merging two looted stacks keeps every looted unit marked");

        ItemStack plain = new ItemStack(Items.STONE, 4);
        ItemStack loot = new ItemStack(Items.STONE, 2);
        RaidLootTracker.mark("raid-a", loot);
        RaidLootTracker.mergeInto(plain, loot, 2);
        plain.grow(2);
        loot.shrink(2);
        require(RaidLootTracker.markedCount(plain, "raid-a") == 2,
                "an unmarked destination adopts the looted units");

        // The destination grows only after the call, so a merge into a stack
        // smaller than the incoming loot must not clamp the mark to that size.
        ItemStack small = new ItemStack(Items.STONE, 1);
        ItemStack haul = new ItemStack(Items.STONE, 3);
        RaidLootTracker.mark("raid-a", haul);
        RaidLootTracker.mergeInto(small, haul, 3);
        small.grow(3);
        haul.shrink(3);
        require(small.getCount() == 4 && RaidLootTracker.markedCount(small, "raid-a") == 3,
                "a merge into a small stack keeps every looted unit marked");
        ItemStack afterLoss = small.copy();
        require(RaidLootTracker.takeLoot(afterLoss, "raid-a") == 3 && afterLoss.getCount() == 1,
                "the lost raid takes the whole haul and leaves the one own unit");

        // One stack carries one mark: the loot of the running raid must not be
        // filed under the leftover session of an earlier one.
        ItemStack leftover = new ItemStack(Items.STONE, 2);
        RaidLootTracker.mark("raid-old", leftover);
        ItemStack fresh = new ItemStack(Items.STONE, 3);
        RaidLootTracker.mark("raid-a", fresh);
        RaidLootTracker.mergeInto(leftover, fresh, 3);
        leftover.grow(3);
        fresh.shrink(3);
        require(leftover.getCount() == 5
                        && RaidLootTracker.markedCount(leftover, "raid-a") == 3
                        && RaidLootTracker.markedCount(leftover, "raid-old") == 0,
                "a leftover mark never swallows the loot of the running raid");
    }

    private static void verifySplitKeepsLootedUnits() {
        // A fully looted stack stays fully looted on both parts.
        ItemStack full = new ItemStack(Items.STONE, 4);
        RaidLootTracker.mark("raid-a", full);
        ItemStack half = RaidLootTracker.split(full, 2);
        require(full.getCount() == 2 && half.getCount() == 2, "the split keeps the total count");
        require(RaidLootTracker.markedCount(full, "raid-a") == 2
                        && RaidLootTracker.markedCount(half, "raid-a") == 2,
                "a fully looted stack stays fully looted on both parts");

        // A half looted stack: four units, two of them looted.
        ItemStack looted = new ItemStack(Items.STONE, 2);
        RaidLootTracker.mark("raid-a", looted);
        ItemStack mixed = new ItemStack(Items.STONE, 2);
        RaidLootTracker.mergeInto(mixed, looted, 2);
        mixed.grow(2);
        looted.shrink(2);
        require(mixed.getCount() == 4 && RaidLootTracker.markedCount(mixed, "raid-a") == 2,
                "the mixed stack knows its looted units");
        ItemStack part = RaidLootTracker.split(mixed, 2);
        require(mixed.getCount() == 2 && part.getCount() == 2, "the split keeps the total count");
        require(RaidLootTracker.markedCount(mixed, "raid-a") + RaidLootTracker.markedCount(part, "raid-a") == 2,
                "the split never invents or loses looted units");

        // A single looted unit cannot be divided by a split of two.
        ItemStack single = new ItemStack(Items.STONE, 1);
        RaidLootTracker.mark("raid-a", single);
        ItemStack bulk = new ItemStack(Items.STONE, 3);
        RaidLootTracker.mergeInto(bulk, single, 1);
        bulk.grow(1);
        single.shrink(1);
        require(RaidLootTracker.markedCount(bulk, "raid-a") == 1, "one looted unit stays marked");
        ItemStack taken = RaidLootTracker.split(bulk, 2);
        require(RaidLootTracker.markedCount(bulk, "raid-a") + RaidLootTracker.markedCount(taken, "raid-a") == 1,
                "a share that cannot be divided stays with the remaining units");
        require(bulk.getCount() == 2 && taken.getCount() == 2, "the split keeps the total count");
    }

    private static void verifyTakeLoot() {
        ItemStack full = new ItemStack(Items.BREAD, 4);
        RaidLootTracker.mark("raid-a", full);
        require(RaidLootTracker.takeLoot(full, "raid-a") == 4, "a fully looted stack is claimed whole");
        require(full.isEmpty(), "nothing of a fully looted stack is left behind");

        ItemStack mixed = new ItemStack(Items.BREAD, 6);
        RaidLootTracker.mark("raid-a", mixed);
        mixed.getTag().putInt("project_y_raid_loot_count", 2);
        require(RaidLootTracker.takeLoot(mixed, "raid-a") == 2, "only the looted units are claimed");
        require(mixed.getCount() == 4 && !mixed.hasTag(),
                "the remaining supplies stay and lose the mark");

        ItemStack other = new ItemStack(Items.BREAD, 6);
        RaidLootTracker.mark("raid-a", other);
        require(RaidLootTracker.takeLoot(other, "raid-b") == 0,
                "another raid cannot claim this loot");
        require(other.getCount() == 6, "a foreign session never touches the stack");

        ItemStack legacy = new ItemStack(Items.BREAD, 3);
        legacy.getOrCreateTag().putString("project_y_raid_loot", "raid-a");
        require(RaidLootTracker.takeLoot(legacy, "raid-a") == 3,
                "a stack saved by an older build counts as fully looted");
    }

    private static void verifyDiscoveryBonusDoesNotBlockStacking() {
        ItemStack first = new ItemStack(Items.STONE, 2);
        first.getOrCreateTag().putString(DiscoveryStashLoot.BONUS_SESSION, "session-a");
        ItemStack second = new ItemStack(Items.STONE, 3);
        second.getOrCreateTag().putString(DiscoveryStashLoot.BONUS_SESSION, "session-b");
        ItemStack plain = new ItemStack(Items.STONE, 5);
        require(RaidLootTracker.compatible(first, second),
                "stash rewards from different sessions remain stack-compatible");
        require(RaidLootTracker.compatible(first, plain),
                "stash rewards remain stack-compatible with ordinary items");

        require(DiscoveryStashLoot.clearBonusTag(first), "clearing removes the bonus session key");
        require(!first.hasTag(), "removing the only key drops the empty compound tag");
        require(ItemStack.isSameItemSameTags(first, plain),
                "cleared stash reward matches an ordinary stack under vanilla equality");

        ItemStack tagged = new ItemStack(Items.ARROW, 12);
        tagged.getOrCreateTag().putString(DiscoveryStashLoot.BONUS_SESSION, "session-a");
        tagged.getOrCreateTag().putString("AmmoId", "tacz:45acp");
        require(DiscoveryStashLoot.clearBonusTag(tagged), "clearing strips only the bonus key");
        require(tagged.hasTag() && "tacz:45acp".equals(tagged.getTag().getString("AmmoId"))
                        && !tagged.getTag().contains(DiscoveryStashLoot.BONUS_SESSION),
                "clearing preserves ordinary item NBT such as AmmoId");

        ItemStackHandler handler = new ItemStackHandler(2);
        ItemStack stashStack = new ItemStack(Items.STONE, 4);
        stashStack.getOrCreateTag().putString(DiscoveryStashLoot.BONUS_SESSION, "session-c");
        handler.setStackInSlot(0, stashStack);
        DecorCrateInventory view = new DecorCrateInventory(handler, () -> {});
        ItemStack taken = view.removeItem(0, 1);
        require(!taken.hasTag(), "taking from a crate strips the stash-session tag");
        require(handler.getStackInSlot(0).hasTag()
                        && "session-c".equals(handler.getStackInSlot(0).getTag()
                                .getString(DiscoveryStashLoot.BONUS_SESSION)),
                "items still left in the crate keep the session tag so removeRemaining still works");
        DiscoveryStashLoot.removeRemaining(handler, "session-c");
        require(handler.getStackInSlot(0).isEmpty(), "removeRemaining still clears unlooted stash items");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
