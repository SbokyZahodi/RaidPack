package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Visual identities of the existing STALKER pack foods; vanilla effects remain authoritative. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public enum FoodPresentation {
    BREAD("bread", "bread", 72),
    STEW("cooked_beef", "stew", 110),
    ENERGY("milk_bucket", "energy", 82),
    SAUSAGE("golden_carrot", "sausage", 78);

    public final String vanillaId;
    public final String modelName;
    public final int ticks;

    FoodPresentation(String vanillaId, String modelName, int ticks) {
        this.vanillaId = vanillaId;
        this.modelName = modelName;
        this.ticks = ticks;
    }

    public ResourceLocation model(String suffix) {
        return new ResourceLocation(ExampleMod.MODID, "item/food/" + modelName + suffix);
    }

    public static FoodPresentation of(ItemStack stack) {
        if (stack.is(Items.BREAD)) return BREAD;
        if (stack.is(Items.COOKED_BEEF)) return STEW;
        if (stack.is(Items.MILK_BUCKET)) return ENERGY;
        if (stack.is(Items.GOLDEN_CARROT)) return SAUSAGE;
        return null;
    }

    @SubscribeEvent
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        FoodPresentation food = of(event.getItem());
        // Runs on both logical sides: the server still finishes and consumes
        // the real stack, and clients use the same countdown for their poses.
        if (food != null) event.setDuration(food.ticks);
    }

    @SubscribeEvent
    public static void onVanillaUseSound(PlayLevelSoundEvent event) {
        if (event.getSound() == null) return;
        SoundEvent sound = event.getSound().value();
        if (sound != SoundEvents.GENERIC_EAT && sound != SoundEvents.GENERIC_DRINK
                && sound != SoundEvents.PLAYER_BURP) return;
        if (event instanceof PlayLevelSoundEvent.AtEntity atEntity && atEntity.getEntity() instanceof Player player) {
            if (player.isUsingItem() && of(player.getUseItem()) != null) event.setCanceled(true);
            return;
        }
        if (!(event instanceof PlayLevelSoundEvent.AtPosition atPosition)) return;
        Vec3 pos = atPosition.getPosition();
        for (Player player : event.getLevel().players()) {
            if (player.distanceToSqr(pos) > 1.0D || !player.isUsingItem() || of(player.getUseItem()) == null) continue;
            event.setCanceled(true);
            return;
        }
    }
}
