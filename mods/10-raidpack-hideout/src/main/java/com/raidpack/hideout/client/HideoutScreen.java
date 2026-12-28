package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutRules;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.HideoutUiParts.*;
import static com.raidpack.hideout.client.WorkshopCanvas.*;

/**
 * Centered matte Modern UI planning board dedicated exclusively to installing
 * and upgrading hideout stations (Radio, Workshop, Laptop, Medbay; levels I..III).
 * Each station's operational UI lives on its own physical station block.
 */
public final class HideoutScreen extends Screen {
    private static final int PANEL_X = 120;
    private static final int PANEL_Y = 46;
    private static final int PANEL_W = 1040;
    private static final int PANEL_H = 628;
    private static final int PANEL_RIGHT = PANEL_X + PANEL_W;
    private static final int PANEL_BOTTOM = PANEL_Y + PANEL_H;
    private static final int INNER_PAD = 28;
    private static final int CONTENT_X = PANEL_X + INNER_PAD;
    private static final int CONTENT_RIGHT = PANEL_RIGHT - INNER_PAD;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;

    private static final int HEADER_BOTTOM = PANEL_Y + 64;
    private static final int CARD_Y = HEADER_BOTTOM + 16;
    private static final int CARD_H = 486;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", feedback = "";
    private boolean waiting, transition;
    private ItemStack hover = ItemStack.EMPTY;
    private long lastFrameNanos = System.nanoTime();
    private float elapsedSec;

    public HideoutScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.hideout.development_title"));
        accept(packet);
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            confirmation = "";
            waiting = false;
            feedback = "";
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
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
        stepClock();
        hover = ItemStack.EMPTY;
        c.begin(g, width, height, mouseX, mouseY);
        try {
            FieldInventoryTheme.panel(g, c.ui, PANEL_X, PANEL_Y, PANEL_RIGHT, PANEL_BOTTOM);
            g.flush();

            drawHeader();
            drawStationsGrid(g);

            int totalSteps = HideoutRules.UPGRADES.size() * HideoutProgression.MAX_LEVEL;
            int doneSteps = 0;
            for (String id : HideoutRules.UPGRADES) doneSteps += stationLevel(state, id);
            drawFooter(c, CONTENT_X, CONTENT_RIGHT, PANEL_BOTTOM, feedback, false,
                    doneSteps, totalSteps, "");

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

    private void stepClock() {
        long now = System.nanoTime();
        float dt = Math.max(0.001F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        elapsedSec += dt;
    }

    private void drawHeader() {
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.FURNITURE, CONTENT_X, PANEL_Y + 22, 19, ACCENT);
        boldText(c, WorkshopCanvas.tr("g2.hideout.development_title_upper"), CONTENT_X + 28, PANEL_Y + 23, 1.28F, TEXT);
        drawCloseButton(c, CONTENT_RIGHT, PANEL_Y + 18, this::onClose);
        drawBalance(c, CONTENT_RIGHT - 38, PANEL_Y, state.roubles());
    }

    private void drawStationsGrid(GuiGraphics g) {
        int cols = 2;
        int gapX = 16;
        int gapY = 14;
        int cardW = (CONTENT_W - gapX) / cols;
        int cardH = (CARD_H - gapY) / 2;
        for (int i = 0; i < HideoutRules.UPGRADES.size(); i++) {
            String id = HideoutRules.UPGRADES.get(i);
            int col = i % cols;
            int row = i / cols;
            Rect card = new Rect(CONTENT_X + col * (cardW + gapX), CARD_Y + row * (cardH + gapY), cardW, cardH);
            drawStationCard(g, card, id);
        }
    }

    private void drawStationCard(GuiGraphics g, Rect card, String id) {
        int level = stationLevel(state, id);
        boolean owned = level > 0;
        boolean maxed = level >= HideoutProgression.MAX_LEVEL;
        HideoutProgression.Stage next = HideoutProgression.nextStage(id, level);
        String installError = owned ? "" : WorkshopCanvas.trMessage(state.details().getString(id + "Error"));

        boolean confirming = confirmation.equals("station:" + id);

        int bodyFill = confirming ? CARD_FILL_CONFIRM : CARD_FILL;
        int border = confirming ? ACCENT
                : maxed ? DONE_BORDER
                : QUIET_BORDER;
        c.box(card, bodyFill, 0, 5);
        c.outline(card, border, confirming ? 1.1F : 0.7F, 5);

        // Left column: unobstructed floating 3D equipment preview + quiet inline level readout.
        Rect stage = new Rect(card.x() + 14, card.y() + 14, 108, 108);
        g.flush();
        drawPreview(g, stage, id);

        int statusY = stage.bottom() + 8;
        if (owned) {
            String lvlText = WorkshopCanvas.tr("g2.hideout.level_badge",
                    HideoutProgression.roman(level), HideoutProgression.roman(HideoutProgression.MAX_LEVEL));
            float textW = c.measure(lvlText, 0.84F);
            int iconW = 15;
            float startX = stage.centerX() - (iconW + textW) / 2.0F;
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, startX, statusY, 10, maxed ? DONE_GREEN : ACCENT);
            c.text(lvlText, startX + iconW, statusY + 0.5F, 0.84F, maxed ? DONE_GREEN : ACCENT);
        } else {
            c.center(WorkshopCanvas.tr("g2.hideout.not_installed_short"),
                    stage.centerX(), statusY + 1, 0.78F, DIM);
        }

        // Right column: title, price, wrapped 2-line description, requirements/status.
        int rx = stage.right() + 14;
        int rr = card.right() - 12;
        int rw = rr - rx;
        int titleY = card.y() + 12;
        String title = WorkshopCanvas.trMessage(HideoutRules.title(id));

        if (next != null) {
            boolean affordable = state.roubles() >= next.roubles();
            String priceText = money(next.roubles());
            float priceW = boldRight(c, priceText, rr, titleY + 1, 1.02F, affordable ? ACCENT : ERROR);
            boldTextFit(c, title, rx, titleY, 1.10F, (int) Math.floor(rw - priceW - 8), TEXT);
        } else {
            boldTextFit(c, title, rx, titleY, 1.10F, rw, TEXT);
        }

        int descY = titleY + 21;
        String descKey = next != null
                ? "g2.hideout." + id + "_stage_" + next.level()
                : "g2.hideout." + id + "_max_desc";
        drawWrapped(c, WorkshopCanvas.tr(descKey), rx, descY, 0.80F, rw, 13, 2, MUTED);

        int bodyY = descY + 30;
        if (!owned) {
            drawLevelZeroBody(g, card, id, next, installError, confirming, rx, rw, bodyY);
        } else if (next != null) {
            drawUpgradeBody(g, card, id, next, confirming, rx, rw, bodyY);
        }
    }

    private void drawLevelZeroBody(GuiGraphics g, Rect card, String id, HideoutProgression.Stage next,
                                   String error, boolean confirming, int rx, int rw, int bodyY) {
        int price = next != null ? next.roubles() : HideoutRules.price(id);
        boolean affordable = state.roubles() >= price;
        boolean canBuy = error.isBlank() && affordable && !waiting;

        if (!confirming && (!error.isBlank() || !affordable)) {
            int statusY = bodyY + 14;
            PdaGlyphs.Icon icon = !error.isBlank() ? PdaGlyphs.Icon.INFO : PdaGlyphs.Icon.COIN;
            String statusText = !error.isBlank()
                    ? error
                    : WorkshopCanvas.tr("g2.hideout.not_enough", money(price - state.roubles()));
            PdaGlyphs.draw(c.ui, icon, rx, statusY, 12, ERROR);
            drawWrapped(c, statusText, rx + 18, statusY, 0.80F, rw - 18, 13, 2, ERROR);
        }

        int btnX = card.x() + 12;
        int btnW = card.width() - 24;
        int btnY = card.bottom() - 44;
        int btnH = 34;
        if (confirming) {
            int cancelW = 116;
            int gap = 8;
            c.button(new Rect(btnX, btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(btnX + cancelW + gap, btnY, btnW - cancelW - gap, btnH),
                    waiting ? WorkshopCanvas.tr("g2.hideout.installing")
                            : WorkshopCanvas.tr("g2.hideout.confirm_install", money(price)),
                    canBuy, () -> request("buy", id));
        } else {
            grainPrimaryButton(c, g, new Rect(btnX, btnY, btnW, btnH),
                    WorkshopCanvas.tr("g2.common.install"), canBuy, () -> confirmation = "station:" + id);
        }
    }

    private void drawUpgradeBody(GuiGraphics g, Rect card, String id, HideoutProgression.Stage next,
                                 boolean confirming, int rx, int rw, int bodyY) {
        int cols = 2;
        int gapX = 6;
        int gapY = 5;
        int cellW = (rw - gapX) / cols;
        int cellH = 36;
        int depositableTotal = 0;
        boolean allItemsDone = true;

        List<HideoutProgression.Requirement> reqs = next.items();
        for (int i = 0; i < reqs.size(); i++) {
            var req = reqs.get(i);
            int col = i % cols;
            int row = i / cols;
            Rect cell = new Rect(rx + col * (cellW + gapX), bodyY + row * (cellH + gapY), cellW, cellH);

            int have = contributed(state, id, next.level(), req.itemId());
            int inBag = backpackCount(state, req.itemId());
            int needMore = Math.max(0, req.count() - have);
            if (needMore > 0) allItemsDone = false;
            int canAdd = Math.min(needMore, inBag);
            depositableTotal += canAdd;

            String itemArg = id + ":" + req.itemId();
            ItemStack hoveredStack = drawContributionRow(c, g, cell, req.itemId(), have, req.count(), canAdd,
                    waiting, () -> request("contribute", itemArg));
            if (!hoveredStack.isEmpty()) hover = hoveredStack;
        }

        int btnX = card.x() + 12;
        int btnW = card.width() - 24;
        int btnY = card.bottom() - 44;
        int btnH = 34;
        boolean affordable = state.roubles() >= next.roubles();
        boolean canUpgrade = allItemsDone && affordable && !waiting;
        String roman = HideoutProgression.roman(next.level());

        if (confirming) {
            int cancelW = 116;
            int gap = 8;
            c.button(new Rect(btnX, btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(btnX + cancelW + gap, btnY, btnW - cancelW - gap, btnH),
                    WorkshopCanvas.tr("g2.hideout.confirm_upgrade", roman, money(next.roubles())),
                    canUpgrade, () -> request("upgrade", id));
        } else if (!allItemsDone) {
            if (depositableTotal > 0) {
                int depositW = (btnW - 8) / 2;
                int upgW = btnW - depositW - 8;
                grainPrimaryButton(c, g, new Rect(btnX, btnY, depositW, btnH),
                        WorkshopCanvas.tr("g2.hideout.deposit_all", depositableTotal),
                        !waiting, () -> request("contribute", id));
                c.button(new Rect(btnX + depositW + 8, btnY, upgW, btnH),
                        WorkshopCanvas.tr("g2.hideout.upgrade_to", roman), false, () -> { });
            } else {
                c.button(new Rect(btnX, btnY, btnW, btnH),
                        WorkshopCanvas.tr("g2.hideout.deposit_none"), false, () -> { });
            }
        } else {
            String label = affordable
                    ? WorkshopCanvas.tr("g2.hideout.upgrade_to", roman)
                    : WorkshopCanvas.tr("g2.hideout.not_enough", money(next.roubles() - state.roubles()));
            grainPrimaryButton(c, g, new Rect(btnX, btnY, btnW, btnH), label, canUpgrade,
                    () -> confirmation = "station:" + id);
        }
    }

    private void drawPreview(GuiGraphics g, Rect stage, String id) {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("zcraft_decorations", equipmentId(id)));
        if (item != null && item != Items.AIR) {
            boolean small = id.equals("radio") || id.equals("laptop");
            int cy = stage.centerY() + (small ? 4 : 6);
            int size = small ? 86 : 90;
            GlassItemIcons.renderModel(g, c.font, new ItemStack(item),
                    stage.centerX(), cy, size, size, 0.88F);
            return;
        }
        PdaGlyphs.Icon fallback = switch (id) {
            case "radio" -> PdaGlyphs.Icon.RADIO;
            case "laptop" -> PdaGlyphs.Icon.SIGNAL;
            case "medbay" -> PdaGlyphs.Icon.MEDICAL;
            default -> PdaGlyphs.Icon.TOOL;
        };
        PdaGlyphs.draw(c.ui, fallback, stage.centerX() - 22, stage.centerY() - 22, 44, ACCENT_SOFT);
    }

    private static String equipmentId(String id) {
        return switch (id) {
            case "radio" -> "sfz_laoshishouyinji";
            case "laptop" -> "bi_ji_ben";
            case "medbay" -> "yi_liao_gui_1";
            default -> "gong_zuo_tai_3";
        };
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
