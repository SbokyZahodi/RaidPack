package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.RadioForecast;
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
 * Dedicated Radio Station screen combining live broadcast & cassette controls
 * (Levels I..III) with Tier 2 route scouting and North Trail Map barter.
 *
 * <p>Uses a flat obsidian layout directly on the main shell without nested
 * column wrappers, preview frames or redundant header/footer borders.</p>
 */
public final class HideoutRadioScreen extends Screen {
    private static final int PANEL_X = 120;
    private static final int PANEL_Y = 44;
    private static final int PANEL_W = 1040;
    private static final int PANEL_H = 632;
    private static final int PANEL_RIGHT = PANEL_X + PANEL_W;
    private static final int PANEL_BOTTOM = PANEL_Y + PANEL_H;
    private static final int INNER_PAD = 28;
    private static final int CONTENT_X = PANEL_X + INNER_PAD;
    private static final int CONTENT_RIGHT = PANEL_RIGHT - INNER_PAD;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", pendingAction = "", feedback = "";
    private boolean feedbackPositive;
    private boolean waiting, transition;
    private ItemStack hover = ItemStack.EMPTY;
    private long lastFrameNanos = System.nanoTime();
    private float elapsedSec;

    public HideoutRadioScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.radio.title"));
        accept(packet);
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            waiting = false;
            if (packet.message().isBlank()) {
                if (pendingAction.equals("exchange_t2_pass")) {
                    feedback = WorkshopCanvas.tr("g2.routes.exchange_done");
                    feedbackPositive = true;
                } else if (pendingAction.equals("unlock_t2")) {
                    feedback = WorkshopCanvas.tr("g2.routes.unlocked_banner");
                    feedbackPositive = true;
                } else if (pendingAction.equals("radio_load_cassette")) {
                    feedback = WorkshopCanvas.tr("g2.radio.cassette_loaded_ui");
                    feedbackPositive = true;
                } else {
                    feedback = "";
                    feedbackPositive = false;
                }
            }
            confirmation = "";
            pendingAction = "";
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            feedbackPositive = false;
            waiting = false;
            confirmation = "";
            pendingAction = "";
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

            int radioLevel = stationLevel(state, "radio");
            drawHeader(radioLevel);

            Rect receiverBar = new Rect(CONTENT_X, PANEL_Y + 66, CONTENT_W, 40);
            drawReceiverBar(g, receiverBar);

            Rect forecastBar = new Rect(CONTENT_X, receiverBar.bottom() + 8, CONTENT_W, 34);
            drawForecastBar(forecastBar, radioLevel);

            int bodyTop = forecastBar.bottom() + 18;
            int bodyBottom = PANEL_BOTTOM - 58;
            int bodyH = bodyBottom - bodyTop;
            int leftW = 434;
            int gap = 32;
            int rightW = CONTENT_W - leftW - gap;
            Rect routeArea = new Rect(CONTENT_X, bodyTop, leftW, bodyH);
            Rect exchangeArea = new Rect(CONTENT_X + leftW + gap, bodyTop, rightW, bodyH);

            boolean unlocked = state.details().getBoolean(HideoutProgression.TIER2_UNLOCKED_KEY);
            drawTier2RouteSection(g, routeArea, radioLevel, unlocked);
            drawPassExchangesSection(g, exchangeArea, unlocked);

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

    private void stepClock() {
        long now = System.nanoTime();
        float dt = Math.max(0.001F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        elapsedSec += dt;
    }

    private void drawHeader(int radioLevel) {
        boolean playing = state.details().getBoolean("RadioPlaying");
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.RADIO, CONTENT_X, PANEL_Y + 22, 18, ACCENT);
        float titleW = boldText(c, WorkshopCanvas.tr("g2.radio.screen_title_upper"), CONTENT_X + 27, PANEL_Y + 23, 1.24F, TEXT);
        drawLevelPill(c, CONTENT_X + 27 + (int) Math.ceil(titleW) + 16, PANEL_Y + 20, radioLevel, true, playing, elapsedSec);
        drawBalance(c, CONTENT_RIGHT, PANEL_Y, state.roubles());
    }

    private void drawReceiverBar(GuiGraphics g, Rect bar) {
        boolean playing = state.details().getBoolean("RadioPlaying");
        boolean interlude = state.details().getBoolean("RadioInterlude");
        String trackKey = state.details().getString("RadioTrackKey");
        int unlockedTracks = state.details().getInt("RadioUnlockedCount");
        int totalTracks = Math.max(1, state.details().getInt("RadioTotalTracks"));
        int loadable = state.details().getInt("RadioLoadableCassettes");

        // Borderless tonal strip with a thin active indicator bar on the left edge.
        c.box(bar, ROW_FILL, 0, 4);
        c.box(new Rect(bar.x(), bar.y() + 8, 2, bar.height() - 16), playing ? ACCENT : DIM, 0, 1);

        int x = bar.x() + 14;
        if (playing) {
            drawEqualizer(c, x, bar.y() + 15, elapsedSec);
        } else {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, x, bar.y() + 14, 12, DIM);
        }

        int cursorRight = bar.right() - 8;
        int btnH = 26;
        int btnY = bar.y() + 7;

        int powerW = 96;
        Rect powerBtn = new Rect(cursorRight - powerW, btnY, powerW, btnH);
        c.button(powerBtn, WorkshopCanvas.tr(playing ? "g2.radio.action_stop" : "g2.radio.action_start"),
                !waiting, () -> request("radio_toggle", ""));
        cursorRight = powerBtn.x() - 6;

        int skipW = 116;
        Rect skipBtn = new Rect(cursorRight - skipW, btnY, skipW, btnH);
        c.button(skipBtn, WorkshopCanvas.tr("g2.radio.action_next"),
                playing && !waiting, () -> request("radio_next", ""));
        cursorRight = skipBtn.x() - 8;

        if (loadable > 0) {
            String loadLabel = WorkshopCanvas.tr("g2.radio.load_cassette_btn", loadable);
            int loadW = Math.max(120, (int) Math.ceil(c.measure(loadLabel, 0.86F)) + 24);
            Rect loadBtn = new Rect(cursorRight - loadW, btnY, loadW, btnH);
            grainPrimaryButton(c, g, loadBtn, loadLabel, !waiting, () -> request("radio_load_cassette", ""));
            cursorRight = loadBtn.x() - 10;
        }

        String tracksText = WorkshopCanvas.tr("g2.radio.tracks_count", unlockedTracks, totalTracks);
        c.right(tracksText, cursorRight, bar.y() + 14, 0.84F,
                unlockedTracks >= totalTracks ? DONE_GREEN : MUTED);
        cursorRight -= (int) Math.ceil(c.measure(tracksText, 0.84F)) + 16;

        String airStatus;
        int airColor;
        if (!playing) {
            airStatus = WorkshopCanvas.tr("g2.radio.off");
            airColor = MUTED;
        } else if (!trackKey.isBlank()) {
            airStatus = WorkshopCanvas.tr("g2.radio.on_air_track", WorkshopCanvas.tr(trackKey));
            airColor = ACCENT_BRIGHT;
        } else if (interlude) {
            airStatus = WorkshopCanvas.tr("g2.radio.on_air_interlude");
            airColor = MUTED;
        } else {
            airStatus = WorkshopCanvas.tr("g2.radio.playing");
            airColor = ACCENT_BRIGHT;
        }
        int statusX = x + 18;
        boldTextFit(c, airStatus, statusX, bar.y() + 13, 0.94F, Math.max(80, cursorRight - statusX), airColor);
    }

    private void drawForecastBar(Rect bar, int radioLevel) {
        boolean unlocked = radioLevel >= RadioForecast.REQUIRED_RADIO_LEVEL
                && state.details().getBoolean(RadioForecast.KEY_UNLOCKED);
        boolean blowoutAvail = state.details().getBoolean(RadioForecast.KEY_BLOWOUT_AVAIL);
        int minMin = state.details().getInt(RadioForecast.KEY_BLOWOUT_MIN);
        int maxMin = state.details().getInt(RadioForecast.KEY_BLOWOUT_MAX);
        boolean surgeNext = state.details().getBoolean(RadioForecast.KEY_SURGE_NEXT);

        int stripeColor;
        int labelColor;
        String labelText = WorkshopCanvas.tr("g2.radio.forecast_title");
        String detailText;

        if (!unlocked) {
            stripeColor = DIM;
            labelColor = MUTED;
            detailText = WorkshopCanvas.tr("g2.radio.forecast_locked", HideoutProgression.roman(RadioForecast.REQUIRED_RADIO_LEVEL));
        } else if (blowoutAvail && surgeNext) {
            stripeColor = DONE_GREEN;
            labelColor = TEXT;
            detailText = WorkshopCanvas.tr("g2.radio.forecast_blowout_window", minMin, maxMin)
                    + " · " + WorkshopCanvas.tr("g2.radio.forecast_surge_next");
        } else if (surgeNext) {
            stripeColor = DONE_GREEN;
            labelColor = DONE_GREEN;
            detailText = WorkshopCanvas.tr("g2.radio.forecast_surge_next");
        } else if (blowoutAvail) {
            stripeColor = minMin <= 5 ? ERROR : ACCENT;
            labelColor = minMin <= 5 ? ERROR : ACCENT_BRIGHT;
            detailText = WorkshopCanvas.tr("g2.radio.forecast_blowout_window", minMin, maxMin);
        } else {
            stripeColor = DONE_GREEN;
            labelColor = MUTED;
            detailText = WorkshopCanvas.tr("g2.radio.forecast_calm");
        }

        c.box(bar, ROW_FILL, 0, 4);
        c.box(new Rect(bar.x(), bar.y() + 7, 2, bar.height() - 14), stripeColor, 0, 1);

        int x = bar.x() + 14;
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, x, bar.y() + 11, 12, stripeColor);
        float labelW = boldText(c, labelText, x + 18, bar.y() + 10, 0.86F, MUTED);
        int textX = x + 18 + (int) Math.ceil(labelW) + 14;
        int maxW = Math.max(80, bar.right() - 14 - textX);
        boldTextFit(c, detailText, textX, bar.y() + 10, 0.88F, maxW, labelColor);
    }

    private void drawTier2RouteSection(GuiGraphics g, Rect area, int radioLevel, boolean unlocked) {
        boolean radioReady = radioLevel >= HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL;
        boolean confirming = confirmation.equals("route:tier2");

        // Unobstructed floating North Trail Map preview left + title, price & description right.
        Rect iconHit = new Rect(area.x(), area.y(), 68, 68);
        ItemStack passStack = resolveStack(HideoutProgression.TIER2_PASS_ITEM_ID);
        if (!passStack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, passStack, iconHit.centerX(), iconHit.centerY(), 64, 64, 0.94F);
            if (c.over(iconHit)) hover = passStack;
        }

        int tx = area.x() + 78;
        int tr = area.right();
        var stageDef = HideoutProgression.TIER2_ROUTE_STAGE;
        if (!unlocked) {
            boolean affordable = state.roubles() >= stageDef.roubles();
            String priceText = money(stageDef.roubles());
            float priceW = boldRight(c, priceText, tr, area.y() + 2, 1.12F, affordable ? ACCENT : ERROR);
            boldTextFit(c, WorkshopCanvas.tr("g2.routes.tier2_title"), tx, area.y() + 1, 1.20F,
                    (int) Math.floor(tr - tx - priceW - 10), TEXT);
        } else {
            String okLabel = WorkshopCanvas.tr("g2.routes.status_unlocked");
            float okW = c.measure(okLabel, 0.86F);
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, tr - okW - 15, area.y() + 4, 11, DONE_GREEN);
            c.right(okLabel, tr, area.y() + 4, 0.86F, DONE_GREEN);
            boldTextFit(c, WorkshopCanvas.tr("g2.routes.tier2_title"), tx, area.y() + 1, 1.20F,
                    (int) Math.floor(tr - tx - okW - 24), TEXT);
        }

        String descKey = unlocked ? "g2.routes.tier2_unlocked_desc" : "g2.routes.tier2_locked_desc";
        int linesShown = drawWrapped(c, WorkshopCanvas.tr(descKey), tx, area.y() + 24, 0.84F, tr - tx, 14, 3, MUTED);

        int bodyY = Math.max(iconHit.bottom() + 16, area.y() + 24 + linesShown * 14 + 16);
        if (unlocked) {
            int passCount = state.details().getInt("Tier2PassCount");
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, area.x(), bodyY, 13, DONE_GREEN);
            c.textFit(WorkshopCanvas.tr("g2.routes.unlocked_banner"), area.x() + 20, bodyY, 0.96F, area.width() - 20, DONE_GREEN);
            c.textFit(WorkshopCanvas.tr("g2.routes.passes_in_bag", passCount), area.x(), bodyY + 30, 0.96F,
                    area.width(), passCount > 0 ? ACCENT_BRIGHT : ERROR);
            drawWrapped(c, WorkshopCanvas.tr("g2.routes.pass_hint"), area.x(), bodyY + 58, 0.84F, area.width(), 15, 4, MUTED);
            return;
        }

        // Quiet inline prerequisite line (no extra wrapper box).
        PdaGlyphs.draw(c.ui, radioReady ? PdaGlyphs.Icon.CHECK : PdaGlyphs.Icon.SIGNAL,
                area.x(), bodyY, 12, radioReady ? DONE_GREEN : ERROR);
        c.textFit(WorkshopCanvas.tr("g2.routes.requires_radio_level",
                        HideoutProgression.roman(HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL)),
                area.x() + 18, bodyY, 0.88F, area.width() - 18, radioReady ? DONE_GREEN : ERROR);

        int gridY = bodyY + 26;
        int cellW = (area.width() - 10) / 2;
        int cellH = 48;
        int depositableTotal = 0;
        boolean allItemsDone = true;

        for (int i = 0; i < stageDef.items().size(); i++) {
            var req = stageDef.items().get(i);
            int col = i % 2;
            int row = i / 2;
            Rect cell = new Rect(area.x() + col * (cellW + 10), gridY + row * (cellH + 8), cellW, cellH);
            int have = contributed(state, HideoutProgression.TIER2_ROUTE_STATION, 1, req.itemId());
            int inBag = backpackCount(state, req.itemId());
            int needMore = Math.max(0, req.count() - have);
            if (needMore > 0) allItemsDone = false;
            int canAdd = Math.min(needMore, inBag);
            depositableTotal += canAdd;

            ItemStack hoveredStack = drawContributionRow(c, g, cell, req.itemId(), have, req.count(), canAdd,
                    waiting, () -> request("contribute_t2", req.itemId()));
            if (!hoveredStack.isEmpty()) hover = hoveredStack;
        }

        int btnY = area.bottom() - 38;
        int btnH = 38;
        boolean affordable = state.roubles() >= stageDef.roubles();
        boolean canUnlock = radioReady && allItemsDone && affordable && !waiting;
        if (confirming) {
            int cancelW = 124;
            c.button(new Rect(area.x(), btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(area.x() + cancelW + 10, btnY, area.width() - cancelW - 10, btnH),
                    WorkshopCanvas.tr("g2.routes.confirm_unlock", money(stageDef.roubles())),
                    canUnlock, () -> request("unlock_t2", ""));
        } else if (!allItemsDone) {
            int depW = (area.width() - 10) / 2;
            boolean canDep = depositableTotal > 0 && !waiting;
            grainPrimaryButton(c, g, new Rect(area.x(), btnY, depW, btnH),
                    canDep ? WorkshopCanvas.tr("g2.hideout.deposit_all", depositableTotal)
                            : WorkshopCanvas.tr("g2.hideout.deposit_none"),
                    canDep, () -> request("contribute_t2", ""));
            c.button(new Rect(area.x() + depW + 10, btnY, area.width() - depW - 10, btnH),
                    WorkshopCanvas.tr("g2.routes.unlock_btn"), false, () -> { });
        } else {
            String label = !radioReady
                    ? WorkshopCanvas.tr("g2.routes.requires_radio_short", HideoutProgression.roman(HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL))
                    : !affordable
                    ? WorkshopCanvas.tr("g2.hideout.not_enough", money(stageDef.roubles() - state.roubles()))
                    : WorkshopCanvas.tr("g2.routes.unlock_btn");
            grainPrimaryButton(c, g, new Rect(area.x(), btnY, area.width(), btnH), label, canUnlock,
                    () -> confirmation = "route:tier2");
        }
    }

    private void drawPassExchangesSection(GuiGraphics g, Rect area, boolean unlocked) {
        boldTextFit(c, WorkshopCanvas.tr("g2.routes.exchange_header"), area.x(), area.y() + 1, 1.12F, area.width(), TEXT);
        c.textFit(WorkshopCanvas.tr("g2.routes.exchange_sub"), area.x(), area.y() + 23, 0.84F, area.width(), MUTED);

        int listTop = area.y() + 48;
        int gap = 12;
        List<HideoutProgression.PassExchangeRecipe> recipes = HideoutProgression.PASS_EXCHANGES;
        int cardH = (area.bottom() - listTop - gap * (recipes.size() - 1)) / Math.max(1, recipes.size());

        for (int i = 0; i < recipes.size(); i++) {
            var recipe = recipes.get(i);
            Rect rc = new Rect(area.x(), listTop + i * (cardH + gap), area.width(), cardH);
            drawPassExchangeCard(g, rc, recipe, unlocked);
        }
    }

    private void drawPassExchangeCard(GuiGraphics g, Rect card, HideoutProgression.PassExchangeRecipe recipe, boolean unlocked) {
        boolean allMats = true;
        for (var req : recipe.items()) {
            if (backpackCount(state, req.itemId()) < req.count()) {
                allMats = false;
                break;
            }
        }
        boolean canExchange = unlocked && allMats && !waiting;
        boolean confirming = confirmation.equals("pass:" + recipe.id());
        boolean hovered = c.over(card);

        int fill = confirming ? CARD_FILL_CONFIRM : (hovered && canExchange ? CARD_FILL_HOVER : CARD_FILL);
        int border = confirming ? ACCENT : (canExchange ? ACCENT_SOFT : QUIET_BORDER);
        c.box(card, fill, border, 5);

        int pad = 12;
        int btnW = confirming ? 156 : 114;
        int btnH = 26;
        boldTextFit(c, WorkshopCanvas.tr("g2.routes.exchange_" + recipe.id()),
                card.x() + pad, card.y() + 11, 0.96F, card.width() - pad * 2 - btnW - 10, TEXT);

        Rect btn = new Rect(card.right() - pad - btnW, card.y() + 7, btnW, btnH);
        if (confirming) {
            int cw = 58;
            c.button(new Rect(btn.x(), btn.y(), cw, btnH), WorkshopCanvas.tr("g2.common.cancel_short"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(btn.x() + cw + 4, btn.y(), btnW - cw - 4, btnH),
                    WorkshopCanvas.tr("g2.common.confirm"), canExchange, () -> request("exchange_t2_pass", recipe.id()));
        } else {
            String btnLabel = !unlocked
                    ? WorkshopCanvas.tr("g2.routes.locked_short")
                    : WorkshopCanvas.tr("g2.routes.exchange_btn");
            grainPrimaryButton(c, g, btn, btnLabel, canExchange, () -> confirmation = "pass:" + recipe.id());
        }

        // Flat inline ingredients inside the packet card (zero nested boxes).
        int matY = card.y() + 44;
        int matH = card.bottom() - matY - 10;
        int count = Math.max(1, recipe.items().size());
        int matGap = 8;
        int matW = (card.width() - pad * 2 - matGap * (count - 1)) / count;
        for (int i = 0; i < recipe.items().size(); i++) {
            var req = recipe.items().get(i);
            Rect cell = new Rect(card.x() + pad + i * (matW + matGap), matY, matW, matH);
            int have = backpackCount(state, req.itemId());
            ItemStack h = drawIngredientCell(c, g, cell, req.itemId(), have, req.count());
            if (!h.isEmpty()) hover = h;
        }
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
