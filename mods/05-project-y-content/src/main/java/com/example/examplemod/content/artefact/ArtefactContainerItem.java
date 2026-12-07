package com.example.examplemod.content.artefact;

import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Storage travels with the actual container. The equipped slot is the only source of effects. */
public final class ArtefactContainerItem extends Item {
    private static final String CONTENTS_KEY = "project_y_artefact_chambers";
    private final int tier;

    public ArtefactContainerItem(int tier) {
        super(new Properties().stacksTo(1));
        this.tier = tier;
    }

    public int tier() { return tier; }

    public boolean accepts(ItemStack stack) {
        return stack.getItem() instanceof ArtefactItem artefact && stack.getCount() == 1
                && ArtefactProperties.fits(artefact.profile().tier(), tier);
    }

    public static NonNullList<ItemStack> contents(ItemStack container) {
        NonNullList<ItemStack> contents = NonNullList.withSize(ArtefactProperties.CAPACITY, ItemStack.EMPTY);
        if (container.getItem() instanceof ArtefactContainerItem && container.getTag() != null) {
            ContainerHelper.loadAllItems(container.getTag().getCompound(CONTENTS_KEY), contents);
        }
        return contents;
    }

    public static ItemStack withContents(ItemStack container, NonNullList<ItemStack> contents) {
        ItemStack result = container.copy();
        var tag = ContainerHelper.saveAllItems(new net.minecraft.nbt.CompoundTag(), contents, false);
        if (tag.isEmpty()) result.removeTagKey(CONTENTS_KEY);
        else result.getOrCreateTag().put(CONTENTS_KEY, tag);
        return result;
    }

    public static ArtefactProperties.Effects effects(ItemStack stack) {
        var total = ArtefactProperties.Effects.NONE;
        if (stack.getItem() instanceof ArtefactContainerItem container) {
            for (ItemStack artefact : contents(stack)) {
                if (container.accepts(artefact)) total = total.plus(ArtefactItem.effects(artefact));
            }
        }
        return total;
    }
}
