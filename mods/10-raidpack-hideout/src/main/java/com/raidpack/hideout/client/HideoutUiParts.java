package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.SmoothGuiTextures;
import com.raidpack.client.UiAnim;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

import static com.raidpack.hideout.client.WorkshopCanvas.*;

/**
 * Shared obsidian + Project Y amber primitives and helpers for hideout
 * planning board and station screens (Laptop, Medbay, Radio, Workshop Storage).
 *
 * <p>Uses a flat, low-noise surface hierarchy: one outer obsidian panel with
 * generous breathing room, unobstructed floating 3D previews and borderless
 * inline ingredient rows so screens never collapse into nested boxes.</p>
 */
final class HideoutUiParts {
    static final int CARD_FILL = 0x5E08090B;
    static final int CARD_FILL_HOVER = 0x8214161A;
    static final int CARD_FILL_CONFIRM = 0xA8241C11;
    static final int ROW_FILL = 0x4C08090B;
    static final int QUIET_BORDER = 0x38464A52;
    static final int STAGE_FILL = 0x5208090B;
    static final int TRAY_FILL = FieldInventoryTheme.TRAY_FILL;
    static final int CHIP_FILL = FieldInventoryTheme.CHIP;
    static final int CHIP_TEXT = 0xFFE2E3E6;
    static final int DONE_GREEN = 0xFF7EB88A;
    static final int DONE_FILL = 0x3A213426;
    static final int DONE_BORDER = 0x6E7EB88A;

    private static final float TEXT_SCALE = 1.25F;
    private static final ResourceLocation AMBER_GRAIN = new ResourceLocation(
            "raidpack", "textures/gui/characters/amber_grain.png");
    private static final int AMBER_GRAIN_W = 468;
    private static final int AMBER_GRAIN_H = 78;

    private HideoutUiParts() { }

    static void grainPrimaryButton(WorkshopCanvas c, GuiGraphics g, Rect area, String label, boolean enabled, Runnable action) {
        float hov = c.hover(area, enabled);
        int fill = enabled ? UiAnim.lerpArgb(ACCENT, ACCENT_BRIGHT, hov) : 0x3A16181B;
        c.box(area, fill, enabled ? 0 : 0x383A3D42, 4);
        if (enabled && area.width() > 8 && area.height() > 8) {
            SmoothGuiTextures.draw(g, AMBER_GRAIN, 0.34F, () ->
                    g.blit(AMBER_GRAIN, area.x() + 4, area.y() + 4, area.width() - 8, area.height() - 8,
                            0, 0, AMBER_GRAIN_W, AMBER_GRAIN_H, AMBER_GRAIN_W, AMBER_GRAIN_H));
            g.flush();
        }
        Component bold = Component.literal(label).withStyle(Style.EMPTY.withBold(true));
        float rawW = Math.max(1.0F, c.font.width(bold) * TEXT_SCALE);
        float fit = Math.min(1.08F, (area.width() - 16.0F) / rawW);
        float drawW = c.font.width(bold) * fit * TEXT_SCALE;
        float drawY = area.y() + (area.height() - 11.25F * fit) / 2.0F;
        drawComponent(c, bold, area.centerX() - drawW / 2.0F, drawY, fit, enabled ? 0xFF14120E : DIM);
        if (enabled) c.hit(area, action);
    }

    static float boldText(WorkshopCanvas c, String value, float x, float y, float size, int color) {
        Component comp = Component.literal(value).withStyle(Style.EMPTY.withBold(true));
        drawComponent(c, comp, x, y, size, color);
        return c.font.width(comp) * size * TEXT_SCALE;
    }

    static float boldRight(WorkshopCanvas c, String value, float rightX, float y, float size, int color) {
        Component comp = Component.literal(value).withStyle(Style.EMPTY.withBold(true));
        float w = c.font.width(comp) * size * TEXT_SCALE;
        drawComponent(c, comp, rightX - w, y, size, color);
        return w;
    }

    static void boldTextFit(WorkshopCanvas c, String value, float x, float y, float size, int maxWidth, int color) {
        if (maxWidth <= 0) return;
        Component comp = Component.literal(value).withStyle(Style.EMPTY.withBold(true));
        float w = c.font.width(comp) * size * TEXT_SCALE;
        float fit = w > maxWidth ? size * (maxWidth / Math.max(1.0F, w)) : size;
        drawComponent(c, comp, x, y, fit, color);
    }

    static void drawComponent(WorkshopCanvas c, Component comp, float x, float y, float size, int color) {
        float s = size * TEXT_SCALE;
        c.g.pose().pushPose();
        c.g.pose().translate(x, y, 0);
        c.g.pose().scale(s, s, 1);
        c.g.drawString(c.font, comp, 0, 0, color, false);
        c.g.pose().popPose();
    }

    /**
     * Wraps and draws up to {@code maxLines} lines cleanly without spurious mid-sentence ellipses.
     * Ellipsis is applied only to the last visible line when the wrapped text actually overflows.
     */
    static int drawWrapped(WorkshopCanvas c, String text, float x, float y, float size,
                           int maxWidth, int lineStep, int maxLines, int color) {
        if (text == null || text.isBlank() || maxWidth <= 0 || maxLines <= 0) return 0;
        List<String> lines = c.wrap(text, size, maxWidth);
        int shown = Math.min(maxLines, lines.size());
        for (int i = 0; i < shown; i++) {
            boolean truncatedTail = i == shown - 1 && lines.size() > maxLines;
            if (truncatedTail) {
                c.textFit(lines.get(i) + "…", x, y + i * lineStep, size, maxWidth, color);
            } else {
                c.text(lines.get(i), x, y + i * lineStep, size, color);
            }
        }
        return shown;
    }

    static void drawEqualizer(WorkshopCanvas c, float x, float y, float elapsedSec) {
        float t = elapsedSec * 5.2F;
        float[] phases = {0.0F, 1.9F, 3.5F};
        c.ui.setColor(ACCENT);
        for (int i = 0; i < 3; i++) {
            float wave = 0.5F + 0.5F * (float) Math.sin(t + phases[i]);
            float barH = 3.2F + wave * 6.8F;
            float bx = x + i * 3.8F;
            c.ui.fillRoundRect(bx, y + 10.0F - barH, bx + 2.1F, y + 10.0F, 1.0F);
        }
    }

    /** Quiet borderless inline level indicator ("Ур. I / III") beside a station title. */
    static int drawLevelPill(WorkshopCanvas c, int x, int y, int level, boolean radio, boolean playing, float elapsedSec) {
        String label = WorkshopCanvas.tr("g2.hideout.level_badge",
                HideoutProgression.roman(level), HideoutProgression.roman(HideoutProgression.MAX_LEVEL));
        boolean maxed = level >= HideoutProgression.MAX_LEVEL;
        boolean active = !radio || playing;
        float fontSize = 0.88F;
        int iconArea = 16;
        if (radio && playing) {
            drawEqualizer(c, x, y + 7, elapsedSec);
        } else if (radio) {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, x, y + 7, 10, DIM);
        } else {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, x, y + 7, 10, maxed ? DONE_GREEN : ACCENT);
        }
        c.text(label, x + iconArea, y + 7.0F, fontSize,
                maxed ? DONE_GREEN : (active ? ACCENT : MUTED));
        return iconArea + (int) Math.ceil(c.measure(label, fontSize));
    }

    static void drawBalance(WorkshopCanvas c, int contentRight, int panelY, int roubles) {
        c.right(WorkshopCanvas.tr("g2.workshop.balance_upper"), contentRight, panelY + 14, 0.74F, MUTED);
        String moneyText = money(roubles);
        float moneyW = boldRight(c, moneyText, contentRight, panelY + 29, 1.26F, TEXT);
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.COIN, contentRight - moneyW - 21, panelY + 30, 14, ACCENT);
    }

    static void drawFooter(WorkshopCanvas c, int contentX, int contentRight, int panelBottom,
                           String feedback, boolean feedbackPositive,
                           int doneSteps, int totalSteps, String rightLabel, Runnable onClose) {
        Rect closeArea = new Rect(contentX, panelBottom - 46, 134, 34);
        float closeHov = c.hover(closeArea, true);
        c.box(new Rect(closeArea.x(), closeArea.y() + 4, 40, 26),
                UiAnim.lerpArgb(0x6A1B1C20, 0x723A2B14, closeHov),
                UiAnim.lerpArgb(ACCENT_SOFT, ACCENT, closeHov), 4);
        c.center("ESC", closeArea.x() + 20, closeArea.y() + 12, 0.90F, ACCENT);
        c.text(WorkshopCanvas.tr("g2.common.close"), closeArea.x() + 50, closeArea.y() + 11, 1.04F,
                UiAnim.lerpArgb(MUTED, TEXT, closeHov));
        c.hit(closeArea, onClose);

        int rightLimit = contentRight;
        if (totalSteps > 0) {
            String countText = rightLabel != null && !rightLabel.isBlank()
                    ? rightLabel
                    : (doneSteps + " / " + totalSteps);
            int countColor = doneSteps >= totalSteps ? DONE_GREEN : MUTED;
            c.right(countText, contentRight, panelBottom - 35, 0.96F, countColor);

            int segX = contentRight - (int) Math.ceil(c.measure(countText, 0.96F)) - 14;
            int segW = totalSteps > 8 ? 14 : 20;
            int segGap = totalSteps > 8 ? 3 : 5;
            for (int i = totalSteps - 1; i >= 0; i--) {
                segX -= segW;
                boolean filled = i < doneSteps;
                c.box(new Rect(segX, panelBottom - 31, segW, 6),
                        filled ? (doneSteps >= totalSteps ? DONE_GREEN : ACCENT) : 0x462A2D33,
                        0, 3.0F);
                segX -= segGap;
            }
            rightLimit = segX;
        } else if (rightLabel != null && !rightLabel.isBlank()) {
            c.right(rightLabel, contentRight, panelBottom - 35, 0.94F, MUTED);
            rightLimit = contentRight - (int) Math.ceil(c.measure(rightLabel, 0.94F)) - 16;
        }

        if (feedback != null && !feedback.isBlank()) {
            int msgX = closeArea.right() + 18;
            c.textFit(feedback, msgX, panelBottom - 35, 0.94F, rightLimit - msgX - 16,
                    feedbackPositive ? DONE_GREEN : ERROR);
        }
    }

    /**
     * Borderless inline ingredient slot inside an exchange/recipe card.
     * Avoids creating nested boxes inside cards: quiet wash when satisfied,
     * clean hover highlight for tooltip inspection.
     */
    static ItemStack drawIngredientCell(WorkshopCanvas c, GuiGraphics g, Rect cell,
                                        String itemId, int have, int required) {
        boolean enough = have >= required;
        boolean hovered = c.over(cell);
        float hov = c.hover(cell, true);
        int fill = enough ? DONE_FILL : UiAnim.scaleAlpha(0x5A1C1914, hov);
        int baseBorder = enough ? 0x4A7EB88A : 0x00000000;
        int border = hov > 0.01F ? UiAnim.lerpArgb(baseBorder, ACCENT, hov) : baseBorder;
        if ((fill >>> 24) > 0 || (border >>> 24) > 0) {
            c.box(cell, fill, border, 4);
        }
        ItemStack stack = resolveStack(itemId);
        if (!stack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, stack, cell.x() + 16, cell.centerY(), 24, 24, 0.92F);
        }
        int tx = cell.x() + 33;
        int tw = cell.right() - tx - (enough ? 18 : 6);
        String itemName = stack.isEmpty() ? itemId : stack.getHoverName().getString();
        int textTop = cell.y() + Math.max(4, (cell.height() - 28) / 2);
        c.textFit(itemName, tx, textTop, 0.76F, tw, enough ? DONE_GREEN : TEXT);
        c.text(have + " / " + required, tx, textTop + 15, 0.82F, enough ? DONE_GREEN : ERROR);
        if (enough) {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, cell.right() - 14, textTop + 15, 9, DONE_GREEN);
        }
        return hovered ? stack : ItemStack.EMPTY;
    }

    /**
     * Calm flat requirement row for deposit-capable upgrade items (Hideout & Radio T2).
     * Borderless at rest when missing; warm amber when depositable; green when done.
     */
    static ItemStack drawContributionRow(WorkshopCanvas c, GuiGraphics g, Rect cell,
                                         String itemId, int have, int required, int canAdd,
                                         boolean waiting, Runnable onDeposit) {
        boolean done = have >= required;
        boolean hovered = c.over(cell);
        float hov = c.hover(cell, true);
        int fill = done ? DONE_FILL
                : (canAdd > 0 ? UiAnim.lerpArgb(0x46332512, 0x62423015, hov)
                : UiAnim.lerpArgb(ROW_FILL, 0x5E14161A, hov));
        int baseBorder = done ? DONE_BORDER : (canAdd > 0 ? ACCENT_SOFT : 0x00000000);
        int border = hov > 0.01F ? UiAnim.lerpArgb(baseBorder, ACCENT, hov) : baseBorder;
        c.box(cell, fill, border, 4);

        ItemStack stack = resolveStack(itemId);
        int iconSize = cell.height() >= 42 ? 26 : 20;
        int iconCenterX = cell.x() + (cell.height() >= 42 ? 18 : 15);
        if (!stack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, stack, iconCenterX, cell.centerY(), iconSize, iconSize, 0.90F);
        }
        int tx = cell.x() + (cell.height() >= 42 ? 36 : 29);
        int tw = cell.right() - tx - 8;
        String name = stack.isEmpty() ? itemId : stack.getHoverName().getString();
        int topY = cell.y() + Math.max(4, (cell.height() - 28) / 2);
        float nameScale = cell.height() >= 42 ? 0.78F : 0.72F;
        float progScale = cell.height() >= 42 ? 0.84F : 0.78F;
        c.textFit(name, tx, topY, nameScale, tw, done ? DONE_GREEN : TEXT);
        c.text(Math.min(have, required) + " / " + required, tx, topY + 15, progScale,
                done ? DONE_GREEN : (canAdd > 0 ? ACCENT_BRIGHT : MUTED));

        if (!done && canAdd > 0) {
            c.right("+" + canAdd, cell.right() - 7, topY + 15, progScale, ACCENT);
            if (!waiting && onDeposit != null) {
                c.hit(cell, onDeposit);
            }
        } else if (done) {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, cell.right() - 16, topY + 15, 9, DONE_GREEN);
        }
        return hovered ? stack : ItemStack.EMPTY;
    }

    static int stationLevel(HideoutSnapshotPacket state, String station) {
        return HideoutProgression.level(state.details(), station);
    }

    static int contributed(HideoutSnapshotPacket state, String station, int targetLevel, String itemId) {
        return HideoutProgression.contributed(state.details(), station, targetLevel, itemId);
    }

    static int backpackCount(HideoutSnapshotPacket state, String itemId) {
        CompoundTag bag = state.details().getCompound("BackpackCounts");
        return Math.max(0, bag.getInt(itemId));
    }

    static ItemStack resolveStack(String itemId) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null) return ItemStack.EMPTY;
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }
}
