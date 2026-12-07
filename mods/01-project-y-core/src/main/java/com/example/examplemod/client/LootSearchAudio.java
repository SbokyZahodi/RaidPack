package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.LootFoleySounds;
import com.example.examplemod.inventory.LootItemMaterial;
import com.example.examplemod.inventory.LootSoundProfile;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ItemPickupCatalog;
import com.example.examplemod.medical.MedicalItem;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Screen-owned sounds: no queued audio survives completion, interruption or replacement. */
public final class LootSearchAudio {
    private static final Map<LootItemMaterial, TagKey<Item>> TAGS = new EnumMap<>(LootItemMaterial.class);
    static {
        for (LootItemMaterial material : LootItemMaterial.values()) {
            TAGS.put(material, TagKey.create(Registries.ITEM, new ResourceLocation(ExampleMod.MODID, "loot_sound/" + material.key())));
        }
    }
    private final List<SoundInstance> active = new ArrayList<>();
    private int revealsLeft;
    private int lastRevealTick;
    private int duration;
    private boolean skinning;

    public void start(ProjectYInventoryMenu menu, int ticks) {
        stop();
        Minecraft mc = Minecraft.getInstance();
        skinning = menu.isLootSkinning();
        duration = ticks;
        revealsLeft = skinning ? 0 : 3;
        lastRevealTick = -6;
        if (skinning) {
            play(ExampleMod.LOOT_SKIN.get(), .7F);
            return;
        }
        String blockId = "";
        if (mc.level != null && menu.getLootPosition() != null) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(mc.level.getBlockState(menu.getLootPosition()).getBlock());
            if (id != null) blockId = id.toString();
        }
        LootSoundProfile profile = LootSoundProfile.forContainer(menu.getLootKind(), blockId);
        play(LootFoleySounds.search(profile, ticks), .7F);
    }

    public void reveal(ItemStack stack, int tick) {
        // Contacts last at most 0.34 s; do not begin one that the deadline
        // would cut in half. A late reveal remains visually sufficient.
        if (skinning || stack.isEmpty() || revealsLeft <= 0 || tick - lastRevealTick < 6 || tick + 7 > duration) return;
        revealsLeft--;
        lastRevealTick = tick;
        play(LootFoleySounds.item(material(stack)), .20F);
    }

    public static LootItemMaterial material(ItemStack stack) {
        for (LootItemMaterial material : LootItemMaterial.values()) {
            if (stack.is(TAGS.get(material))) return material;
        }
        if (stack.getItem() instanceof IAmmo) return LootItemMaterial.AMMO;
        if (stack.getItem() instanceof IGun) return LootItemMaterial.METAL;
        if (stack.getItem() instanceof ArmorItem) return LootItemMaterial.CLOTH;
        if (stack.getItem() instanceof MedicalItem) return LootItemMaterial.PACKAGING;
        if (stack.isEdible()) return LootItemMaterial.PACKAGING;
        return LootItemMaterial.GENERIC;
    }

    public static void move(ItemStack stack) {
        if (stack.isEmpty()) return;
        ProjectYUiSounds.play(ItemPickupCatalog.sound(stack), 1.0F, .45F);
    }

    private void play(SoundEvent event, float volume) {
        Minecraft mc = Minecraft.getInstance();
        SoundInstance instance = SimpleSoundInstance.forUI(event, 1.0F, volume);
        active.add(instance);
        mc.getSoundManager().play(instance);
    }

    public void stop() {
        Minecraft mc = Minecraft.getInstance();
        for (SoundInstance sound : active) mc.getSoundManager().stop(sound);
        active.clear();
        revealsLeft = 0;
    }
}
