package com.raidpack.hideout;

import com.raidpack.content.ModificationKitContent;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYArmorSync;
import com.raidpack.inventory.ProjectYBackpackInventory;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** Inventory selectors operate on existing stacks, without a temporary item escrow. */
public final class HideoutWorkshop {
    public record Armor(int slot, ItemStack stack) { }
    public static final int WORN = -1;
    private HideoutWorkshop() { }
    public static List<Armor> armors(ServerPlayer player) {
        var result = new ArrayList<Armor>();
        ItemStack worn = ProjectYArmorStorage.loadFor(player).getArmor();
        if (!worn.isEmpty()) result.add(new Armor(WORN, worn.copy()));
        var inventory = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (ProjectYArmorStorage.isChestArmor(stack) && stack.getCount() == 1) result.add(new Armor(i, stack.copy()));
        }
        return List.copyOf(result);
    }
    public static int kits(ServerPlayer player) {
        var inv = ProjectYBackpackInventory.of(player); int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(ModificationKitContent.KIT.get())) count += inv.getItem(i).getCount();
        return count;
    }
    public static int smallKits(ServerPlayer player) {
        var inv = ProjectYBackpackInventory.of(player); int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(ModificationKitContent.SMALL_KIT.get())) count += inv.getItem(i).getCount();
        return count;
    }
    /** The item preview and session revision bind a purchase to one unchanged real suit. */
    public static String install(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "g2.workshop.unavailable";
        String[] args = argument.split(":", 2);
        if (args.length != 2) return "g2.workshop.select_upgrade";
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "g2.workshop.suit_unavailable"; }
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "g2.workshop.suit_unavailable";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "g2.workshop.suit_changed";
        var profile = com.raidpack.armor.ArmorProgression.profile(armor);
        var node = com.raidpack.armor.ArmorProgression.node(profile, args[1]);
        if (!com.raidpack.armor.ArmorProgression.canInstall(profile,
                com.raidpack.armor.ArmorProgression.state(armor), node)) return "g2.workshop.upgrade_unavailable";
        int price = com.raidpack.armor.ArmorProgression.price(profile, node);
        var data = HideoutService.state(player);
        int credit = Math.max(0, data.getInt("WorkshopCredit"));
        Quote quote = quote(price, credit);
        int due = quote.roubles();
        if (com.raidpack.inventory.ProjectYCurrency.getRoubles(player) < due) return "g2.hideout.not_enough_roubles";
        ItemStack result = com.raidpack.armor.ArmorProgression.install(armor, node);
        if (quote.credit() > 0) {
            data.putInt("WorkshopCredit", credit - quote.credit());
            HideoutData.get(player.serverLevel()).setDirty();
        }
        if (due > 0) com.raidpack.inventory.ProjectYCurrency.addRoubles(player, -due);
        if (slot == WORN) { worn.setItem(0, result); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, result);
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        com.raidpack.achievement.ProjectYAchievements.onArmorUpgraded(player, result);
        return "";
    }

    /** Finishes an entire branch up to a chosen tier-3 node by consuming one small modification kit. */
    public static String installBranch(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "g2.workshop.unavailable";
        String[] args = argument.split(":", 2);
        if (args.length != 2) return "g2.workshop.select_upgrade";
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "g2.workshop.suit_unavailable"; }
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "g2.workshop.suit_unavailable";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "g2.workshop.suit_changed";
        var profile = com.raidpack.armor.ArmorProgression.profile(armor);
        var node = com.raidpack.armor.ArmorProgression.node(profile, args[1]);
        if (!com.raidpack.armor.ArmorProgression.canInstallBranch(profile,
                com.raidpack.armor.ArmorProgression.state(armor), node)) return "g2.workshop.upgrade_unavailable";
        if (smallKits(player) <= 0) return "g2.workshop.needs_small_kit";
        ItemStack result = com.raidpack.armor.ArmorProgression.installBranch(armor, node);
        ItemStack consumed = ItemStack.EMPTY;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(ModificationKitContent.SMALL_KIT.get())) {
                consumed = inventory.removeItem(i, 1);
                break;
            }
        }
        if (consumed.isEmpty() || consumed.getCount() != 1 || !consumed.is(ModificationKitContent.SMALL_KIT.get())) {
            return "g2.workshop.small_kit_failed";
        }
        if (slot == WORN) { worn.setItem(0, result); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, result);
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        com.raidpack.achievement.ProjectYAchievements.onArmorUpgraded(player, result);
        return "";
    }

    /** Installs a final specialization on a fully upgraded suit by consuming one modification kit. */
    public static String specialize(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "g2.workshop.unavailable";
        String[] args = argument.split(":", 2);
        if (args.length != 2) return "g2.workshop.select_upgrade";
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "g2.workshop.suit_unavailable"; }
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "g2.workshop.suit_unavailable";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "g2.workshop.suit_changed";
        var profile = com.raidpack.armor.ArmorProgression.profile(armor);
        var spec = com.raidpack.armor.ArmorProgression.Specialization.byId(args[1]);
        if (profile == null || spec == com.raidpack.armor.ArmorProgression.Specialization.NONE) {
            return "g2.workshop.upgrade_unavailable";
        }
        var currentState = com.raidpack.armor.ArmorProgression.state(armor);
        if (!com.raidpack.armor.ArmorProgression.isFullyUpgraded(profile, currentState)) {
            return "g2.workshop.spec_requires_full";
        }
        if (currentState.specialization() == spec) {
            return "g2.workshop.spec_already_installed";
        }
        if (kits(player) <= 0) {
            return "g2.workshop.needs_kit";
        }
        ItemStack result = com.raidpack.armor.ArmorProgression.specialize(armor, spec);
        ItemStack consumed = ItemStack.EMPTY;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(ModificationKitContent.KIT.get())) {
                consumed = inventory.removeItem(i, 1);
                break;
            }
        }
        if (consumed.isEmpty() || consumed.getCount() != 1 || !consumed.is(ModificationKitContent.KIT.get())) {
            return "g2.workshop.kit_failed";
        }
        if (slot == WORN) { worn.setItem(0, result); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, result);
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        return "";
    }

    /** Repairs a worn or carried suit completely or up to the player's available roubles. */
    public static String repair(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "g2.workshop.unavailable";
        String[] args = argument.split(":", 2);
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "g2.workshop.suit_unavailable"; }
        boolean partial = args.length > 1 && "partial".equals(args[1]);
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "g2.workshop.suit_unavailable";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "g2.workshop.suit_changed";
        if (!armor.isDamageableItem() || !armor.isDamaged()) return "g2.workshop.no_repair_needed";
        int roubles = com.raidpack.inventory.ProjectYCurrency.getRoubles(player);
        int fullCost = com.raidpack.armor.ArmorDurability.repairCost(armor);
        if (!partial && roubles < fullCost) return "g2.hideout.not_enough_roubles";
        var repaired = com.raidpack.armor.ArmorDurability.repair(armor, partial ? roubles : fullCost);
        if (repaired.restoredPoints() <= 0 || repaired.spentRoubles() <= 0) return "g2.hideout.not_enough_roubles";
        com.raidpack.inventory.ProjectYCurrency.addRoubles(player, -repaired.spentRoubles());
        if (slot == WORN) { worn.setItem(0, repaired.stack()); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, repaired.stack());
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        return "";
    }
    public record Quote(int roubles, int kits, int credit) { }

    public static Quote quote(int price, int credit) {
        int cost = Math.max(0, price);
        if (cost == 0) return new Quote(0, 0, 0);
        int creditUsed = Math.min(cost, Math.max(0, credit));
        return new Quote(cost - creditUsed, 0, creditUsed);
    }

    /** Tree upgrades are paid with roubles/legacy credit only; kits are reserved for specializations. */
    public static Quote quote(int price, int credit, int kits) {
        return quote(price, credit);
    }
}
