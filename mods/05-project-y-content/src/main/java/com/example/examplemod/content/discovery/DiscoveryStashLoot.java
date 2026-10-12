package com.example.examplemod.content.discovery;

import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.medical.MedicalContent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

/** A modest, finite bonus added to one existing raid crate. */
public final class DiscoveryStashLoot {
    private static final String BONUS_SESSION = "project_y_discovery_bonus";

    private DiscoveryStashLoot() { }

    public static boolean add(ItemStackHandler contents, RandomSource random, String session) {
        int free = 0;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) free++;
        }
        if (free < 3) return false;
        put(contents, new ItemStack(MedicalContent.MEDKIT.get()), session);
        put(contents, TradeLootContent.randomCommonLoot(random), session);
        put(contents, TradeLootContent.randomCommonLoot(random), session);
        return true;
    }

    private static void put(ItemStackHandler contents, ItemStack stack, String session) {
        stack.getOrCreateTag().putString(BONUS_SESSION, session);
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) {
                contents.setStackInSlot(slot, stack);
                return;
            }
        }
    }

    public static void removeRemaining(ItemStackHandler contents, String session) {
        if (contents == null) return;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            ItemStack stack = contents.getStackInSlot(slot);
            if (stack.hasTag() && session.equals(stack.getTag().getString(BONUS_SESSION))) {
                contents.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }
}
