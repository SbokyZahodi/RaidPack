package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.StatusEffectLayout;
import com.raidpack.client.UiAnim;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.medical.MedicalEffects;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.HideoutUiParts.*;
import static com.raidpack.hideout.client.WorkshopCanvas.*;

/**
 * Dedicated Medbay station screen combining instant post-raid rehabilitation
 * (Levels I..III) with crafting specialized medical injectors (Level II+):
 * Adrenaline and Morphine.
 */
public final class HideoutMedbayScreen extends Screen {
    private static final int PANEL_X = 120;
    private static final int PANEL_Y = 48;
    private static final int PANEL_W = 1040;
    private static final int PANEL_H = 624;
    private static final int PANEL_RIGHT = PANEL_X + PANEL_W;
    private static final int PANEL_BOTTOM = PANEL_Y + PANEL_H;
    private static final int INNER_PAD = 28;
    private static final int CONTENT_X = PANEL_X + INNER_PAD;
    private static final int CONTENT_RIGHT = PANEL_RIGHT - INNER_PAD;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String pendingAction = "", feedback = "";
    private boolean feedbackPositive;
    private boolean waiting, transition;
    private ItemStack hover = ItemStack.EMPTY;

    public HideoutMedbayScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.medbay.title"));
        accept(packet);
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            waiting = false;
            if (packet.message().isBlank()) {
                if (pendingAction.equals("craft_medicine")) {
                    feedback = WorkshopCanvas.tr("g2.medbay.craft_done");
                    feedbackPositive = true;
                } else if (pendingAction.equals("medbay_rehab")) {
                    int lvl = Math.max(1, stationLevel(packet, "medbay"));
                    feedback = WorkshopCanvas.tr("g2.medbay.rehab_done_" + lvl);
                    feedbackPositive = true;
                } else {
                    feedback = "";
                    feedbackPositive = false;
                }
            }
            pendingAction = "";
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            feedbackPositive = false;
            waiting = false;
            pendingAction = "";
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()
                || minecraft.player.distanceToSqr(state.pos().getCenter()) > 36) onClose();
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hover = ItemStack.EMPTY;
        c.begin(g, width, height, mouseX, mouseY);
        try {
            FieldInventoryTheme.panel(g, c.ui, PANEL_X, PANEL_Y, PANEL_RIGHT, PANEL_BOTTOM);
            g.flush();

            int medbayLevel = stationLevel(state, "medbay");
            drawHeader(medbayLevel);

            int rehabH = medbayLevel >= 3 ? 72 : 48;
            Rect rehabBar = new Rect(CONTENT_X, PANEL_Y + 66, CONTENT_W, rehabH);
            drawRehabBar(g, rehabBar, medbayLevel);

            int workTop = rehabBar.bottom() + (medbayLevel >= 3 ? 20 : 24);
            int workBottom = PANEL_BOTTOM - 58;
            drawCraftSection(g, new Rect(CONTENT_X, workTop, CONTENT_W, workBottom - workTop), medbayLevel);

            drawFooter(c, CONTENT_X, CONTENT_RIGHT, PANEL_BOTTOM, feedback, feedbackPositive,
                    0, 0, "", this::onClose);

            if (!hover.isEmpty()) {
                GlassHoverCard.drawField(g, c.ui, font, GlassHoverCard.ofItem(hover),
                        (int) c.mx, (int) c.my, 24, 40, 1256, 680, ACCENT, ACCENT_SOFT);
            } else {
                GlassHoverCard.drawIdle(g, c.ui, font, c.mx, c.my);
            }
        } finally {
            c.end();
        }
    }

    private void drawHeader(int medbayLevel) {
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.MEDICAL, CONTENT_X, PANEL_Y + 22, 18, ACCENT);
        float titleW = boldText(c, WorkshopCanvas.tr("g2.medbay.screen_title_upper"), CONTENT_X + 27, PANEL_Y + 23, 1.24F, TEXT);
        drawLevelPill(c, CONTENT_X + 27 + (int) Math.ceil(titleW) + 16, PANEL_Y + 20, medbayLevel, false, false, 0.0F);
        String capKey = medbayLevel >= 2 ? "g2.medbay.craft_status_lvl" : "g2.medbay.craft_requires_level";
        int capColor = medbayLevel >= 2 ? MUTED : ERROR;
        c.right(WorkshopCanvas.tr(capKey, HideoutProgression.roman(medbayLevel)), CONTENT_RIGHT, PANEL_Y + 25, 0.90F, capColor);
    }

    private void drawRehabBar(GuiGraphics g, Rect bar, int medbayLevel) {
        boolean needs = state.details().getBoolean("MedbayNeedsTreatment");
        // Borderless soft tonal strip with a thin left status bar.
        c.box(bar, needs ? 0x4E241A0E : 0x3E111B14, 0, 4);
        c.box(new Rect(bar.x(), bar.y() + 8, 2, bar.height() - 16), needs ? ACCENT : DONE_GREEN, 0, 1);

        int iconColor = needs ? ACCENT : DONE_GREEN;
        int iconY = bar.y() + (bar.height() - 15) / 2;
        PdaGlyphs.draw(c.ui, needs ? PdaGlyphs.Icon.MEDICAL : PdaGlyphs.Icon.CHECK,
                bar.x() + 14, iconY, 15, iconColor);

        int tx = bar.x() + 38;
        int btnW = 214;
        int textW = bar.width() - 38 - btnW - 22;
        String statusTitle = WorkshopCanvas.tr(needs ? "g2.medbay.rehab_needed_title" : "g2.medbay.rehab_nominal_title");
        boldTextFit(c, statusTitle, tx, bar.y() + 8, 0.98F, textW, needs ? ACCENT_BRIGHT : DONE_GREEN);

        int clamped = Math.max(1, Math.min(HideoutProgression.MAX_LEVEL, medbayLevel));
        c.textFit(WorkshopCanvas.tr("g2.medbay.rehab_scope_" + clamped), tx, bar.y() + 26, 0.80F, textW, MUTED);

        if (medbayLevel >= 3) {
            drawProphylaxisLine(tx, bar.y() + 46, textW);
        }

        Rect rehabBtn = new Rect(bar.right() - btnW - 10, bar.y() + (bar.height() - 32) / 2, btnW, 32);
        grainPrimaryButton(c, g, rehabBtn,
                WorkshopCanvas.tr(needs ? "g2.medbay.rehab_full_btn" : "g2.medbay.healthy_short"),
                needs && !waiting, () -> request("medbay_rehab", ""));
    }

    private void drawProphylaxisLine(int x, int y, int maxWidth) {
        MobEffectInstance active = minecraft != null && minecraft.player != null
                ? minecraft.player.getEffect(MedicalEffects.PROPHYLAXIS.get())
                : null;
        boolean isActive = active != null && (active.isInfiniteDuration() || active.getDuration() > 0);
        int labelColor = isActive ? DONE_GREEN : ACCENT;
        String label = isActive
                ? WorkshopCanvas.tr("g2.medbay.prophylaxis_active_label",
                        StatusEffectLayout.duration(active.getDuration(), active.isInfiniteDuration()))
                : WorkshopCanvas.tr("g2.medbay.prophylaxis_label", MedicalEffects.PROPHYLAXIS_DURATION_MINUTES);
        String buffs = WorkshopCanvas.tr("g2.medbay.prophylaxis_buffs",
                MedicalEffects.PROPHYLAXIS_HEAL_BONUS_PERCENT,
                MedicalEffects.PROPHYLAXIS_DAMAGE_REDUCTION_PERCENT);

        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.ARMOR, x, y + 1, 11, labelColor);
        float labelX = x + 16;
        float labelW = c.measure(label, 0.82F);
        int maxLabelW = Math.max(40, maxWidth / 2);
        if (labelW > maxLabelW) {
            c.textFit(label, labelX, y, 0.82F, maxLabelW, labelColor);
            labelW = maxLabelW;
        } else {
            c.text(label, labelX, y, 0.82F, labelColor);
        }
        int buffsX = (int) Math.ceil(labelX + labelW) + 8;
        int buffsMaxW = Math.max(20, (x + maxWidth) - buffsX);
        c.textFit(buffs, buffsX, y, 0.82F, buffsMaxW, isActive ? TEXT : CHIP_TEXT);
    }

    private void drawCraftSection(GuiGraphics g, Rect area, int medbayLevel) {
        boldTextFit(c, WorkshopCanvas.tr("g2.medbay.craft_section_header"),
                area.x(), area.y(), 1.00F, area.width(), TEXT);
        c.textFit(WorkshopCanvas.tr("g2.medbay.craft_section_sub"),
                area.x(), area.y() + 20, 0.82F, area.width(), MUTED);

        List<HideoutProgression.MedicalRecipe> recipes = HideoutProgression.MEDBAY_CRAFTS;
        int cardsTop = area.y() + 46;
        int cardH = Math.min(340, area.bottom() - cardsTop);
        int gapX = 18;
        int cols = Math.max(1, recipes.size());
        int cardW = (area.width() - gapX * (cols - 1)) / cols;

        for (int i = 0; i < recipes.size(); i++) {
            Rect card = new Rect(area.x() + i * (cardW + gapX), cardsTop, cardW, cardH);
            drawCraftCard(g, card, recipes.get(i), medbayLevel);
        }
    }

    private void drawCraftCard(GuiGraphics g, Rect card, HideoutProgression.MedicalRecipe recipe, int medbayLevel) {
        boolean unlocked = medbayLevel >= recipe.requiredMedbayLevel();
        boolean allMats = true;
        for (var req : recipe.items()) {
            if (backpackCount(state, req.itemId()) < req.count()) {
                allMats = false;
                break;
            }
        }
        boolean canCraft = unlocked && allMats && !waiting;
        float hov = c.hover(card, canCraft);

        int fill = UiAnim.lerpArgb(CARD_FILL, CARD_FILL_HOVER, hov);
        int border = UiAnim.lerpArgb(QUIET_BORDER, 0x90FFAF32, hov);
        c.box(card, fill, 0, 5);
        c.outline(card, border, UiAnim.lerp(0.7F, 0.85F, hov), 5);

        // Unobstructed floating injector preview on top-left.
        Rect preview = new Rect(card.x() + 16, card.y() + 16, 88, 88);
        ItemStack outStack = resolveStack(recipe.outputItemId());
        if (!outStack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, outStack, preview.centerX(), preview.centerY(), 76, 76, 0.94F);
            if (c.over(preview)) hover = outStack;
        }
        if (recipe.outputCount() > 1) {
            c.right("×" + recipe.outputCount(), preview.right() - 2, preview.bottom() - 14, 0.90F, ACCENT_BRIGHT);
        }

        // Title and effect description on the right.
        int rx = preview.right() + 16;
        int rr = card.right() - 16;
        String outName = outStack.isEmpty() ? recipe.id() : outStack.getHoverName().getString();
        boldTextFit(c, outName, rx, card.y() + 18, 1.14F, rr - rx, TEXT);
        String desc = WorkshopCanvas.tr("g2.medbay.craft_desc_" + recipe.id());
        drawWrapped(c, desc, rx, card.y() + 42, 0.85F, rr - rx, 14, 3, MUTED);

        // 2x2 ingredient grid inside card for generous spacing and clear counts.
        int gridTop = preview.bottom() + 20;
        int matCols = 2;
        int matGapX = 10;
        int matGapY = 10;
        int matW = (card.width() - 32 - matGapX * (matCols - 1)) / matCols;
        int matH = 54;
        for (int i = 0; i < recipe.items().size(); i++) {
            var req = recipe.items().get(i);
            int col = i % matCols;
            int row = i / matCols;
            Rect cell = new Rect(card.x() + 16 + col * (matW + matGapX),
                    gridTop + row * (matH + matGapY), matW, matH);
            int have = backpackCount(state, req.itemId());
            ItemStack h = drawIngredientCell(c, g, cell, req.itemId(), have, req.count());
            if (!h.isEmpty()) hover = h;
        }

        // Primary craft button anchored to card bottom.
        int btnX = card.x() + 16;
        int btnW = card.width() - 32;
        int btnH = 38;
        int btnY = card.bottom() - btnH - 16;
        String label;
        if (!unlocked) {
            label = WorkshopCanvas.tr("g2.medbay.custom_locked_short");
        } else if (!allMats) {
            label = WorkshopCanvas.tr("g2.hideout.missing_resources");
        } else {
            label = WorkshopCanvas.tr("g2.medbay.craft_btn");
        }
        grainPrimaryButton(c, g, new Rect(btnX, btnY, btnW, btnH), label, canCraft,
                () -> request("craft_medicine", recipe.id()));
    }

    private void request(String action, String argument) {
        if (waiting) return;
        waiting = true;
        pendingAction = action;
        feedback = "";
        ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), action, argument, List.of()));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return c.click(x, y, button) || super.mouseClicked(x, y, button);
    }

    @Override public void removed() {
        if (!transition) HideoutClient.closed(state.session());
        if (!transition && minecraft != null && minecraft.getConnection() != null) {
            ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), "close", "", List.of()));
        }
        super.removed();
    }
}
