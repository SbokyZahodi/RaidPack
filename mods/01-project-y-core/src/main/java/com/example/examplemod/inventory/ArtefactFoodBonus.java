package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Turns the artefact food multiplier into extra (or missing) nutrition after a
 * meal. Only the difference is applied: vanilla has already eaten the stack by
 * the time this fires, so a +25% artefact adds a quarter of the item's value on
 * top instead of replacing the vanilla numbers.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArtefactFoodBonus {
    private ArtefactFoodBonus() {
    }

    @SubscribeEvent
    public static void onFinishUse(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        float multiplier = (float) ArtefactEquipment.effects(player).multiplier(Stat.FOOD);
        if (multiplier == 1.0F) {
            return;
        }
        ItemStack stack = event.getItem();
        if (stack.isEmpty() || !stack.isEdible()) {
            return;
        }
        // 1.20.1 exposes the entity-aware accessor on the item, not the stack.
        FoodProperties food = stack.getItem().getFoodProperties(stack, player);
        if (food == null || food.getNutrition() <= 0) {
            return;
        }
        int extraFood = Math.round((multiplier - 1.0F) * food.getNutrition());
        if (extraFood == 0) {
            return;
        }
        FoodData data = player.getFoodData();
        int foodLevel = data.getFoodLevel();
        int updatedFood = Math.max(0, Math.min(20, foodLevel + extraFood));
        if (updatedFood != foodLevel) {
            data.setFoodLevel(updatedFood);
        }
        float extraSaturation = extraFood * food.getSaturationModifier() * 2.0F;
        float updatedSaturation = data.getSaturationLevel() + extraSaturation;
        data.setSaturation(Math.max(0.0F, Math.min(updatedFood, updatedSaturation)));
    }
}
