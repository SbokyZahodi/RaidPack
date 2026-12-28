package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.UiAnim;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.HideoutUiParts.*;
import static com.raidpack.hideout.client.WorkshopCanvas.*;

/**
 * Dedicated Laptop Terminal screen for abroad barter orders (Tiers I..III).
 */
public final class HideoutLaptopScreen extends Screen {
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

    private static final int HEADER_BOTTOM = PANEL_Y + 64;
    private static final int GRID_TOP = HEADER_BOTTOM + 16;
    private static final int GRID_H = 486;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private int barterTier = 1;
    private String confirmation = "", feedback = "";
    private boolean feedbackPositive;
    private boolean waiting, transition;
    private ItemStack hover = ItemStack.EMPTY;

    public HideoutLaptopScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.laptop.title"));
        accept(packet);
        int lvl = stationLevel(packet, "laptop");
        barterTier = Math.max(1, Math.min(HideoutProgression.MAX_BARTER_LEVEL, lvl));
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            boolean orderOk = waiting && packet.message().isBlank() && confirmation.startsWith("barter:");
            confirmation = "";
            waiting = false;
            feedback = orderOk ? WorkshopCanvas.tr("g2.laptop.order_done") : "";
            feedbackPositive = orderOk;
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            feedbackPositive = false;
            waiting = false;
            confirmation = "";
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

            int laptopLevel = stationLevel(state, "laptop");
            drawHeader(laptopLevel);
            drawBarterGrid(g, laptopLevel);

            drawFooter(c, CONTENT_X, CONTENT_RIGHT, PANEL_BOTTOM, feedback, feedbackPositive,
                    0, 0, "");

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

    private void drawHeader(int laptopLevel) {
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, CONTENT_X, PANEL_Y + 22, 18, ACCENT);
        float titleW = boldText(c, WorkshopCanvas.tr("g2.laptop.screen_title_upper"), CONTENT_X + 27, PANEL_Y + 23, 1.24F, TEXT);
        drawLevelPill(c, CONTENT_X + 27 + (int) Math.ceil(titleW) + 14, PANEL_Y + 20, laptopLevel, false, false, 0.0F);
        drawCloseButton(c, CONTENT_RIGHT, PANEL_Y + 18, this::onClose);

        // Channel tier selector pills aligned cleanly on the right of the header.
        int pillW = 152;
        int pillGap = 8;
        int tierCount = HideoutProgression.MAX_BARTER_LEVEL;
        int startX = CONTENT_RIGHT - 38 - (pillW * tierCount + pillGap * (tierCount - 1));
        int pillY = PANEL_Y + 16;
        int pillH = 32;
        for (int tier = 1; tier <= tierCount; tier++) {
            int t = tier;
            Rect pill = new Rect(startX + (tier - 1) * (pillW + pillGap), pillY, pillW, pillH);
            boolean sel = barterTier == tier;
            boolean unlocked = laptopLevel >= tier;
            float hov = c.hover(pill, !sel);
            int fill = sel ? FieldInventoryTheme.SELECTED
                    : UiAnim.lerpArgb(FieldInventoryTheme.CHIP, FieldInventoryTheme.CHIP_HOVER, hov);
            int idleBorder = unlocked ? FieldInventoryTheme.CELL_BORDER : QUIET_BORDER;
            int border = sel ? ACCENT : UiAnim.lerpArgb(idleBorder, ACCENT_SOFT, hov);
            c.box(pill, fill, border, 4);

            String label = WorkshopCanvas.tr("g2.laptop.tier_" + tier);
            int textColor = sel ? ACCENT_BRIGHT : (unlocked ? TEXT : MUTED);
            if (!unlocked) {
                float lw = c.measure(label, 0.88F);
                float totalW = 14 + lw;
                float lx = pill.centerX() - totalW / 2.0F;
                PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.LOCK, lx, pill.y() + 10.5F, 10, sel ? ACCENT : DIM);
                c.text(label, lx + 14, pill.y() + 10.5F, 0.88F, textColor);
            } else {
                c.center(label, pill.centerX(), pill.y() + 10.5F, 0.88F, textColor);
            }
            c.hit(pill, () -> {
                barterTier = t;
                confirmation = "";
                feedback = "";
            });
        }
    }

    private void drawBarterGrid(GuiGraphics g, int laptopLevel) {
        List<HideoutProgression.BarterRecipe> recipes = HideoutProgression.bartersForLevel(barterTier);
        int cols = 2;
        int gapX = 16;
        int gapY = 14;
        int cardW = (CONTENT_W - gapX) / cols;
        int cardH = (GRID_H - gapY) / 2;
        int topY = recipes.size() <= cols ? GRID_TOP + (GRID_H - cardH) / 2 : GRID_TOP;

        for (int i = 0; i < recipes.size(); i++) {
            var recipe = recipes.get(i);
            int col = i % cols;
            int row = i / cols;
            int cardX = recipes.size() == 1
                    ? CONTENT_X + (CONTENT_W - cardW) / 2
                    : CONTENT_X + col * (cardW + gapX);
            Rect card = new Rect(cardX, topY + row * (cardH + gapY), cardW, cardH);
            drawBarterCard(g, card, recipe, laptopLevel);
        }
    }

    private void drawBarterCard(GuiGraphics g, Rect card, HideoutProgression.BarterRecipe recipe, int laptopLevel) {
        boolean unlocked = laptopLevel >= recipe.requiredLaptopLevel();
        boolean affordable = recipe.roubles() <= 0 || state.roubles() >= recipe.roubles();
        boolean allMats = true;
        for (var req : recipe.items()) {
            if (backpackCount(state, req.itemId()) < req.count()) {
                allMats = false;
                break;
            }
        }
        boolean canOrder = unlocked && affordable && allMats && !waiting;
        boolean confirming = confirmation.equals("barter:" + recipe.id());

        int fill = confirming ? CARD_FILL_CONFIRM : CARD_FILL;
        int border = confirming ? ACCENT : QUIET_BORDER;
        c.box(card, fill, 0, 5);
        c.outline(card, border, confirming ? 1.1F : 0.7F, 5);

        boolean twoRowMats = recipe.items().size() > 3;

        // Unobstructed floating output preview on top-left (no inner box).
        int previewY = card.y() + (twoRowMats ? 10 : 14);
        int previewSize = twoRowMats ? 74 : 80;
        int iconSize = twoRowMats ? 62 : 68;
        Rect preview = new Rect(card.x() + 14, previewY, previewSize, previewSize);
        ItemStack outStack = resolveStack(recipe.outputItemId());
        if (!outStack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, outStack, preview.centerX(), preview.centerY(), iconSize, iconSize, 0.92F);
            if (c.over(preview)) hover = outStack;
        }
        if (recipe.outputCount() > 1) {
            c.right("×" + recipe.outputCount(), preview.right() - 2, preview.bottom() - 14, 0.90F, ACCENT_BRIGHT);
        }

        // Right title, optional rouble cost, and wrapped description.
        int rx = preview.right() + 14;
        int rr = card.right() - 12;
        int titleY = card.y() + (twoRowMats ? 12 : 14);
        String outName = outStack.isEmpty() ? recipe.id() : outStack.getHoverName().getString();
        if (recipe.roubles() > 0) {
            float pw = boldRight(c, money(recipe.roubles()), rr, titleY, 1.00F, affordable ? ACCENT : ERROR);
            boldTextFit(c, outName, rx, titleY, 1.08F, (int) Math.floor(rr - rx - pw - 8), TEXT);
        } else {
            boldTextFit(c, outName, rx, titleY, 1.08F, rr - rx, TEXT);
        }
        String subText = WorkshopCanvas.tr("g2.laptop.barter_desc_" + recipe.id());
        drawWrapped(c, subText, rx, titleY + (twoRowMats ? 22 : 24), 0.84F, rr - rx, twoRowMats ? 13 : 14, 3, MUTED);

        // Spacious ingredient strip (single row for 1..3 items, 2x2 grid for 4+ items).
        if (twoRowMats) {
            int matY = preview.bottom() + 8;
            int matH = 42;
            int matGapX = 8;
            int matGapY = 6;
            int matCols = 2;
            int matW = (card.width() - 24 - matGapX * (matCols - 1)) / matCols;
            for (int i = 0; i < recipe.items().size(); i++) {
                var req = recipe.items().get(i);
                int col = i % matCols;
                int row = i / matCols;
                Rect cell = new Rect(card.x() + 12 + col * (matW + matGapX),
                        matY + row * (matH + matGapY), matW, matH);
                int have = backpackCount(state, req.itemId());
                ItemStack h = drawIngredientCell(c, g, cell, req.itemId(), have, req.count());
                if (!h.isEmpty()) hover = h;
            }
        } else {
            int matY = preview.bottom() + 12;
            int matH = 50;
            int count = Math.max(1, recipe.items().size());
            int matGap = 8;
            int matW = (card.width() - 24 - matGap * (count - 1)) / count;
            for (int i = 0; i < recipe.items().size(); i++) {
                var req = recipe.items().get(i);
                Rect cell = new Rect(card.x() + 12 + i * (matW + matGap), matY, matW, matH);
                int have = backpackCount(state, req.itemId());
                ItemStack h = drawIngredientCell(c, g, cell, req.itemId(), have, req.count());
                if (!h.isEmpty()) hover = h;
            }
        }

        // Bottom order button.
        int btnX = card.x() + 12;
        int btnW = card.width() - 24;
        int btnY = card.bottom() - 46;
        int btnH = 34;
        if (confirming) {
            int cancelW = 118;
            int gap = 8;
            c.button(new Rect(btnX, btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(btnX + cancelW + gap, btnY, btnW - cancelW - gap, btnH),
                    WorkshopCanvas.tr("g2.laptop.confirm_order"), canOrder, () -> request("barter_laptop", recipe.id()));
        } else {
            String label;
            if (!unlocked) {
                label = WorkshopCanvas.tr("g2.laptop.requires_level", HideoutProgression.roman(recipe.requiredLaptopLevel()));
            } else if (!allMats) {
                label = WorkshopCanvas.tr("g2.hideout.missing_resources");
            } else if (!affordable) {
                label = WorkshopCanvas.tr("g2.hideout.not_enough", money(recipe.roubles() - state.roubles()));
            } else {
                label = WorkshopCanvas.tr("g2.laptop.order_btn");
            }
            grainPrimaryButton(c, g, new Rect(btnX, btnY, btnW, btnH), label, canOrder,
                    () -> confirmation = "barter:" + recipe.id());
        }
    }

    private void request(String action, String argument) {
        if (waiting) return;
        waiting = true;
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
