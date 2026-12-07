package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** Models, sounds and use timings for the Project Y food roster. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public enum FoodPresentation {
    BREAD("minecraft:bread", "bread", 72),
    STEW("minecraft:cooked_beef", "stew", 110),
    ENERGY("examplemod:energy_drink", "energy", 82),
    SAUSAGE("minecraft:golden_carrot", "sausage", 78);

    private static final FoodPresentation[] VALUES = values();

    /** Registry id of the stack this entry presents; the energy can is its own item. */
    public final ResourceLocation itemId;
    public final String modelName;
    public final int ticks;
    public final FoodUseMotion.Kind motion;

    FoodPresentation(String itemId, String modelName, int ticks) {
        this.itemId = new ResourceLocation(itemId);
        this.modelName = modelName;
        this.ticks = ticks;
        this.motion = FoodUseMotion.Kind.valueOf(name());
    }

    public boolean hasLid() { return this == STEW || this == ENERGY; }

    public boolean usesSpoon() { return this == STEW; }

    public boolean usesHelper() { return hasLid(); }

    public boolean usesBites() { return this == BREAD || this == SAUSAGE; }

    public ItemStack stack() {
        return new ItemStack(ForgeRegistries.ITEMS.getValue(itemId));
    }

    public ResourceLocation model(String suffix) {
        return new ResourceLocation(ExampleMod.MODID, "item/food/" + modelName + suffix);
    }

    public static FoodPresentation of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        return byId(ForgeRegistries.ITEMS.getKey(stack.getItem()));
    }

    public static FoodPresentation byId(ResourceLocation id) {
        for (FoodPresentation food : VALUES) {
            if (food.itemId.equals(id)) return food;
        }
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
