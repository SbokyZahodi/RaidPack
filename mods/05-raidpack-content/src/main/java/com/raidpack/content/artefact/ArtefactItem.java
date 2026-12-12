package com.raidpack.content.artefact;

import com.raidpack.content.ArtefactCatalog;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Brightness belongs to the stack and is assigned at its authoritative loot source. */
public final class ArtefactItem extends Item {
    private static final String BRIGHTNESS_KEY = "project_y_artefact_brightness";
    private final ArtefactCatalog.Entry entry;

    public ArtefactItem(Properties properties, ArtefactCatalog.Entry entry) {
        super(properties);
        this.entry = entry;
    }

    public ArtefactProperties.Profile profile() { return entry.profile(); }

    /** Physical category of the artefact family, or null for retired artefacts. */
    public ArtefactCatalog.Category category() { return ArtefactCatalog.categoryOf(entry.group()); }

    public static int brightness(ItemStack stack) {
        var tag = stack.getTag();
        return tag != null && tag.contains(BRIGHTNESS_KEY, Tag.TAG_ANY_NUMERIC)
                ? ArtefactProperties.normalizeBrightness(tag.getInt(BRIGHTNESS_KEY))
                : ArtefactProperties.LEGACY_BRIGHTNESS;
    }

    public static ArtefactProperties.Effects effects(ItemStack stack) {
        if (stack.getItem() instanceof ArtefactItem artefact) {
            return artefact.profile().at(brightness(stack));
        }
        return ArtefactProperties.Effects.NONE;
    }

    public static ItemStack withBrightness(ItemStack stack, int brightness) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArtefactItem)) {
            return stack == null ? ItemStack.EMPTY : stack.copy();
        }
        ItemStack copy = stack.copy();
        copy.getOrCreateTag().putInt(BRIGHTNESS_KEY, ArtefactProperties.normalizeBrightness(brightness));
        return copy;
    }

    public static ItemStack createFind(Item item, RandomSource random) {
        if (!(item instanceof ArtefactItem)) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item);
        stack.getOrCreateTag().putInt(BRIGHTNESS_KEY, ArtefactProperties.brightnessForRoll(random.nextInt(100)));
        return stack;
    }
}
