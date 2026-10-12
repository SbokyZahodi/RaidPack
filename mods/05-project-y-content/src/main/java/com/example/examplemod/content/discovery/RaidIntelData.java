package com.example.examplemod.content.discovery;

import com.example.examplemod.ExampleMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** PDA metadata intentionally contains no exact cache coordinates. */
public final class RaidIntelData {
    private static final String ROOT = "project_y_raid_intel";

    private RaidIntelData() { }

    public static boolean hasIntel(ItemStack stack) {
        return stack.is(ExampleMod.LOOT_PDA.get()) && !session(stack).isBlank();
    }

    public static String session(ItemStack stack) {
        return stack.hasTag() ? stack.getTag().getCompound(ROOT).getString("Session") : "";
    }

    public static boolean isRead(ItemStack stack) {
        return stack.hasTag() && stack.getTag().getCompound(ROOT).getBoolean("Read");
    }

    public static String lootSession(ItemStack stack) {
        return stack.hasTag() ? stack.getTag().getCompound(ROOT).getString("LootSession") : "";
    }

    public static void recordLootSession(ItemStack stack, String session) {
        if (hasIntel(stack) || !lootSession(stack).isBlank()) return;
        CompoundTag tag = new CompoundTag();
        tag.putString("LootSession", session);
        stack.getOrCreateTag().put(ROOT, tag);
    }

    public static void bind(ItemStack stack, String session) {
        if (hasIntel(stack)) {
            return; // Old and already-read PDAs never acquire a different cache.
        }
        CompoundTag tag = stack.getOrCreateTag().getCompound(ROOT);
        tag.putString("Session", session);
        stack.getOrCreateTag().put(ROOT, tag);
    }

    public static void markRead(ItemStack stack) {
        stack.getOrCreateTag().getCompound(ROOT).putBoolean("Read", true);
    }
}
