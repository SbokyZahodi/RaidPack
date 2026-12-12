package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.SmoothGuiTextures;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutRules;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.WorkshopCanvas.*;

/** Centered matte Modern UI planning board for hideout stations: radio station and workshop. */
public final class HideoutScreen extends Screen {
    private static final int PANEL_X = 188;
    private static final int PANEL_Y = 74;
    private static final int PANEL_W = 904;
    private static final int PANEL_H = 572;
    private static final int PANEL_RIGHT = PANEL_X + PANEL_W;
    private static final int PANEL_BOTTOM = PANEL_Y + PANEL_H;
    private static final int INNER_PAD = 28;
    private static final int CONTENT_X = PANEL_X + INNER_PAD;
    private static final int CONTENT_RIGHT = PANEL_RIGHT - INNER_PAD;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;

    private static final int HEADER_BOTTOM = PANEL_Y + 70;
    private static final int CARD_Y = HEADER_BOTTOM + 20;
    private static final int CARD_H = 412;
    private static final int CARD_GAP = 20;

    private static final int STAGE_INSET = 12;
    private static final int STAGE_H = 186;
    private static final int BODY_PAD = 18;
    private static final int TRAY_INSET = 14;
    private static final int TRAY_Y_OFFSET = 288;
    private static final int TRAY_H = 110;

    private static final int CARD_FILL = 0x98101518;
    private static final int CARD_FILL_HOVER = 0xAC141B1F;
    private static final int CARD_FILL_CONFIRM = 0xB6171F23;
    private static final int STAGE_FILL = 0xB40B1013;
    private static final int TRAY_FILL = 0x520B1013;
    private static final int CHIP_FILL = 0x3E1E272B;
    private static final int CHIP_TEXT = 0xFFD4DBD9;
    private static final int CORNER_ACTIVE = 0x6EC3B796;
    private static final int CORNER_IDLE = 0x3A596469;

    private static final float TEXT_SCALE = 1.25F;
    private static final ResourceLocation AMBER_GRAIN = new ResourceLocation(
            "raidpack", "textures/gui/characters/amber_grain.png");
    private static final int AMBER_GRAIN_W = 468;
    private static final int AMBER_GRAIN_H = 78;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", feedback = "";
    private boolean waiting, transition;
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
        c.begin(g, width, height, mouseX, mouseY);
        try {
            FieldInventoryTheme.panel(g, c.ui, PANEL_X, PANEL_Y, PANEL_RIGHT, PANEL_BOTTOM);
            g.flush();
            c.line(PANEL_X + 1, HEADER_BOTTOM, PANEL_RIGHT - 1, HEADER_BOTTOM, SEPARATOR);
            g.flush();
            drawHeader();

            int count = Math.max(1, HideoutRules.UPGRADES.size());
            int cardW = (CONTENT_W - CARD_GAP * (count - 1)) / count;
            int ownedCount = 0;
            for (int i = 0; i < HideoutRules.UPGRADES.size(); i++) {
                String id = HideoutRules.UPGRADES.get(i);
                if (state.details().getBoolean(id)) ownedCount++;
                Rect card = new Rect(CONTENT_X + i * (cardW + CARD_GAP), CARD_Y, cardW, CARD_H);
                drawCard(g, card, id);
            }

            drawFooter(ownedCount);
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
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.FURNITURE, CONTENT_X, PANEL_Y + 26, 19, ACCENT);
        boldText(WorkshopCanvas.tr("g2.hideout.development_title_upper"), CONTENT_X + 28, PANEL_Y + 27, 1.36F, TEXT);

        c.right(WorkshopCanvas.tr("g2.workshop.balance_upper"), CONTENT_RIGHT, PANEL_Y + 17, 0.76F, MUTED);
        String moneyText = money(state.roubles());
        float moneyW = boldRight(moneyText, CONTENT_RIGHT, PANEL_Y + 32, 1.30F, TEXT);
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.COIN, CONTENT_RIGHT - moneyW - 21, PANEL_Y + 33, 14, ACCENT);
    }

    private void drawFooter(int ownedCount) {
        Rect closeArea = new Rect(CONTENT_X, PANEL_BOTTOM - 52, 134, 34);
        boolean closeHover = c.over(closeArea);
        c.box(new Rect(closeArea.x(), closeArea.y() + 4, 40, 26),
                closeHover ? 0x703D372C : 0x58101518, closeHover ? ACCENT : ACCENT_SOFT, 4);
        c.center("ESC", closeArea.x() + 20, closeArea.y() + 12, 0.90F, ACCENT);
        c.text(WorkshopCanvas.tr("g2.common.close"), closeArea.x() + 50, closeArea.y() + 11, 1.04F,
                closeHover ? TEXT : MUTED);
        c.hit(closeArea, this::onClose);

        int total = HideoutRules.UPGRADES.size();
        String count = ownedCount + " / " + total;
        int countColor = ownedCount == total ? ACCENT : MUTED;
        c.right(count, CONTENT_RIGHT, PANEL_BOTTOM - 41, 1.00F, countColor);

        int segX = CONTENT_RIGHT - (int) Math.ceil(c.measure(count, 1.00F)) - 16;
        for (int i = total - 1; i >= 0; i--) {
            segX -= 36;
            boolean filled = i < ownedCount;
            c.box(new Rect(segX, PANEL_BOTTOM - 37, 36, 6),
                    filled ? ACCENT : 0x36454F52,
                    filled ? 0 : 0x36596469, 3.0F);
            segX -= 6;
        }

        if (!feedback.isBlank()) {
            int msgX = closeArea.right() + 20;
            c.textFit(feedback, msgX, PANEL_BOTTOM - 41, 0.98F, segX - msgX - 16, ERROR);
        }
    }

    private void drawCard(GuiGraphics g, Rect card, String id) {
        boolean owned = state.details().getBoolean(id);
        String error = WorkshopCanvas.trMessage(state.details().getString(id + "Error"));
        int price = HideoutRules.price(id);
        boolean affordable = state.roubles() >= price;
        boolean canBuy = !owned && error.isBlank() && affordable && !waiting;
        boolean confirming = !owned && confirmation.equals(id);
        boolean hovered = c.over(card);

        int bodyFill = confirming ? CARD_FILL_CONFIRM
                : (!owned && canBuy && hovered) ? CARD_FILL_HOVER : CARD_FILL;
        int border = confirming ? ACCENT
                : owned ? 0x6A8A826B
                : (!owned && canBuy && hovered) ? 0xA0C3B796
                : FieldInventoryTheme.CELL_BORDER;
        c.box(card, bodyFill, 0, 5);
        c.outline(card, border, confirming ? 1.1F : 0.75F, 5);
        drawCornerTicks(g, card, confirming || owned || (!owned && canBuy && hovered) ? CORNER_ACTIVE : CORNER_IDLE);

        Rect stage = new Rect(card.x() + STAGE_INSET, card.y() + STAGE_INSET,
                card.width() - STAGE_INSET * 2, STAGE_H);
        drawStage(g, stage, id, owned);

        int textX = card.x() + BODY_PAD;
        int textRight = card.right() - BODY_PAD;
        int titleY = card.y() + STAGE_INSET + STAGE_H + 14;
        String title = WorkshopCanvas.trMessage(HideoutRules.title(id));
        if (!owned) {
            String priceText = money(price);
            float priceW = boldRight(priceText, textRight, titleY + 1, 1.24F, affordable ? ACCENT : ERROR);
            boldTextFit(title, textX, titleY, 1.38F, (int) Math.floor(textRight - textX - priceW - 14), TEXT);
        } else {
            boldTextFit(title, textX, titleY, 1.38F, textRight - textX, TEXT);
        }

        drawTraits(card, id, owned, textX, titleY + 34);

        if (owned) {
            drawOwnedTray(card, id);
        } else {
            drawPurchaseZone(g, card, id, error, price, affordable, canBuy, confirming);
        }
    }

    private void drawCornerTicks(GuiGraphics g, Rect r, int color) {
        g.flush();
        g.fill(r.x() + 5, r.y() + 5, r.x() + 12, r.y() + 6, color);
        g.fill(r.x() + 5, r.y() + 6, r.x() + 6, r.y() + 12, color);
        g.fill(r.right() - 12, r.bottom() - 6, r.right() - 5, r.bottom() - 5, color);
        g.fill(r.right() - 6, r.bottom() - 12, r.right() - 5, r.bottom() - 6, color);
        g.flush();
    }

    private void drawStage(GuiGraphics g, Rect stage, String id, boolean owned) {
        c.box(stage, STAGE_FILL, 0x36596469, 4);
        g.flush();

        drawPreview(g, stage, id);

        if (owned) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200.0F);
            try {
                drawStageBadge(stage, id);
            } finally {
                g.pose().popPose();
            }
        }
    }

    private void drawStageBadge(Rect stage, String id) {
        boolean radio = id.equals("radio");
        boolean playing = radio && state.details().getBoolean("RadioPlaying");
        String label = radio
                ? (playing ? WorkshopCanvas.tr("g2.radio.playing") : WorkshopCanvas.tr("g2.radio.off_short"))
                : WorkshopCanvas.tr("g2.weapon.installed_short");
        boolean active = !radio || playing;

        float fontSize = 0.84F;
        int iconArea = 18;
        int padX = 9;
        int w = padX + iconArea + (int) Math.ceil(c.measure(label, fontSize)) + padX;
        int h = 22;
        Rect badge = new Rect(stage.right() - w - 10, stage.y() + 10, w, h);

        int fill = active ? 0xDC1C2322 : 0xD411171A;
        int border = active ? 0x86C3B796 : 0x55596469;
        c.box(badge, fill, border, 3.5F);
        if (active) {
            c.box(new Rect(badge.x() + 1, badge.y() + 1, badge.width() - 2, badge.height() - 2),
                    0x1AC3B796, 0, 3.0F);
        }

        if (radio && playing) {
            drawEqualizer(badge.x() + padX, badge.y() + 6);
        } else if (radio) {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, badge.x() + padX, badge.y() + 6, 10, DIM);
        } else {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, badge.x() + padX, badge.y() + 6, 10, ACCENT);
        }
        c.text(label, badge.x() + padX + iconArea, badge.y() + 6.5F, fontSize, active ? ACCENT_BRIGHT : MUTED);
    }

    /** Calm live level bars bound to actual RadioPlaying state. */
    private void drawEqualizer(int x, int y) {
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

    private void drawPreview(GuiGraphics g, Rect stage, String id) {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("zcraft_decorations", equipmentId(id)));
        if (item != null && item != Items.AIR) {
            boolean radio = id.equals("radio");
            int cy = stage.centerY() - (radio ? 22 : 5);
            float fill = radio ? 1.04F : 0.80F;
            GlassItemIcons.renderModel(g, c.font, new ItemStack(item),
                    stage.centerX(), cy, radio ? 224 : 240, 184, fill);
            return;
        }
        PdaGlyphs.Icon fallback = id.equals("radio") ? PdaGlyphs.Icon.RADIO : PdaGlyphs.Icon.TOOL;
        PdaGlyphs.draw(c.ui, fallback, stage.centerX() - 32, stage.centerY() - 32, 64, ACCENT_SOFT);
    }

    private void drawTraits(Rect card, String id, boolean owned, int startX, int y) {
        if (id.equals("radio")) {
            traitChip(startX, y, PdaGlyphs.Icon.WAVEFORM, WorkshopCanvas.tr("g2.hideout.trait_music"), owned);
            return;
        }
        int next = traitChip(startX, y, PdaGlyphs.Icon.TOOL, WorkshopCanvas.tr("g2.hideout.trait_repair"), owned);
        traitChip(next + 8, y, PdaGlyphs.Icon.ARMOR, WorkshopCanvas.tr("g2.hideout.trait_mods"), owned);
    }

    private int traitChip(int x, int y, PdaGlyphs.Icon icon, String label, boolean owned) {
        float size = 0.92F;
        int w = 27 + (int) Math.ceil(c.measure(label, size)) + 11;
        Rect chip = new Rect(x, y, w, 26);
        c.box(chip, CHIP_FILL, 0x4C596469, 3.5F);
        PdaGlyphs.draw(c.ui, icon, x + 9, y + 7, 12, owned ? ACCENT : ACCENT_SOFT);
        c.text(label, x + 26, y + 8, size, CHIP_TEXT);
        return chip.right();
    }

    private void drawOwnedTray(Rect card, String id) {
        Rect tray = new Rect(card.x() + TRAY_INSET, card.y() + TRAY_Y_OFFSET,
                card.width() - TRAY_INSET * 2, TRAY_H);
        c.box(tray, TRAY_FILL, 0x32596469, 4);

        int x = tray.x() + 14;
        int maxW = tray.width() - 28;
        if (id.equals("radio")) {
            boolean playing = state.details().getBoolean("RadioPlaying");
            if (playing) {
                keyHintRow(x, tray.y() + 20, maxW, WorkshopCanvas.tr("g2.hideout.key_rmb"),
                        WorkshopCanvas.tr("g2.radio.action_next"), TEXT);
                keyHintRow(x, tray.y() + 62, maxW, WorkshopCanvas.tr("g2.hideout.key_shift_rmb"),
                        WorkshopCanvas.tr("g2.radio.action_stop"), MUTED);
            } else {
                keyHintRow(x, tray.y() + 42, maxW, WorkshopCanvas.tr("g2.hideout.key_rmb"),
                        WorkshopCanvas.tr("g2.radio.action_start"), TEXT);
            }
        } else {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.ACTIVITY, x + 1, tray.y() + 25, 13, ACCENT);
            c.textFit(WorkshopCanvas.tr("g2.hideout.installed_in_shelter"),
                    x + 22, tray.y() + 26, 0.96F, maxW - 22, MUTED);
            keyHintRow(x, tray.y() + 62, maxW, WorkshopCanvas.tr("g2.hideout.key_rmb"),
                    WorkshopCanvas.tr("g2.workshop.action_open"), TEXT);
        }
    }

    private void keyHintRow(int x, int y, int maxW, String key, String label, int labelColor) {
        float keySize = 0.86F;
        int keyW = Math.max(38, (int) Math.ceil(c.measure(key, keySize)) + 16);
        Rect keyRect = new Rect(x, y, keyW, 24);
        c.box(keyRect, 0x6A101518, ACCENT_SOFT, 3.5F);
        c.center(key, keyRect.centerX(), y + 7, keySize, ACCENT);
        c.textFit(label, keyRect.right() + 12, y + 6.5F, 0.96F, maxW - keyW - 12, labelColor);
    }

    private void drawPurchaseZone(GuiGraphics g, Rect card, String id, String error, int price,
                                  boolean affordable, boolean canBuy, boolean confirming) {
        int textX = card.x() + BODY_PAD;
        int textW = card.width() - BODY_PAD * 2;
        int statusY = card.y() + TRAY_Y_OFFSET + 6;

        PdaGlyphs.Icon icon;
        String statusText;
        int statusColor;
        if (confirming) {
            icon = PdaGlyphs.Icon.COIN;
            statusText = WorkshopCanvas.tr("g2.hideout.confirm_spend", money(price));
            statusColor = ACCENT_BRIGHT;
        } else if (!error.isBlank()) {
            icon = PdaGlyphs.Icon.INFO;
            statusText = error;
            statusColor = ERROR;
        } else if (!affordable) {
            icon = PdaGlyphs.Icon.COIN;
            statusText = WorkshopCanvas.tr("g2.hideout.not_enough", money(price - state.roubles()));
            statusColor = ERROR;
        } else {
            icon = PdaGlyphs.Icon.CHECK;
            statusText = WorkshopCanvas.tr("g2.hideout.free_space");
            statusColor = MUTED;
        }

        PdaGlyphs.draw(c.ui, icon, textX, statusY, 13, statusColor);
        List<String> lines = c.wrap(statusText, 0.94F, textW - 22);
        int maxLines = Math.min(2, lines.size());
        for (int i = 0; i < maxLines; i++) {
            String line = lines.get(i);
            if (i == maxLines - 1 && lines.size() > maxLines) {
                c.textFit(line + "…", textX + 22, statusY + 1 + i * 16, 0.94F, textW - 22, statusColor);
            } else {
                c.text(line, textX + 22, statusY + 1 + i * 16, 0.94F, statusColor);
            }
        }

        int btnX = card.x() + TRAY_INSET;
        int btnW = card.width() - TRAY_INSET * 2;
        int btnY = card.y() + TRAY_Y_OFFSET + 62;
        int btnH = 46;
        if (confirming) {
            int cancelW = 138;
            int gap = 10;
            Rect cancel = new Rect(btnX, btnY, cancelW, btnH);
            Rect confirm = new Rect(btnX + cancelW + gap, btnY, btnW - cancelW - gap, btnH);
            c.button(cancel, WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(g, confirm,
                    waiting ? WorkshopCanvas.tr("g2.hideout.installing") : WorkshopCanvas.tr("g2.common.confirm"),
                    canBuy, () -> request("buy", id));
        } else {
            Rect action = new Rect(btnX, btnY, btnW, btnH);
            grainPrimaryButton(g, action, WorkshopCanvas.tr("g2.common.install"), canBuy, () -> confirmation = id);
        }
    }

    private void grainPrimaryButton(GuiGraphics g, Rect area, String label, boolean enabled, Runnable action) {
        boolean hovered = enabled && c.over(area);
        c.box(area, enabled ? (hovered ? ACCENT_BRIGHT : ACCENT) : 0x34232B2E,
                enabled ? 0 : 0x48596469, 4);
        if (enabled && area.width() > 8 && area.height() > 8) {
            SmoothGuiTextures.draw(g, AMBER_GRAIN, 0.34F, () ->
                    g.blit(AMBER_GRAIN, area.x() + 4, area.y() + 4, area.width() - 8, area.height() - 8,
                            0, 0, AMBER_GRAIN_W, AMBER_GRAIN_H, AMBER_GRAIN_W, AMBER_GRAIN_H));
            g.flush();
        }
        Component bold = Component.literal(label).withStyle(Style.EMPTY.withBold(true));
        float rawW = Math.max(1.0F, c.font.width(bold) * TEXT_SCALE);
        float fit = Math.min(1.16F, (area.width() - 18.0F) / rawW);
        float drawW = c.font.width(bold) * fit * TEXT_SCALE;
        float drawY = area.y() + (area.height() - 11.25F * fit) / 2.0F;
        drawComponent(bold, area.centerX() - drawW / 2.0F, drawY, fit, enabled ? 0xFF17191A : DIM);
        if (enabled) c.hit(area, action);
    }

    private void boldText(String value, float x, float y, float size, int color) {
        drawComponent(Component.literal(value).withStyle(Style.EMPTY.withBold(true)), x, y, size, color);
    }

    private float boldRight(String value, float rightX, float y, float size, int color) {
        Component comp = Component.literal(value).withStyle(Style.EMPTY.withBold(true));
        float w = c.font.width(comp) * size * TEXT_SCALE;
        drawComponent(comp, rightX - w, y, size, color);
        return w;
    }

    private void boldTextFit(String value, float x, float y, float size, int maxWidth, int color) {
        if (maxWidth <= 0) return;
        Component comp = Component.literal(value).withStyle(Style.EMPTY.withBold(true));
        float w = c.font.width(comp) * size * TEXT_SCALE;
        float fit = w > maxWidth ? size * (maxWidth / Math.max(1.0F, w)) : size;
        drawComponent(comp, x, y, fit, color);
    }

    private void drawComponent(Component comp, float x, float y, float size, int color) {
        float s = size * TEXT_SCALE;
        c.g.pose().pushPose();
        c.g.pose().translate(x, y, 0);
        c.g.pose().scale(s, s, 1);
        c.g.drawString(c.font, comp, 0, 0, color, false);
        c.g.pose().popPose();
    }

    private static String equipmentId(String id) {
        return id.equals("radio") ? "sfz_laoshishouyinji" : "gong_zuo_tai_3";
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
