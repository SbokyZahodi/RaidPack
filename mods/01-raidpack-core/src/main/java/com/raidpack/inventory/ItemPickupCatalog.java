package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.medical.MedicalItem;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraftforge.registries.ForgeRegistries;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Specific recorded objects take priority over broad material contacts. Common-side, no client loading. */
public final class ItemPickupCatalog {
    public record Definition(String key, List<String> items, List<String> prefixes, String semantic) { }
    private static final List<Definition> DEFINITIONS;
    private static final Map<String, String> EXACT = new HashMap<>();
    static {
        List<Definition> definitions = new ArrayList<>();
        try (var stream = ItemPickupCatalog.class.getResourceAsStream("/assets/raidpack/item_pickup_catalog.json")) {
            if (stream == null) throw new IllegalStateException("Missing bundled item pickup catalog");
            JsonObject catalog = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var entry : catalog.entrySet()) {
                String key = entry.getKey();
                if (!key.matches("[a-z0-9_]+")) throw new IllegalArgumentException("Invalid pickup group: " + key);
                JsonObject group = entry.getValue().getAsJsonObject();
                List<String> items = strings(group, "items"), prefixes = strings(group, "prefixes");
                String semantic = group.has("semantic") ? group.get("semantic").getAsString() : "";
                definitions.add(new Definition(key, items, prefixes, semantic));
                for (String id : items) {
                    if (EXACT.putIfAbsent(id, key) != null) throw new IllegalArgumentException("Duplicate pickup item: " + id);
                }
            }
        } catch (Exception error) { throw new IllegalStateException("Cannot read item pickup catalog", error); }
        DEFINITIONS = List.copyOf(definitions);
    }
    // The catalog is read while sound events are registered. Touch Minecraft
    // item registries only when resolving a live stack, not while parsing IDs.
    private static final class MaterialTags {
        private static final Map<LootItemMaterial, TagKey<Item>> VALUES = new EnumMap<>(LootItemMaterial.class);
        static {
            for (LootItemMaterial material : LootItemMaterial.values()) {
                VALUES.put(material, TagKey.create(Registries.ITEM, new ResourceLocation(ExampleMod.MODID, "loot_sound/" + material.key())));
            }
        }
    }
    private ItemPickupCatalog() { }
    private static List<String> strings(JsonObject object, String key) {
        if (!object.has(key)) return List.of();
        List<String> result = new ArrayList<>();
        for (var value : object.getAsJsonArray(key)) result.add(value.getAsString());
        return List.copyOf(result);
    }
    public static List<Definition> definitions() { return DEFINITIONS; }
    public static String forId(String id) {
        if (id == null) return null;
        String exact = EXACT.get(id);
        if (exact != null) return exact;
        for (Definition definition : DEFINITIONS) {
            for (String prefix : definition.prefixes()) if (id.startsWith(prefix)) return definition.key();
        }
        return null;
    }
    public static String gunGroup(String type) {
        return switch (type == null ? "" : type.toLowerCase(Locale.ROOT)) {
            case "pistol" -> "weapon_pistol";
            case "shotgun" -> "weapon_shotgun";
            case "sniper", "dmr" -> "weapon_dmr";
            default -> "weapon_rifle";
        };
    }
    /** Null means no confident object match; the caller retains its existing fallback. */
    public static String named(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(Items.POTION) && PotionUtils.getPotion(stack) == Potions.WATER) return "water_bottle";
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        String key = id == null ? null : forId(id.toString());
        if (key != null) return key;
        if (stack.getItem() instanceof IGun gun) {
            try { return TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).map(index -> gunGroup(index.getType())).orElse("weapon_rifle"); }
            catch (LinkageError | RuntimeException unavailable) { return "weapon_rifle"; }
        }
        if (stack.getItem() instanceof IAmmo) return "ammo";
        if (stack.getItem() instanceof ArmorItem armor) return armor.getEquipmentSlot() == EquipmentSlot.HEAD ? "helmet" : "armor";
        if (stack.getItem() instanceof com.raidpack.content.ModificationKitContent.KitItem
                || stack.getItem() instanceof com.raidpack.content.ModificationKitContent.SmallKitItem) return "repairkit";
        return null;
    }
    public static LootItemMaterial material(ItemStack stack) {
        for (LootItemMaterial material : LootItemMaterial.values()) if (stack.is(MaterialTags.VALUES.get(material))) return material;
        if (stack.getItem() instanceof IAmmo) return LootItemMaterial.AMMO;
        if (stack.getItem() instanceof IGun) return LootItemMaterial.METAL;
        if (stack.getItem() instanceof ArmorItem) return LootItemMaterial.CLOTH;
        if (stack.getItem() instanceof MedicalItem || stack.isEdible()) return LootItemMaterial.PACKAGING;
        return LootItemMaterial.GENERIC;
    }
    public static SoundEvent sound(ItemStack stack) {
        String key = named(stack);
        return key == null ? LootFoleySounds.item(material(stack)) : LootFoleySounds.pickup(key);
    }
}
