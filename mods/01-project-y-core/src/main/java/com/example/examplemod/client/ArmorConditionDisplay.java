package com.example.examplemod.client;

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
        return percent >= 75 ? 0xFFE0E2DA : percent >= 25 ? 0xFFD2BA8B : 0xFFC98275;
    }

    static void drawBadge(GuiGraphics graphics, Font font, ItemStack stack, int right, int bottom) {
        if (!applies(stack)) return;
        int percent = percent(stack);
        String text = percent + "%";
        int x = right - 4 - font.width(text);
        int y = bottom - 12;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 200);
        graphics.fill(x - 3, y - 1, right - 2, y + 9, 0xDC252C2E);
        graphics.drawString(font, text, x, y, color(percent), false);
        graphics.pose().popPose();
    }
}
