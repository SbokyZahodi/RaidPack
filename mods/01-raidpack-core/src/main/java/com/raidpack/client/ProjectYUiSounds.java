package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

/** Local UI cues for Project Y screens and loadout switching. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ProjectYUiSounds {
    /** Real recordings/samples lose believability once pitch-shifted hard; keep close to native. */
    private static final float[] PITCH_VARIANTS = {0.97F, 1.0F, 1.03F};
    private static int variant = 0;
    private static SimpleSoundInstance backpackCue;
    private static SimpleSoundInstance pdaPowerCue;

    private ProjectYUiSounds() {
    }

    /** Cycles subtle pitch/micro-timing variation so repeats do not sound looped. */
    private static float nextPitch() {
        variant = (variant + 1) % PITCH_VARIANTS.length;
        return PITCH_VARIANTS[variant];
    }

    public static void click() {
        play(ExampleMod.UI_CLICK, 1.0F, 0.72F);
    }

    /** Use the same click for vanilla and third-party widgets that play Minecraft's button event. */
    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (event.getSound() != null
                && SoundEvents.UI_BUTTON_CLICK.value().getLocation().equals(event.getSound().getLocation())) {
            event.setSound(SimpleSoundInstance.forUI(ExampleMod.UI_CLICK.get(), 1.0F, 0.72F));
        }
    }

    public static void backpackOpen() {
        playBackpackCue(ExampleMod.UI_BACKPACK_OPEN);
    }

    public static void backpackClose() {
        playBackpackCue(ExampleMod.UI_BACKPACK_CLOSE);
    }

    /** Opening and closing are a recorded pair; a quick toggle replaces the previous gesture. */
    private static void playBackpackCue(RegistryObject<SoundEvent> event) {
        stopBackpackCue();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            backpackCue = SimpleSoundInstance.forUI(event.get(), 1.0F, 0.62F);
            minecraft.getSoundManager().play(backpackCue);
        }
    }

    public static void stopBackpackCue() {
        if (backpackCue != null) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.getSoundManager().stop(backpackCue);
            }
            backpackCue = null;
        }
    }

    public static void itemPickup() {
        play(ExampleMod.UI_ITEM_PICKUP, nextPitch(), 0.66F);
    }

    public static void itemPickup(ItemStack stack) {
        LootSearchAudio.move(stack);
    }

    public static void itemPlace() {
        play(ExampleMod.UI_ITEM_PLACE, nextPitch(), 0.70F);
    }

    public static void itemPlace(ItemStack stack) {
        LootSearchAudio.move(stack);
    }

    public static void itemDeny() {
        play(ExampleMod.UI_ITEM_DENY, 0.96F, 0.60F);
    }

    public static void itemDrop() {
        play(ExampleMod.UI_ITEM_DROP, 0.98F, 0.72F);
    }

    public static void armorEquip() {
        play(ExampleMod.UI_ARMOR_EQUIP, 1.0F, 0.78F);
    }

    public static void armorUnequip() {
        play(ExampleMod.UI_ARMOR_EQUIP, 1.05F, 0.68F);
    }

    public static void sort() {
        play(ExampleMod.UI_SORT, 0.98F, 0.74F);
    }

    public static void pdaOpen() {
        stopPdaPower();
        play(ExampleMod.UI_PDA_OPEN, 1.0F, 0.70F);
    }

    public static void pdaPowerOn() {
        playPdaPowerCue(ExampleMod.UI_PDA_POWER_ON, 0.80F);
    }

    public static void pdaPowerOff() {
        playPdaPowerCue(ExampleMod.UI_PDA_POWER_OFF, 0.76F);
    }

    private static void playPdaPowerCue(RegistryObject<SoundEvent> event, float volume) {
        stopPdaPower();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            pdaPowerCue = SimpleSoundInstance.forUI(event.get(), 1.0F, volume);
            minecraft.getSoundManager().play(pdaPowerCue);
        }
    }

    public static void stopPdaPower() {
        if (pdaPowerCue != null) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.getSoundManager().stop(pdaPowerCue);
            }
            pdaPowerCue = null;
        }
    }

    public static void pdaClose() {
        stopPdaPower();
        play(ExampleMod.UI_PDA_CLOSE, 0.98F, 0.66F);
    }

    public static void pdaTab() {
        play(ExampleMod.UI_PDA_TAB, 1.0F, 0.72F);
    }

    public static void confirm() {
        play(ExampleMod.UI_CONFIRM, 1.0F, 0.80F);
    }

    public static void coin() {
        play(ExampleMod.UI_COIN, nextPitch(), 0.72F);
    }

    public static void drawLoadout(int loadoutSlot) {
        if (loadoutSlot < ProjectYWeaponLoadout.WEAPON_SLOT_COUNT) {
            play(ExampleMod.UI_WEAPON_DRAW, nextPitch(), 0.72F);
        } else {
            play(ExampleMod.UI_QUICKSLOT, nextPitch(), 0.72F);
        }
    }

    public static void equipMenuSlot(int menuSlot) {
        if (menuSlot == ProjectYInventoryMenu.ARMOR_SLOT || menuSlot == ProjectYInventoryMenu.NVG_SLOT) {
            armorEquip();
            return;
        }
        int loadoutSlot = menuSlot - ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        if (loadoutSlot >= 0 && loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT) {
            drawLoadout(loadoutSlot);
            return;
        }
        itemPlace();
    }

    public static void play(RegistryObject<SoundEvent> event, float pitch, float volume) {
        play(event.get(), pitch, volume);
    }

    public static void play(SoundEvent event, float pitch, float volume) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
        }
    }
}
