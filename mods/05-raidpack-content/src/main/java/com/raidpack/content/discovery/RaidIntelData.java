package com.raidpack.content.discovery;

import com.raidpack.ExampleMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import java.util.UUID;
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

    public static boolean isFound(ItemStack stack) {
        return stack.hasTag() && stack.getTag().getCompound(ROOT).getBoolean("Found");
    }

    public static boolean isHotZone(ItemStack stack) {
        return stack.is(ExampleMod.LOOT_PDA.get())
                && stack.hasTag() && stack.getTag().getCompound(ROOT).getBoolean("HotZone");
    }

    public static String hotZoneSite(ItemStack stack) {
        return stack.hasTag() ? stack.getTag().getCompound(ROOT).getString("HotZoneSite") : "";
    }

    public static String cacheId(ItemStack stack) {
        return stack.hasTag() ? stack.getTag().getCompound(ROOT).getString("CacheId") : "";
    }

    public static boolean isNpcLoot(ItemStack stack) {
        return stack.hasTag() && stack.getTag().getCompound(ROOT).getBoolean("NpcLoot");
    }

    public static BlockPos source(ItemStack stack) {
        return BlockPos.of(stack.getTag().getCompound(ROOT).getLong("Source"));
    }

    public static String sourceId(ItemStack stack) {
        return stack.hasTag() ? stack.getTag().getCompound(ROOT).getString("SourceId") : "";
    }

    public static void recordNpcSource(ItemStack stack, BlockPos source, UUID sourceId) {
        if (hasIntel(stack) || isNpcLoot(stack)) return;
        CompoundTag tag = stack.getOrCreateTag().getCompound(ROOT);
        tag.putBoolean("NpcLoot", true);
        tag.putLong("Source", source.asLong());
        tag.putString("SourceId", sourceId.toString());
        stack.getOrCreateTag().put(ROOT, tag);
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

    public static void bind(ItemStack stack, String session, String cacheId) {
        if (hasIntel(stack)) {
            return; // Old and already-read PDAs never acquire a different cache.
        }
        CompoundTag tag = stack.getOrCreateTag().getCompound(ROOT);
        tag.putString("Session", session);
        tag.putString("CacheId", cacheId);
        stack.getOrCreateTag().put(ROOT, tag);
    }

    public static void bindHotZone(ItemStack stack, String session, String siteTitle) {
        if (hasIntel(stack) || session == null || session.isBlank()) {
            return;
        }
        CompoundTag tag = stack.getOrCreateTag().getCompound(ROOT);
        tag.putString("Session", session);
        tag.putString("CacheId", "hotzone");
        tag.putBoolean("HotZone", true);
        if (siteTitle != null && !siteTitle.isBlank()) {
            tag.putString("HotZoneSite", siteTitle);
        }
        stack.getOrCreateTag().put(ROOT, tag);
    }

    public static void markRead(ItemStack stack) {
        stack.getOrCreateTag().getCompound(ROOT).putBoolean("Read", true);
    }

    public static void markFound(ItemStack stack) {
        if (!hasIntel(stack)) return;
        stack.getOrCreateTag().getCompound(ROOT).putBoolean("Found", true);
    }
}
