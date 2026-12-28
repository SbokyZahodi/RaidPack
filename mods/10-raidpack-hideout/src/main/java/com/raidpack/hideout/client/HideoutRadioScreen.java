package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.UiAnim;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutRadio;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.RadioForecast;
import com.raidpack.hideout.RadioSchedule;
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
 * Dedicated Radio Station screen pairing live broadcast & full tracklist
 * controls (unlocked tracks clickable, locked tracks dimmed in gray) on the
 * left with flat, wrapper-free sector reconnaissance on the right.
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

    private static final int LOCKED_ROW_FILL = 0x2608090B;
    private static final int LOCKED_ICON_COLOR = 0xFF565B63;
    private static final int LOCKED_TEXT_COLOR = 0xFF6B7078;
    private static final int LOCKED_TIME_COLOR = 0xFF4F545B;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", feedback = "";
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
            confirmation = "";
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

            int radioLevel = stationLevel(state, "radio");
            boolean t2Unlocked = state.details().getBoolean(HideoutProgression.TIER2_UNLOCKED_KEY);
            drawHeader(radioLevel, t2Unlocked);

            Rect receiverBar = new Rect(CONTENT_X, PANEL_Y + 66, CONTENT_W, 40);
            drawReceiverBar(g, receiverBar);

            Rect forecastBar = new Rect(CONTENT_X, receiverBar.bottom() + 8, CONTENT_W, 34);
            drawForecastBar(forecastBar, radioLevel);

            int bodyTop = forecastBar.bottom() + 20;
            int bodyBottom = PANEL_BOTTOM - 52;
            int bodyH = bodyBottom - bodyTop;
            int colGap = 36;
            int colW = (CONTENT_W - colGap) / 2;
            Rect tracksArea = new Rect(CONTENT_X, bodyTop, colW, bodyH);
            Rect reconArea = new Rect(CONTENT_X + colW + colGap, bodyTop, CONTENT_W - colW - colGap, bodyH);

            drawTracksSection(tracksArea);
            drawReconSection(g, reconArea, radioLevel, t2Unlocked);

            drawFooter(c, CONTENT_X, CONTENT_RIGHT, PANEL_BOTTOM, feedback, false,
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

    private void stepClock() {
        long now = System.nanoTime();
        float dt = Math.max(0.001F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        elapsedSec += dt;
    }

    /** Vertically centers glyph cap-height inside {@code rect} for WorkshopCanvas scale. */
    private static float centerTextY(Rect rect, float size) {
        return rect.y() + rect.height() * 0.5F - 5.125F * size;
    }

    private void drawHeader(int radioLevel, boolean t2Unlocked) {
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.RADIO, CONTENT_X, PANEL_Y + 20, 18, ACCENT);
        float titleW = boldText(c, WorkshopCanvas.tr("g2.radio.screen_title_upper"), CONTENT_X + 27, PANEL_Y + 23, 1.24F, TEXT);
        drawLevelPill(c, CONTENT_X + 27 + (int) Math.ceil(titleW) + 16, PANEL_Y + 20, radioLevel, false, false, 0.0F);
        drawCloseButton(c, CONTENT_RIGHT, PANEL_Y + 18, this::onClose);
        if (!t2Unlocked) {
            drawBalance(c, CONTENT_RIGHT - 38, PANEL_Y, state.roubles());
        }
    }

    private void drawReceiverBar(GuiGraphics g, Rect bar) {
        boolean playing = state.details().getBoolean("RadioPlaying");
        boolean interlude = state.details().getBoolean("RadioInterlude");
        String trackKey = state.details().getString("RadioTrackKey");
        int loadable = state.details().getInt("RadioLoadableCassettes");

        c.box(bar, ROW_FILL, 0, 4);

        int x = bar.x() + 14;
        if (playing) {
            drawEqualizer(c, x, bar.y() + 14.5F, elapsedSec);
        } else {
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, x, bar.y() + 13.5F, 12, DIM);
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
            cursorRight = loadBtn.x() - 12;
        }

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
        boldTextFit(c, airStatus, statusX, centerTextY(bar, 0.94F), 0.94F,
                Math.max(80, cursorRight - statusX), airColor);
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

        int x = bar.x() + 14;
        // SIGNAL bars span y=2..14 in the 16px glyph box (1.5..10.5 at size 12):
        // y + 10.5 aligns top/baseline dead-center with the label and detail text.
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, x, bar.y() + 10.5F, 12, stripeColor);
        float labelW = boldText(c, labelText, x + 18, centerTextY(bar, 0.86F), 0.86F, MUTED);
        int textX = x + 18 + (int) Math.ceil(labelW) + 14;
        int maxW = Math.max(80, bar.right() - 14 - textX);
        boldTextFit(c, detailText, textX, centerTextY(bar, 0.88F), 0.88F, maxW, labelColor);
    }

    private void drawTracksSection(Rect area) {
        int rawMask = state.details().contains("RadioUnlockedMask")
                ? state.details().getInt("RadioUnlockedMask")
                : RadioSchedule.DEFAULT_UNLOCKED_MASK;
        int unlockedMask = RadioSchedule.sanitizeMask(rawMask | RadioSchedule.DEFAULT_UNLOCKED_MASK);
        int bagCassettesMask = state.details().getInt("RadioBagCassettesMask");
        boolean playing = state.details().getBoolean("RadioPlaying");
        int currentTrack = state.details().contains("RadioCurrentTrack")
                ? state.details().getInt("RadioCurrentTrack")
                : -1;
        int totalTracks = RadioSchedule.TRACK_COUNT;
        int unlockedCount = Integer.bitCount(unlockedMask);

        String countLabel = unlockedCount + " / " + totalTracks;
        float countW = c.measure(countLabel, 0.88F);
        c.right(countLabel, area.right(), area.y() + 1.0F, 0.88F,
                unlockedCount >= totalTracks ? DONE_GREEN : MUTED);
        boldTextFit(c, WorkshopCanvas.tr("g2.radio.playlist_header"), area.x(), area.y(), 1.00F,
                area.width() - (int) Math.ceil(countW) - 12, TEXT);

        // Unlocked tracks listed first, locked tracks below in muted gray.
        int[] order = new int[totalTracks];
        int cursor = 0;
        for (int i = 0; i < totalTracks; i++) {
            if ((unlockedMask & (1 << i)) != 0) order[cursor++] = i;
        }
        for (int i = 0; i < totalTracks; i++) {
            if ((unlockedMask & (1 << i)) == 0) order[cursor++] = i;
        }

        int listTop = area.y() + 26;
        int rowGap = 4;
        int rowH = (area.bottom() - listTop - rowGap * (totalTracks - 1)) / totalTracks;

        for (int pos = 0; pos < totalTracks; pos++) {
            int trackIdx = order[pos];
            boolean trackUnlocked = (unlockedMask & (1 << trackIdx)) != 0;
            boolean isCurrent = playing && currentTrack == trackIdx;
            boolean hasCassette = !trackUnlocked && (bagCassettesMask & (1 << trackIdx)) != 0;
            Rect row = new Rect(area.x(), listTop + pos * (rowH + rowGap), area.width(), rowH);
            drawTrackRow(row, pos + 1, trackIdx, trackUnlocked, isCurrent, hasCassette);
        }
    }

    private void drawTrackRow(Rect row, int displayNumber, int trackIdx,
                              boolean trackUnlocked, boolean isCurrent, boolean hasCassette) {
        String title = WorkshopCanvas.tr(HideoutRadio.TRACK_TITLES.get(trackIdx));
        String duration = formatDuration(RadioSchedule.TRACK_DURATION_TICKS[trackIdx]);
        float eqY = row.y() + (row.height() - 10.0F) * 0.5F;
        float lockY = row.y() + (row.height() - 11.0F) * 0.5F;

        if (isCurrent) {
            c.box(row, FieldInventoryTheme.SELECTED, ACCENT, 4);
            drawEqualizer(c, row.x() + 12, eqY, elapsedSec);
            float durW = c.measure(duration, 0.80F);
            c.right(duration, row.right() - 12, centerTextY(row, 0.80F), 0.80F, ACCENT);
            boldTextFit(c, title, row.x() + 34, centerTextY(row, 0.86F), 0.86F,
                    row.width() - 34 - 22 - (int) Math.ceil(durW), ACCENT_BRIGHT);
            return;
        }

        if (trackUnlocked) {
            float hov = c.hover(row, !waiting);
            int fill = UiAnim.lerpArgb(ROW_FILL, 0x6A1E1A12, hov);
            int border = hov > 0.01F ? UiAnim.scaleAlpha(ACCENT_SOFT, hov) : 0;
            c.box(row, fill, border, 4);

            if (hov > 0.25F) {
                PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.SIGNAL, row.x() + 12, lockY, 11, ACCENT);
            } else {
                String num = displayNumber < 10 ? "0" + displayNumber : Integer.toString(displayNumber);
                c.text(num, row.x() + 12, centerTextY(row, 0.78F), 0.78F, MUTED);
            }

            float durW = c.measure(duration, 0.80F);
            c.right(duration, row.right() - 12, centerTextY(row, 0.80F), 0.80F, hov > 0.25F ? TEXT : MUTED);
            c.textFit(title, row.x() + 34, centerTextY(row, 0.86F), 0.86F,
                    row.width() - 34 - 22 - (int) Math.ceil(durW), hov > 0.25F ? ACCENT_BRIGHT : TEXT);
            if (!waiting) {
                int target = trackIdx;
                c.hit(row, () -> request("radio_play_track", Integer.toString(target)));
            }
            return;
        }

        if (hasCassette) {
            float hov = c.hover(row, !waiting);
            int fill = UiAnim.lerpArgb(0x422B2012, 0x66402F17, hov);
            int border = UiAnim.lerpArgb(ACCENT_SOFT, ACCENT, hov);
            c.box(row, fill, border, 4);
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.LOCK, row.x() + 12, lockY, 10, ACCENT);

            String loadTag = WorkshopCanvas.tr("g2.radio.track_load_short");
            float tagW = c.measure(loadTag, 0.80F);
            c.right(loadTag, row.right() - 12, centerTextY(row, 0.80F), 0.80F, ACCENT_BRIGHT);
            c.textFit(title, row.x() + 34, centerTextY(row, 0.84F), 0.84F,
                    row.width() - 34 - 22 - (int) Math.ceil(tagW), TEXT);
            if (!waiting) {
                int target = trackIdx;
                c.hit(row, () -> request("radio_load_cassette", Integer.toString(target)));
            }
            return;
        }

        c.box(row, LOCKED_ROW_FILL, 0, 4);
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.LOCK, row.x() + 12, lockY, 10, LOCKED_ICON_COLOR);
        float durW = c.measure(duration, 0.78F);
        c.right(duration, row.right() - 12, centerTextY(row, 0.78F), 0.78F, LOCKED_TIME_COLOR);
        c.textFit(title, row.x() + 34, centerTextY(row, 0.84F), 0.84F,
                row.width() - 34 - 22 - (int) Math.ceil(durW), LOCKED_TEXT_COLOR);
    }

    private void drawReconSection(GuiGraphics g, Rect area, int radioLevel, boolean t2Unlocked) {
        boldTextFit(c, WorkshopCanvas.tr("g2.routes.section_header"), area.x(), area.y(), 1.00F, area.width(), TEXT);

        int top = area.y() + 26;
        if (t2Unlocked) {
            Rect row = new Rect(area.x(), top, area.width(), 64);
            c.box(row, ROW_FILL, 0, 4);

            int padX = 14;
            int tx = row.x() + padX;
            int tr = row.right() - padX;
            int titleY = row.y() + 13;

            String okLabel = WorkshopCanvas.tr("g2.routes.status_unlocked");
            float okW = c.measure(okLabel, 0.84F);
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, tr - okW - 15, titleY + 0.5F, 10, DONE_GREEN);
            c.right(okLabel, tr, titleY + 1.0F, 0.84F, DONE_GREEN);

            float tierW = boldText(c, "T2", tx, titleY + 1.0F, 0.90F, DONE_GREEN);
            int nameX = tx + (int) Math.ceil(tierW) + 10;
            boldTextFit(c, WorkshopCanvas.tr("pda.raidpack.raid.tier.middle.name"), nameX, titleY, 1.02F,
                    (int) Math.floor(tr - nameX - okW - 24), TEXT);

            c.textFit(WorkshopCanvas.tr("g2.routes.tier2_unlocked_desc"),
                    tx, row.y() + 38, 0.82F, tr - tx, MUTED);
            return;
        }

        // Flat, wrapper-free reconnaissance block directly on the main shell.
        boolean radioReady = radioLevel >= HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL;
        boolean confirming = confirmation.equals("route:tier2");
        var stageDef = HideoutProgression.TIER2_ROUTE_STAGE;

        int x = area.x();
        int r = area.right();
        boolean affordable = state.roubles() >= stageDef.roubles();
        String priceText = money(stageDef.roubles());
        float priceW = boldRight(c, priceText, r, top + 1, 1.06F, affordable ? ACCENT : ERROR);

        float tierW = boldText(c, "T2", x, top + 2, 0.92F, radioReady ? ACCENT : MUTED);
        int nameX = x + (int) Math.ceil(tierW) + 10;
        boldTextFit(c, WorkshopCanvas.tr("pda.raidpack.raid.tier.middle.name"), nameX, top, 1.10F,
                (int) Math.floor(r - nameX - priceW - 12), TEXT);

        int linesShown = drawWrapped(c, WorkshopCanvas.tr("g2.routes.tier2_locked_desc"),
                x, top + 25, 0.82F, area.width(), 14, 3, MUTED);

        int reqY = top + 25 + linesShown * 14 + 14;
        PdaGlyphs.draw(c.ui, radioReady ? PdaGlyphs.Icon.CHECK : PdaGlyphs.Icon.SIGNAL,
                x, reqY - 1.0F, 11, radioReady ? DONE_GREEN : ERROR);
        c.textFit(WorkshopCanvas.tr("g2.routes.requires_radio_level",
                        HideoutProgression.roman(HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL)),
                x + 17, reqY, 0.86F, area.width() - 17, radioReady ? DONE_GREEN : ERROR);

        int gridY = reqY + 26;
        int gapX = 8;
        int gapY = 8;
        int cellW = (area.width() - gapX) / 2;
        int cellH = 52;
        int depositableTotal = 0;
        boolean allItemsDone = true;

        for (int i = 0; i < stageDef.items().size(); i++) {
            var req = stageDef.items().get(i);
            int col = i % 2;
            int row = i / 2;
            Rect cell = new Rect(x + col * (cellW + gapX), gridY + row * (cellH + gapY), cellW, cellH);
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

        int btnY = gridY + cellH * 2 + gapY + 18;
        int btnH = 38;
        boolean canUnlock = radioReady && allItemsDone && affordable && !waiting;
        if (confirming) {
            int cancelW = 128;
            c.button(new Rect(x, btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(x + cancelW + 10, btnY, area.width() - cancelW - 10, btnH),
                    WorkshopCanvas.tr("g2.routes.confirm_unlock", money(stageDef.roubles())),
                    canUnlock, () -> request("unlock_t2", ""));
        } else if (!allItemsDone) {
            int depW = (area.width() - 10) / 2;
            boolean canDep = depositableTotal > 0 && !waiting;
            grainPrimaryButton(c, g, new Rect(x, btnY, depW, btnH),
                    canDep ? WorkshopCanvas.tr("g2.hideout.deposit_all", depositableTotal)
                            : WorkshopCanvas.tr("g2.hideout.deposit_none"),
                    canDep, () -> request("contribute_t2", ""));
            c.button(new Rect(x + depW + 10, btnY, area.width() - depW - 10, btnH),
                    WorkshopCanvas.tr("g2.routes.unlock_btn"), false, () -> { });
        } else {
            String label = !radioReady
                    ? WorkshopCanvas.tr("g2.routes.unlock_btn")
                    : !affordable
                    ? WorkshopCanvas.tr("g2.hideout.not_enough", money(stageDef.roubles() - state.roubles()))
                    : WorkshopCanvas.tr("g2.routes.unlock_btn");
            grainPrimaryButton(c, g, new Rect(x, btnY, area.width(), btnH), label, canUnlock,
                    () -> confirmation = "route:tier2");
        }
    }

    private static String formatDuration(long ticks) {
        long totalSec = Math.max(0L, ticks / 20L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return min + ":" + (sec < 10L ? "0" + sec : Long.toString(sec));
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
