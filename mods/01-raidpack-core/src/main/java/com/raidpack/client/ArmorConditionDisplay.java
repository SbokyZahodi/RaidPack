package com.raidpack.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

/** Shared presentation of actual remaining armor durability. */
final class ArmorConditionDisplay {
    private ArmorConditionDisplay() { }

    static boolean applies(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof ArmorItem
                && stack.isDamageableItem() && stack.getMaxDamage() > 0;
    }

    static int percent(ItemStack stack) {
        int max = stack.getMaxDamage();
        int damage = Math.max(0, Math.min(max, stack.getDamageValue()));
        if (damage == 0) return 100;
        if (damage == max) return 0;
        return Math.max(1, Math.min(99, (int) Math.round((max - (long) damage) * 100.0 / max)));
    }

    static int color(int percent) {
        return percent >= 80 ? 0xFFE0E2DA : percent >= 40 ? 0xFFD2BA8B : 0xFFC98275;
    }

    static void drawBadge(GuiGraphics graphics, Font font, ItemStack stack, int right, int bottom) {
        if (!applies(stack)) return;
        int percent = percent(stack);
        if (percent >= 100) return;
        String text = percent + "%";
        int x = right - 4 - font.width(text);
        int y = bottom - 12;
        int left = x - 3;
        int top = y - 1;
        int boxRight = right - 2;
        int boxBottom = y + 9;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 200);
        // Bevelled obsidian pill matching inventory stack-count badges.
        graphics.fill(left + 1, top, boxRight - 1, boxBottom, 0xCC0B0C0E);
        graphics.fill(left, top + 1, left + 1, boxBottom - 1, 0xCC0B0C0E);
        graphics.fill(boxRight - 1, top + 1, boxRight, boxBottom - 1, 0xCC0B0C0E);
        graphics.drawString(font, text, x, y, color(percent), false);
        graphics.pose().popPose();
    }
}
