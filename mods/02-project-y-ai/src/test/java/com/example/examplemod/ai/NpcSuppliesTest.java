package com.example.examplemod.ai;

import com.example.examplemod.inventory.LootGridLayout;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Offline storage/transfer regression. No entity, game world, client or server. */
public final class NpcSuppliesTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        check(NpcSupplies.SLOTS == 30 && NpcSupplies.SLOTS == LootGridLayout.DEFAULT_CAPACITY,
                "NPC storage matches the shared 6x5 corpse grid");
        SimpleContainer full = new SimpleContainer(NpcSupplies.SLOTS);
        for (int slot = 0; slot < NpcSupplies.SLOTS; slot++) {
            ItemStack stack = new ItemStack(Items.STONE, slot + 1);
            stack.getOrCreateTag().putInt("identity", slot);
            full.setItem(slot, stack);
        }
        CompoundTag state = state(full);
        var restored = NpcSupplies.readLoot(NpcSupplies.decode(state.toString()));
        for (int slot = 0; slot < NpcSupplies.SLOTS; slot++) {
            check(ItemStack.matches(full.getItem(slot), restored.getItem(slot)),
                    "count and tags survive SNBT roundtrip in slot " + slot);
        }

        // Old nine-slot Version 1 payloads remain valid, with no generated replacement loot.
        SimpleContainer legacy = new SimpleContainer(9);
        legacy.setItem(0, new ItemStack(Items.IRON_INGOT, 3));
        legacy.setItem(8, new ItemStack(Items.GOLD_INGOT));
        var legacyRestored = NpcSupplies.readLoot(NpcSupplies.decode(state(legacy).toString()));
        check(legacyRestored.getContainerSize() == 30 && legacyRestored.getItem(8).is(Items.GOLD_INGOT),
                "legacy slots keep their original contents");
        for (int slot = 9; slot < 30; slot++) check(legacyRestored.getItem(slot).isEmpty(),
                "expanding legacy storage never rerolls loot");

        SimpleContainer empty = new SimpleContainer(30);
        var transfer = NpcSupplies.transfer(state(empty).toString(), state(full).toString());
        var recipient = NpcSupplies.readLoot(NpcSupplies.decode(transfer.recipient()));
        var remains = NpcSupplies.readLoot(NpcSupplies.decode(transfer.remainder()));
        for (int slot = 0; slot < 30; slot++) {
            check(ItemStack.matches(full.getItem(slot), recipient.getItem(slot)), "scavenging reaches slot " + slot);
            check(remains.getItem(slot).isEmpty(), "transferred item leaves the body once");
        }

        SimpleContainer crowded = new SimpleContainer(30);
        for (int slot = 0; slot < 27; slot++) {
            ItemStack stack = new ItemStack(Items.STONE, 64);
            stack.getOrCreateTag().putInt("identity", slot);
            crowded.setItem(slot, stack);
        }
        ItemStack large = new ItemStack(Items.DIRT);
        large.getOrCreateTag().putInt("project_y_size_w", 3);
        large.getOrCreateTag().putInt("project_y_size_h", 2);
        SimpleContainer body = new SimpleContainer(30);
        body.setItem(29, large);
        check(!NpcSupplies.canTake(crowded, large), "empty backing slots do not bypass physical cell capacity");
        NpcSupplies.take(crowded, body);
        check(ItemStack.matches(body.getItem(29), large), "oversized scavenged loot stays on the body");

        crowded.setItem(27, new ItemStack(Items.IRON_INGOT, 60));
        crowded.setItem(28, new ItemStack(Items.GOLD_INGOT, 64));
        crowded.setItem(29, new ItemStack(Items.COPPER_INGOT, 64));
        body.setItem(0, new ItemStack(Items.IRON_INGOT, 10));
        check(NpcSupplies.canTake(crowded, body.getItem(0)), "compatible stack can merge in a full grid");
        NpcSupplies.take(crowded, body);
        check(crowded.getItem(27).getCount() == 64 && body.getItem(0).getCount() == 6,
                "partial merge conserves count and leaves the remainder on the body");
        check(!NpcSupplies.canTake(crowded, new ItemStack(Items.DIAMOND)), "full grid refuses a new item");
        System.out.println("NPC supplies: 30-slot save/load, legacy payloads, transfers and cell capacity passed; no game launched.");
    }

    private static CompoundTag state(SimpleContainer inventory) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
        NpcSupplies.writeLoot(state, inventory);
        return state;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
