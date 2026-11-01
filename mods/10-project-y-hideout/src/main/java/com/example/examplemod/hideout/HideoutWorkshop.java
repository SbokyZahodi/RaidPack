package com.example.examplemod.hideout;

import com.example.examplemod.armor.ArmorModifications;
import com.example.examplemod.content.ModificationKitContent;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYArmorSync;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.network.ProjectYNotifications;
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
    /**
     * Opens one kit and applies the module the server rolls.
     *
     * <p>The client only names the suit: the module comes from
     * {@link ArmorModifications#randomId} and always replaces whatever the suit already carries.
     * A legacy {@code "slot:module"} argument is tolerated but its module is ignored, so older
     * screens cannot pick the outcome.</p>
     */
    public static String install(ServerPlayer player, String argument, List<Armor> expected) {
        if (!HideoutService.state(player).getBoolean("workshop")) return "Мастерская ещё не установлена.";
        String[] args = argument.split(":", -1);
        int slot;
        try { slot = Integer.parseInt(args[0].trim()); } catch (NumberFormatException error) { return "Выберите броню."; }
        var preview = expected.stream().filter(a -> a.slot == slot).findFirst().orElse(null);
        var inventory = ProjectYBackpackInventory.of(player);
        var worn = ProjectYArmorStorage.loadFor(player);
        if (slot < WORN || slot >= inventory.getContainerSize() || preview == null) return "Броня недоступна.";
        ItemStack armor = slot == WORN ? worn.getArmor() : inventory.getItem(slot);
        if (!ItemStack.matches(armor, preview.stack)) return "Броня изменилась. Выберите её заново.";
        int kitSlot = -1;
        for (int i = 0; i < inventory.getContainerSize(); i++) if (inventory.getItem(i).is(ModificationKitContent.KIT.get())) { kitSlot = i; break; }
        if (kitSlot < 0) return "Нужен набор модификаций из рейда.";
        String current = ArmorModifications.module(armor);
        String rolled = ArmorModifications.randomId(current, player.getRandom());
        if (rolled == null || rolled.isBlank()) return "Набор не удалось вскрыть. Попробуйте позже.";
        ItemStack result = ArmorModifications.install(armor, rolled);
        // All validation and the roll precede the mutation; the suit itself needs no extra space.
        inventory.removeItem(kitSlot, 1);
        if (slot == WORN) { worn.setItem(0, result); ProjectYArmorSync.syncPlayer(player); }
        else inventory.setItem(slot, result);
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        ProjectYNotifications.notify(player, "Вскрыт набор: " + ArmorModifications.title(rolled)
                + " — " + ArmorModifications.description(rolled));
        return "";
    }
}
