package com.raidpack.content.artefact;

import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

    /** True when another chamber in this container already holds the same artefact kind. */
    public static boolean hasDuplicate(ItemStack containerStack, ItemStack incoming, int targetChamber) {
        if (!(incoming.getItem() instanceof ArtefactItem)) {
            return false;
        }
        NonNullList<ItemStack> chambers = contents(containerStack);
        for (int i = 0; i < chambers.size(); i++) {
            if (i == targetChamber) continue;
            ItemStack existing = chambers.get(i);
            if (!existing.isEmpty() && existing.getItem() == incoming.getItem()) {
                return true;
            }
        }
        return false;
    }

    /** Full chamber admission check: valid tier and no duplicate kind in sibling chambers. */
    public boolean acceptsInto(ItemStack containerStack, ItemStack incoming, int targetChamber) {
        return accepts(incoming) && !hasDuplicate(containerStack, incoming, targetChamber);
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

    /** Reduces brightness of every fitted artefact by 1 grade on player death, floored at 0. */
    public static ItemStack degradeBrightnessOnDeath(ItemStack container) {
        if (container == null || container.isEmpty() || !(container.getItem() instanceof ArtefactContainerItem)) {
            return container == null ? ItemStack.EMPTY : container.copy();
        }
        NonNullList<ItemStack> chambers = contents(container);
        boolean changed = false;
        for (int i = 0; i < chambers.size(); i++) {
            ItemStack artefact = chambers.get(i);
            if (artefact.isEmpty() || !(artefact.getItem() instanceof ArtefactItem)) continue;
            int current = ArtefactItem.brightness(artefact);
            int next = Math.max(0, current - 1);
            if (next != current) {
                chambers.set(i, ArtefactItem.withBrightness(artefact, next));
                changed = true;
            }
        }
        return changed ? withContents(container, chambers) : container.copy();
    }

    /**
     * Computes combined build effects. Legacy containers that somehow hold
     * duplicate kinds only count the brightest instance of each artefact kind.
     */
    public static ArtefactProperties.Effects effects(ItemStack stack) {
        if (!(stack.getItem() instanceof ArtefactContainerItem container)) {
            return ArtefactProperties.Effects.NONE;
        }
        Map<Item, ItemStack> bestByKind = new HashMap<>();
        List<Item> order = new ArrayList<>();
        for (ItemStack artefact : contents(stack)) {
            if (!container.accepts(artefact)) continue;
            Item kind = artefact.getItem();
            ItemStack prev = bestByKind.get(kind);
            if (prev == null) {
                bestByKind.put(kind, artefact);
                order.add(kind);
            } else if (ArtefactItem.brightness(artefact) > ArtefactItem.brightness(prev)) {
                bestByKind.put(kind, artefact);
            }
        }
        if (order.isEmpty()) {
            return ArtefactProperties.Effects.NONE;
        }
        List<ArtefactProperties.Effects> pieces = new ArrayList<>(order.size());
        for (Item kind : order) {
            pieces.add(ArtefactItem.effects(bestByKind.get(kind)));
        }
        return ArtefactProperties.combine(pieces);
    }
}
