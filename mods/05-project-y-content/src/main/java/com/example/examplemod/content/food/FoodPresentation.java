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

/**
 * Visual identities of field foods and the four prepared kitchen meals. Bread, stew and sausage still reuse the
 * adapted STALKER resource-pack items; the energy drink is Project Y's own item
 * ({@link EnergyDrinkContent}) instead of the vanilla milk bucket, and the canned corn, chocolate,
 * protein bar and field ration box are Project Y items with their own meshes ({@link FieldFoodContent}).
 *
 * <p>The STALKER pack only replaces textures, so the retextured vanilla ids would keep vanilla names (a sausage
 * reading as "Golden Carrot"). {@code assets/minecraft/lang} in this module renames exactly those two ids to the
 * food they look like; see {@code _dev/docs/workflow/food-presentations.md}.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public enum FoodPresentation {
    BREAD("minecraft:bread", "bread", 72),
    STEW("minecraft:cooked_beef", "stew", 110),
    ENERGY("examplemod:energy_drink", "energy", 82),
    SAUSAGE("minecraft:golden_carrot", "sausage", 78),
    TRAIL("examplemod:trail_breakfast", "stew", 110, FoodUseMotion.Kind.STEW),
    HEARTY("examplemod:hearty_stew", "hearty", 90, FoodUseMotion.Kind.PORRIDGE),
    PORRIDGE("examplemod:mushroom_buckwheat", "porridge", 90),
    TEA("examplemod:berry_tea", "tea", 76),
    /** Field sweets: a second tin can, a chocolate bar and a protein bar. */
    CORN("examplemod:canned_corn", "corn", 110, FoodUseMotion.Kind.CORN),
    CHOCOLATE("examplemod:chocolate", "chocolate", 72, FoodUseMotion.Kind.CHOCOLATE),
    PROTEIN("examplemod:protein_bar", "protein_bar", 78, FoodUseMotion.Kind.PROTEIN),
    /** Field ration carton: tear the top and take out two galettes. */
    IRP("examplemod:irp", "irp", 110, FoodUseMotion.Kind.IRP);

    private static final FoodPresentation[] VALUES = values();

    /** Registry id of the stack this entry presents; the energy can is its own item. */
    public final ResourceLocation itemId;
    public final String modelName;
    public final int ticks;
    public final FoodUseMotion.Kind motion;

    FoodPresentation(String itemId, String modelName, int ticks) {
        this(itemId, modelName, ticks, null);
    }

    FoodPresentation(String itemId, String modelName, int ticks, FoodUseMotion.Kind motion) {
        this.itemId = new ResourceLocation(itemId);
        this.modelName = modelName;
        this.ticks = ticks;
        this.motion = motion == null ? FoodUseMotion.Kind.valueOf(name()) : motion;
    }

    public boolean hasLid() {
        return motion == FoodUseMotion.Kind.STEW || motion == FoodUseMotion.Kind.CORN
                || motion == FoodUseMotion.Kind.IRP || motion == FoodUseMotion.Kind.ENERGY;
    }
    public boolean usesSpoon() {
        return motion == FoodUseMotion.Kind.STEW || motion == FoodUseMotion.Kind.CORN
                || motion == FoodUseMotion.Kind.PORRIDGE;
    }
    public boolean usesHelper() { return usesSpoon() || motion == FoodUseMotion.Kind.ENERGY || motion == FoodUseMotion.Kind.IRP; }

    /** Bars are eaten down from the top and swap to their bitten meshes. */
    public boolean usesBites() {
        return motion == FoodUseMotion.Kind.BREAD || motion == FoodUseMotion.Kind.SAUSAGE
                || motion == FoodUseMotion.Kind.CHOCOLATE || motion == FoodUseMotion.Kind.PROTEIN
                || motion == FoodUseMotion.Kind.IRP;
    }

    public ResourceLocation model(String suffix) {
        return new ResourceLocation(ExampleMod.MODID, "item/food/" + modelName + suffix);
    }

    public static FoodPresentation of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) return null;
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
