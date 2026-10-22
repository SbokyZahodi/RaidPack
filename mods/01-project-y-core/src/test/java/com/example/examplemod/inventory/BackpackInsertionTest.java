package com.example.examplemod.inventory;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Registry-only regression; no client, server or world is launched. */
public final class BackpackInsertionTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        List<ItemStack> empty = empty();
        empty.set(0, new ItemStack(Items.STICK));
        ItemStack contents = new ItemStack(Items.DIAMOND, 12);
        contents.getOrCreateTag().putString("owner", "retained");
        var plan = BackpackInsertion.prepare(empty, 0, Map.of(), List.of(new ItemStack(Items.OAK_STAIRS), contents));
        require(plan != null && count(plan.result(), Items.OAK_STAIRS) == 1 && count(plan.result(), Items.DIAMOND) == 12,
                "furniture and contents fit together");
        require(plan.result().get(0).is(Items.STICK) && empty.get(9).isEmpty(), "planning preserves hand and source inventory");
        require(plan.result().stream().anyMatch(s -> s.hasTag() && "retained".equals(s.getTag().getString("owner"))), "contents retain NBT");
        require(contents.getCount() == 12, "incoming stack is not consumed during preflight");

        List<ItemStack> full = empty();
        for (int slot = 0; slot < full.size(); slot++) full.set(slot, new ItemStack(Items.STONE, 64));
        full.set(0, ItemStack.EMPTY);
        require(BackpackInsertion.prepare(full, 0, Map.of(), List.of(new ItemStack(Items.OAK_STAIRS))) == null,
                "empty reserved hand cannot accept furniture");
        full.set(50, ItemStack.EMPTY);
        require(BackpackInsertion.prepare(full, 0, Map.of(), List.of(new ItemStack(Items.OAK_STAIRS), contents)) == null,
                "whole pickup rejected when furniture fits but contents do not");
        require(full.get(50).isEmpty() && full.get(9).getCount() == 64, "failed preflight makes no partial insertion");
        require(BackpackInsertion.prepare(full, 0, Map.of(), List.of(new ItemStack(Items.OAK_STAIRS))) != null,
                "last extra backpack slot accepts the furniture");

        full.set(9, new ItemStack(Items.DIAMOND, 60));
        var merged = BackpackInsertion.prepare(full, 0, Map.of(), List.of(new ItemStack(Items.OAK_STAIRS), new ItemStack(Items.DIAMOND, 4)));
        require(merged != null && merged.result().get(9).getCount() == 64 && merged.result().get(50).is(Items.OAK_STAIRS),
                "contents can merge without requiring another grid cell");
        ItemStack large = new ItemStack(Items.OAK_STAIRS);
        large.getOrCreateTag().putInt("project_y_size_w", 2);
        large.getOrCreateTag().putInt("project_y_size_h", 2);
        require(BackpackInsertion.prepare(full, 0, Map.of(), List.of(large)) == null,
                "empty backing slot cannot hide a footprint larger than the free grid area");
        System.out.println("BackpackInsertion: atomic admission, full grid, extra slots, merging, NBT and reserved hand passed; no game launched.");
    }

    private static List<ItemStack> empty() {
        var slots = new ArrayList<ItemStack>();
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) slots.add(ItemStack.EMPTY);
        return slots;
    }
    private static int count(List<ItemStack> slots, net.minecraft.world.item.Item item) {
        return slots.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
