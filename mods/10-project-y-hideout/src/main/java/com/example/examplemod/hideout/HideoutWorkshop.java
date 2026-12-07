package com.example.examplemod.hideout;

import com.example.examplemod.content.ModificationKitContent;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYArmorSync;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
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
    /** The item preview and session revision bind a purchase to one unchanged real suit. */
    public static String install(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "Мастерская недоступна.";
        String[] args = argument.split(":", 2);
        if (args.length != 2) return "Выберите улучшение.";
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "Костюм недоступен."; }
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "Костюм недоступен.";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "Костюм изменился.";
        var profile = com.example.examplemod.armor.ArmorProgression.profile(armor);
        var node = com.example.examplemod.armor.ArmorProgression.node(profile, args[1]);
        if (!com.example.examplemod.armor.ArmorProgression.canInstall(profile,
                com.example.examplemod.armor.ArmorProgression.state(armor), node)) return "Улучшение недоступно.";
        int price = com.example.examplemod.armor.ArmorProgression.price(profile, node);
        var data = HideoutService.state(player);
        int credit = Math.max(0, data.getInt("WorkshopCredit"));
        int kitCount = kits(player);
        Quote quote = quote(price, credit, kitCount);
        int due = quote.roubles();
        if (com.example.examplemod.inventory.ProjectYCurrency.getRoubles(player) < due) return "Недостаточно рублей.";
        ItemStack result = com.example.examplemod.armor.ArmorProgression.install(armor, node);
        if (quote.kits() > 0) {
            ItemStack consumed = ItemStack.EMPTY;
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                if (inventory.getItem(i).is(ModificationKitContent.KIT.get())) {
                    consumed = inventory.removeItem(i, 1);
                    break;
                }
            }
            if (consumed.isEmpty() || consumed.getCount() != 1 || !consumed.is(ModificationKitContent.KIT.get()))
                return "Не удалось использовать набор модификации.";
        }
        if (quote.credit() > 0) {
            data.putInt("WorkshopCredit", credit - quote.credit());
            HideoutData.get(player.serverLevel()).setDirty();
        }
        if (due > 0) com.example.examplemod.inventory.ProjectYCurrency.addRoubles(player, -due);
        if (slot == WORN) { worn.setItem(0, result); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, result);
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        return "";
    }

    /** Repairs a worn or carried suit completely or up to the player's available roubles. */
    public static String repair(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "Мастерская недоступна.";
        String[] args = argument.split(":", 2);
        int slot;
        try { slot = Integer.parseInt(args[0]); } catch (NumberFormatException error) { return "Костюм недоступен."; }
        boolean partial = args.length > 1 && "partial".equals(args[1]);
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "Костюм недоступен.";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "Костюм изменился.";
        if (!armor.isDamageableItem() || !armor.isDamaged()) return "Костюм не нуждается в ремонте.";
        int roubles = com.example.examplemod.inventory.ProjectYCurrency.getRoubles(player);
        int fullCost = com.example.examplemod.armor.ArmorDurability.repairCost(armor);
        if (!partial && roubles < fullCost) return "Недостаточно рублей.";
        var repaired = com.example.examplemod.armor.ArmorDurability.repair(armor, partial ? roubles : fullCost);
        if (repaired.restoredPoints() <= 0 || repaired.spentRoubles() <= 0) return "Недостаточно рублей.";
        com.example.examplemod.inventory.ProjectYCurrency.addRoubles(player, -repaired.spentRoubles());
        if (slot == WORN) { worn.setItem(0, repaired.stack()); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, repaired.stack());
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        return "";
    }
    public record Quote(int roubles, int kits, int credit) { }

    public static Quote quote(int price, int credit, int kits) {
        int cost = Math.max(0, price);
        if (cost == 0) return new Quote(0, 0, 0);
        if (kits > 0) return new Quote(0, 1, 0);
        int creditUsed = Math.min(cost, Math.max(0, credit));
        return new Quote(cost - creditUsed, 0, creditUsed);
    }
}
