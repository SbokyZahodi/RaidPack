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
        List<ItemStack> refit = empty();
        for (int slot = 0; slot < refit.size(); slot++) refit.set(slot, new ItemStack(Items.STONE, 64));
        refit.set(0, new ItemStack(Items.STICK));
        refit.set(50, new ItemStack(Items.DIAMOND));
        ItemStack upgraded = new ItemStack(Items.STICK);
        upgraded.getOrCreateTag().putString("attachment", "retained");
        var exchange = BackpackInsertion.prepareRefit(refit, 0, Map.of(), 50, upgraded, List.of(new ItemStack(Items.EMERALD)));
        require(exchange != null && exchange.result().get(50).is(Items.EMERALD)
                && "retained".equals(exchange.result().get(0).getTag().getString("attachment")),
                "owned attachment frees exactly the cell needed to return the removed part");
        require(refit.get(50).is(Items.DIAMOND) && !refit.get(0).hasTag(), "refit planning does not mutate the held gun or owned part");
        require(BackpackInsertion.prepareRefit(refit, 0, Map.of(), 50, upgraded,
                List.of(new ItemStack(Items.EMERALD), new ItemStack(Items.GOLD_INGOT))) == null,
                "refit rejects both gun change and consumption when returned ammo cannot also fit");
        require(refit.get(50).is(Items.DIAMOND), "failed refit retains owned attachment");
        require(BackpackInsertion.prepareRefit(refit, 0, Map.of(), -1, upgraded, List.of(new ItemStack(Items.EMERALD))) == null,
                "paid part cannot displace items in a full backpack");
        verifyUnheldRefit();
        System.out.println("BackpackInsertion: atomic admission/refit, selected backpack/equipment weapons, preserved hand, full grid, extra slots, merging and NBT passed; no game launched.");
    }

    private static void verifyUnheldRefit() {
        List<ItemStack> slots = empty();
        slots.set(0, new ItemStack(Items.APPLE, 3));
        slots.get(0).getOrCreateTag().putString("active", "preserved");
        slots.set(50, new ItemStack(Items.STICK));
        slots.set(10, new ItemStack(Items.DIAMOND));
        ItemStack upgraded = new ItemStack(Items.STICK);
        upgraded.getOrCreateTag().putString("attachment", "new_part");
        var plan = BackpackInsertion.prepareRefit(slots, 0, Map.of(), 10, 50, upgraded,
                List.of(new ItemStack(Items.EMERALD), new ItemStack(Items.GOLD_NUGGET, 23)));
        require(plan != null && ItemStack.matches(slots.get(0), plan.result().get(0)),
                "refitting the last backpack slot preserves the held item, count and NBT");
        require("new_part".equals(plan.result().get(50).getTag().getString("attachment"))
                && count(plan.result(), Items.DIAMOND) == 0 && count(plan.result(), Items.EMERALD) == 1
                && count(plan.result(), Items.GOLD_NUGGET) == 23,
                "unheld refit targets exactly the selected gun and returns its part/ammo");
        require(!slots.get(50).hasTag() && slots.get(10).is(Items.DIAMOND), "unheld preflight preserves the source");
        var stored = BackpackInsertion.prepareRefit(slots, 0, Map.of(), 10, -1, upgraded, List.of(new ItemStack(Items.EMERALD)));
        require(stored != null && ItemStack.matches(slots.get(0), stored.result().get(0))
                && ItemStack.matches(slots.get(50), stored.result().get(50)),
                "refitting a dedicated equipment weapon changes neither the hand nor other backpack guns");
        require(BackpackInsertion.prepareRefit(slots, 0, Map.of(), 50, 50, upgraded, List.of()) == null,
                "selected gun cannot be consumed as a found attachment");
        require(BackpackInsertion.prepareRefit(slots, 0, Map.of(), -1, 51, upgraded, List.of()) == null,
                "out of range weapon selection is rejected");
        slots.set(0, new ItemStack(Items.DIAMOND, 2));
        slots.get(0).getOrCreateTag().putString("project_y_active_weapon", "hand-token");
        slots.get(0).getOrCreateTag().putString("part-data", "preserved");
        ItemStack component = ProjectYWeaponLoadout.copyWithoutActiveMarker(slots.get(0).copyWithCount(1));
        require(!component.getTag().contains("project_y_active_weapon")
                && "preserved".equals(component.getTag().getString("part-data"))
                && slots.get(0).getTag().contains("project_y_active_weapon"),
                "embedding a held attachment strips its active identity while preserving the source and component data");
        var heldPart = BackpackInsertion.prepareRefit(slots, 0, Map.of(), 0, 50, upgraded, List.of());
        require(heldPart != null && heldPart.result().get(0).getCount() == 1
                && "hand-token".equals(heldPart.result().get(0).getTag().getString("project_y_active_weapon")),
                "a found part can be used from the hand without drawing the selected gun");
        for (int i = 0; i < slots.size(); i++) slots.set(i, new ItemStack(Items.STONE, 64));
        slots.set(0, new ItemStack(Items.APPLE)); slots.set(50, new ItemStack(Items.STICK));
        require(BackpackInsertion.prepareRefit(slots, 0, Map.of(), -1, 50, upgraded,
                List.of(new ItemStack(Items.EMERALD))) == null, "unheld upgrade is atomic when its old part cannot fit");
        require(!slots.get(50).hasTag() && slots.get(0).is(Items.APPLE), "rejected unheld refit preserves both guns/hand");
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
