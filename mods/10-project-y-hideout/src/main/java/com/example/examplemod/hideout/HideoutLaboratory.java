package com.example.examplemod.hideout;

import com.example.examplemod.content.MutagenContent;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.ArrayList;
import java.util.List;

public final class HideoutLaboratory {
    public record Ingredient(String item, int count) {
        public ItemStack stack() { return new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation("examplemod", item)), count); }
    }
    public record Recipe(String id, List<Ingredient> ingredients) {
        public ItemStack output() { return new ItemStack(id.equals("mobility") ? MutagenContent.MOBILITY.get() : MutagenContent.PROTECTION.get()); }
    }
    public static final List<Recipe> RECIPES = List.of(
            new Recipe("mobility", List.of(new Ingredient("mutant_part_dog", 2), new Ingredient("mutant_part_pseudodog", 1))),
            new Recipe("protection", List.of(new Ingredient("mutant_part_boar", 2), new Ingredient("mutant_part_flesh", 2))));
    private HideoutLaboratory() { }
    public static int count(ServerPlayer player, Ingredient ingredient) {
        var inv = ProjectYBackpackInventory.of(player); int count = 0;
        var item = ingredient.stack().getItem();
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(item)) count += inv.getItem(i).getCount();
        return count;
    }
    public static String craft(ServerPlayer player, String id) {
        if (!HideoutService.state(player).getBoolean("laboratory")) return "Лаборатория ещё не оборудована.";
        Recipe recipe = RECIPES.stream().filter(r -> r.id.equals(id)).findFirst().orElse(null);
        if (recipe == null) return "Рецепт недоступен.";
        for (Ingredient ingredient : recipe.ingredients) if (count(player, ingredient) < ingredient.count)
            return "Недостаточно частей мутантов.";
        var inventory = ProjectYBackpackInventory.of(player);
        List<ItemStack> before = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) before.add(inventory.getItem(i).copy());
        for (Ingredient ingredient : recipe.ingredients) {
            int need = ingredient.count;
            for (int i = 0; i < inventory.getContainerSize() && need > 0; i++) {
                if (!inventory.getItem(i).is(ingredient.stack().getItem())) continue;
                int take = Math.min(need, inventory.getItem(i).getCount());
                inventory.removeItem(i, take); need -= take;
            }
        }
        ItemStack output = recipe.output();
        if (!ProjectYPickupRelay.addBackpackFirst(player.getInventory(), output, false).isEmpty()) {
            for (int i = 0; i < before.size(); i++) inventory.setItem(i, before.get(i));
            inventory.setChanged(); return "Нет места для мутагена. Ингредиенты сохранены.";
        }
        inventory.setChanged(); player.inventoryMenu.broadcastChanges();
        ProjectYNotifications.itemReceived(player, output, net.minecraft.network.chat.Component.literal("Лаборатория"));
        return "";
    }
}
