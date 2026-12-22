package com.raidpack.client;

import com.raidpack.network.SyncMapMarkersPacket.Marker;
import com.raidpack.simulation.api.Faction;
import net.minecraft.client.resources.language.I18n;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** Projects the raid reports and places their cards around the existing map UI. */
final class PdaEventMap {
    private static final int AMBER = 0xFFE2C283, RUST = 0xFFE9967D, VIOLET = 0xFFCBBDE1;
    private static final int PANEL = 0xF2111815, PANEL_HOVER = 0xF518221D;
    private static final int TEXT = 0xFFF0EEE6, MUTED = 0xFFB8AD92;
    private static final float POINT_RADIUS = 10, CARD_HEIGHT = 30, INSET = 7;
    private static final float TITLE_SIZE = 8.5f, SUBTITLE_SIZE = 7.5f, RADIO_BODY_SIZE = 8f;
    private static final int RADIO_WIDTH = 228;
    private static final Bounds CARD_AREA = new Bounds(PdaMapView.LEFT + 12, PdaMapView.TOP + 42,
            PdaMapView.RIGHT - 12, PdaMapView.BOTTOM - 44);

    record Bounds(float left, float top, float right, float bottom) {
        static Bounds sized(float left, float top, float width, float height) {
            return new Bounds(left, top, left + width, top + height);
        }

        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }

        boolean overlaps(Bounds other) {
            return left < other.right && right > other.left && top < other.bottom && bottom > other.top;
        }
    }

    private enum Style {
        AIRDROP(PdaGlyphs.Icon.PARACHUTE, AMBER, "g1.pda_event.airdrop"),
        ASSIST(PdaGlyphs.Icon.WAVEFORM, AMBER, "g1.pda_event.assist"),
        RIFT(PdaGlyphs.Icon.RIFT, VIOLET, "g1.pda_event.rift"),
        UNSTABLE(PdaGlyphs.Icon.RADIATION, AMBER, "g1.pda_event.unstable"),
        HOTZONE(PdaGlyphs.Icon.PERIMETER, RUST, "g1.pda_event.hotzone"),
        HOTZONE_STASH(PdaGlyphs.Icon.CRATE, AMBER, "g1.pda_event.hotzone_stash"),
        ROAMER(PdaGlyphs.Icon.WAVEFORM, AMBER, "g1.pda_event.roamer"),
        LUCKY(PdaGlyphs.Icon.WAVEFORM, AMBER, "g1.pda_event.lucky"),
        RUNNER(PdaGlyphs.Icon.WAVEFORM, AMBER, "g1.pda_event.runner"),
        BOSS(PdaGlyphs.Icon.HAZARD, RUST, "g1.pda_event.boss"),
        CONVOY(PdaGlyphs.Icon.EAGLE, AMBER, "g1.pda_event.convoy"),
        SCIENTISTS(PdaGlyphs.Icon.ATOM, AMBER, "g1.pda_event.scientists");

        final PdaGlyphs.Icon icon;
        final int color;
        final String fallback;

        Style(PdaGlyphs.Icon icon, int color, String fallback) {
            this.icon = icon;
            this.color = color;
            this.fallback = fallback;
        }

        static Style of(String kind) {
            return switch (kind) {
                case "airdrop" -> AIRDROP;
                case "assist" -> ASSIST;
                case "rift" -> RIFT;
                case "unstable" -> UNSTABLE;
                case "hotzone" -> HOTZONE;
                case "hotzone_stash" -> HOTZONE_STASH;
                case "roamer" -> ROAMER;
                case "lucky" -> LUCKY;
                case "runner" -> RUNNER;
                case "boss" -> BOSS;
                case "convoy" -> CONVOY;
                case "scientists" -> SCIENTISTS;
                default -> null;
            };
        }
    }

    private record Report(Marker marker, Style style, float x, float y, float area) {
        boolean hasRadio() { return !marker.radioText().isBlank(); }
    }

    private record Card(Report report, Bounds bounds, String subtitle) {}

    private final List<Report> reports = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<Bounds> blocked = new ArrayList<>();
    private String openReport;
    private Bounds radioBounds;

    void beginFrame(Bounds assignments) {
        reports.clear();
        cards.clear();
        blocked.clear();
        radioBounds = null;
        if (assignments != null) blocked.add(assignments);
    }

    void reservePoint(float x, float y, float radius) {
        blocked.add(Bounds.sized(x - radius, y - radius, radius * 2, radius * 2));
    }

    boolean drawMark(GuiGraphics graphics, ExtendedGuiGraphics ui, Marker marker, float x, float y, double scale) {
        Style style = Style.of(marker.kind());
        if (style == null) return false;
        float area = (float) (marker.radius() * scale);
        float extent = Math.max(area, style == Style.RIFT ? 23 : POINT_RADIUS);
        if (x + extent < PdaMapView.LEFT || x - extent > PdaMapView.RIGHT
                || y + extent < PdaMapView.TOP || y - extent > PdaMapView.BOTTOM) return true;

        if ((style == Style.ASSIST || style == Style.RUNNER || style == Style.SCIENTISTS) && area > 0) {
            drawSearchArea(ui, x, y, area, style.color);
        } else if (style == Style.UNSTABLE && area > 0) {
            drawRadiation(ui, x, y, area, style.color);
        } else if (style == Style.HOTZONE && area > 0) {
            ui.setColor(withAlpha(style.color, 33));
            ui.fillCircle(x, y, area);
            ui.setColor(0xB4151812);
            ui.setStrokeWidth(2.6f);
            ui.strokeCircle(x, y, area);
            ui.setColor(style.color);
            ui.setStrokeWidth(1f);
            ui.strokeCircle(x, y, area);
        } else {
            drawPoint(graphics, ui, style, x, y);
            reservePoint(x, y, POINT_RADIUS + 3);
        }
        reports.add(new Report(marker, style, x, y, area));
        return true;
    }

    private static void drawSearchArea(ExtendedGuiGraphics ui, float x, float y, float radius, int color) {
        ui.setColor(withAlpha(color, 32));
        ui.fillCircle(x, y, radius);
        ui.setColor(withAlpha(color, 46));
        if (radius >= 14) {
            for (float offset = -.7f; offset <= -.15f; offset += .16f) {
                float start = y + offset * radius;
                PdaGlyphs.line(ui, x - .63f * radius, start + .38f * radius,
                        x - .25f * radius, start, .32f);
            }
        }
        int dashes = Mth.clamp(Math.round(radius * .46f), 7, 36);
        float step = 360f / dashes;
        ui.setColor(color);
        for (int i = 0; i < dashes; i++) {
            float start = i * step;
            PdaGlyphs.arc(ui, x, y, radius, start, start + step * .64f, .52f);
        }
    }

    private static void drawRadiation(ExtendedGuiGraphics ui, float x, float y, float radius, int color) {
        // Fill with overlapping low-opacity contours. No edge or point implies a precise case position.
        for (int i = 0; i < 9; i++) {
            float fraction = i / 9f;
            ui.setColor(withAlpha(color, 8 + i));
            ui.fillCircle(x - radius * .14f * fraction, y + radius * .1f * fraction,
                    radius * (1 - .073f * i));
            ui.fillCircle(x + radius * .26f, y - radius * .14f,
                    radius * (.66f - .046f * i));
        }
    }

    private static void drawPoint(GuiGraphics graphics, ExtendedGuiGraphics ui, Style style, float x, float y) {
        if (style == Style.RIFT) {
            ui.setColor(withAlpha(style.color, 149));
            PdaGlyphs.arc(ui, x, y, 23, 5, 65, .42f);
            PdaGlyphs.arc(ui, x, y, 23, 96, 182, .42f);
            PdaGlyphs.arc(ui, x, y, 23, 205, 308, .42f);
        }
        ui.setColor(PANEL);
        if (style == Style.BOSS) {
            ui.pose().pushPose();
            ui.pose().translate(x, y, 0);
            ui.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(45));
            ui.fillRoundRect(-6.5f, -6.5f, 6.5f, 6.5f, 1);
            ui.pose().popPose();
            PdaGlyphs.draw(ui, style.icon, x - 11, y - 11, 22, style.color);
            return;
        }
        ui.fillRoundRect(x - POINT_RADIUS, y - POINT_RADIUS, x + POINT_RADIUS, y + POINT_RADIUS, 3);
        ui.setColor(withAlpha(style.color, 210));
        ui.setStrokeWidth(.85f);
        ui.strokeRoundRect(x - POINT_RADIUS, y - POINT_RADIUS, x + POINT_RADIUS, y + POINT_RADIUS, 3);
        ui.setStrokeWidth(1f);
        int iconSize = style == Style.CONVOY ? 15 : 14;
        drawStyleIcon(graphics, ui, style, x - iconSize * 0.5f, y - iconSize * 0.5f, iconSize);
    }

    private static void drawStyleIcon(GuiGraphics graphics, ExtendedGuiGraphics ui,
                                      Style style, float x, float y, int size) {
        if (style == Style.CONVOY) {
            FactionHudGlyphs.drawMonochrome(graphics, Faction.MERCENARY, x, y, size, style.color);
            return;
        }
        PdaGlyphs.draw(ui, style.icon, x, y, size, style.color);
    }

    void drawCards(GuiGraphics graphics, ExtendedGuiGraphics ui, double mouseX, double mouseY,
                   boolean hoverAllowed) {
        Font font = Minecraft.getInstance().font;
        Card openCard = null;
        for (Report report : reports) {
            String title = MapMarkerClient.displayLabel(report.marker);
            String subtitle = Component.translatableWithFallback("pda.raidpack.map.event." + report.marker.kind(),
                    I18n.get(report.style.fallback)).getString();
            float titleW = scaledWidth(font, title, TITLE_SIZE);
            float subW = scaledWidth(font, subtitle, SUBTITLE_SIZE);
            float width = Math.min(238, Math.max(108, Math.max(titleW, subW)
                    + 34 + (report.hasRadio() ? 16 : 4)));
            Bounds bounds = placeCard(report, width);
            if (bounds == null) continue;
            blocked.add(bounds);
            Card card = new Card(report, bounds, subtitle);
            cards.add(card);
            if (report.marker.id().equals(openReport)) openCard = card;
        }
        for (Card card : cards) drawLeader(ui, card);
        for (Card card : cards) drawCard(graphics, ui, font, card, mouseX, mouseY, hoverAllowed);
        if (openCard != null) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 0.5f);
            try {
                drawRadio(graphics, ui, font, openCard);
            } finally {
                graphics.pose().popPose();
            }
        }
        if (reports.stream().noneMatch(report -> report.marker.id().equals(openReport))) openReport = null;
    }

    boolean blocksHover(double x, double y) {
        if (radioBounds != null && radioBounds.contains(x, y)) return true;
        for (Card card : cards) {
            if (card.bounds.contains(x, y)) return true;
            if (card.report.area <= 0 && Math.hypot(x - card.report.x, y - card.report.y) <= POINT_RADIUS + 3) {
                return true;
            }
        }
        return false;
    }

    private Bounds placeCard(Report report, float width) {
        float x = Mth.clamp(report.x, CARD_AREA.left, CARD_AREA.right);
        float y = Mth.clamp(report.y, CARD_AREA.top, CARD_AREA.bottom);
        float gap = Math.min(72, Math.max(22, report.area * .72f));
        float after = x + gap, before = x - gap - width;
        return firstFree(width, CARD_HEIGHT,
                before, y + 20, after, y + 20, before, y - 40, after, y - 40,
                x - width / 2, y + gap + INSET, x - width / 2, y - gap - CARD_HEIGHT - INSET,
                before, y - CARD_HEIGHT / 2, after, y - CARD_HEIGHT / 2);
    }

    private Bounds firstFree(float width, float height, float... positions) {
        if (width > CARD_AREA.right - CARD_AREA.left || height > CARD_AREA.bottom - CARD_AREA.top) return null;
        for (int i = 0; i < positions.length; i += 2) {
            float left = Mth.clamp(positions[i], CARD_AREA.left, CARD_AREA.right - width);
            float top = Mth.clamp(positions[i + 1], CARD_AREA.top, CARD_AREA.bottom - height);
            Bounds bounds = Bounds.sized(left, top, width, height);
            Bounds padded = new Bounds(left - 6, top - 6, bounds.right + 6, bounds.bottom + 6);
            if (blocked.stream().noneMatch(padded::overlaps)) return bounds;
        }
        return null;
    }

    private static void drawLeader(ExtendedGuiGraphics ui, Card card) {
        Report report = card.report;
        Bounds bounds = card.bounds;
        float endX = Mth.clamp(report.x, bounds.left + 8, bounds.right - 8);
        float endY = Mth.clamp(report.y, bounds.top + 8, bounds.bottom - 8);
        if (report.x <= bounds.left) endX = bounds.left;
        else if (report.x >= bounds.right) endX = bounds.right;
        else endY = report.y < bounds.top ? bounds.top : bounds.bottom;
        float dx = endX - report.x, dy = endY - report.y;
        float length = Mth.sqrt(dx * dx + dy * dy);
        float start = report.area > 0 ? report.area * (report.style == Style.UNSTABLE ? .75f : 1) : POINT_RADIUS + 2;
        if (length <= start + 2) return;
        float startX = report.x + dx / length * start;
        float startY = report.y + dy / length * start;
        ui.setColor(0xC7141812);
        PdaGlyphs.line(ui, startX, startY, endX, endY, 1.05f);
        ui.setColor(withAlpha(report.style.color, 210));
        PdaGlyphs.line(ui, startX, startY, endX, endY, .5f);
        ui.fillCircle(endX, endY, 1.5f);
    }

    private void drawCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font, Card card,
                          double mouseX, double mouseY, boolean hoverAllowed) {
        Bounds bounds = card.bounds;
        Report report = card.report;
        boolean expanded = report.marker.id().equals(openReport);
        boolean pointHover = hoverAllowed && report.area <= 0
                && Math.hypot(mouseX - report.x, mouseY - report.y) <= POINT_RADIUS + 3;
        boolean hovered = hoverAllowed && (bounds.contains(mouseX, mouseY) || pointHover);
        boolean interactiveHover = report.hasRadio() && hovered;
        drawPanel(ui, bounds, interactiveHover ? PANEL_HOVER : PANEL,
                withAlpha(report.style.color, interactiveHover || expanded ? 236 : 152));
        int iconSize = report.style == Style.CONVOY ? 15 : 14;
        drawStyleIcon(graphics, ui, report.style, bounds.left + INSET,
                bounds.top + (CARD_HEIGHT - iconSize) * 0.5f, iconSize);
        float x = bounds.left + 26, y = bounds.top + 6;
        float textWidth = bounds.right - x - (report.hasRadio() ? 19 : 7);
        drawScaled(graphics, font, fitScaled(font, MapMarkerClient.displayLabel(report.marker), textWidth, TITLE_SIZE),
                x, y, TEXT, TITLE_SIZE);
        drawScaled(graphics, font, fitScaled(font, card.subtitle, textWidth, SUBTITLE_SIZE),
                x, y + 10.5f, MUTED, SUBTITLE_SIZE);
        if (report.hasRadio()) {
            float arrowX = bounds.right - 10, arrowY = bounds.top + CARD_HEIGHT / 2;
            float direction = expanded ? -1 : 1;
            ui.setColor(interactiveHover || expanded ? TEXT : report.style.color);
            PdaGlyphs.line(ui, arrowX - 2.8f, arrowY - direction, arrowX, arrowY + 1.8f * direction, .5f);
            PdaGlyphs.line(ui, arrowX, arrowY + 1.8f * direction, arrowX + 2.8f, arrowY - direction, .5f);
        }
    }

    private void drawRadio(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font, Card card) {
        Marker marker = card.report.marker;
        int wrapWidth = Math.round((RADIO_WIDTH - 20) * (9f / RADIO_BODY_SIZE));
        List<FormattedCharSequence> lines = font.split(Component.literal(marker.radioText()), wrapWidth);
        int height = 30 + Math.round(lines.size() * 10.5f);
        Bounds anchor = card.bounds;
        Bounds bounds = firstFree(RADIO_WIDTH, height, anchor.left, anchor.top - height - 7,
                anchor.left, anchor.bottom + 7, anchor.right + 8, anchor.top,
                anchor.left - RADIO_WIDTH - 8, anchor.top,
                CARD_AREA.left, CARD_AREA.top, CARD_AREA.left, CARD_AREA.bottom - height);
        if (bounds == null) {
            float left = Mth.clamp(anchor.left, CARD_AREA.left, CARD_AREA.right - RADIO_WIDTH);
            float top = anchor.top - height - 7 >= CARD_AREA.top
                    ? anchor.top - height - 7
                    : Mth.clamp(anchor.bottom + 7, CARD_AREA.top, CARD_AREA.bottom - height);
            bounds = Bounds.sized(left, top, RADIO_WIDTH, height);
        }
        radioBounds = bounds;
        float x = bounds.left + 10, y = bounds.top + 8;
        drawPanel(ui, bounds, 0xF50E1512, withAlpha(card.report.style.color, 210));
        drawScaled(graphics, font, fitScaled(font, marker.speaker(), RADIO_WIDTH - 20, TITLE_SIZE),
                x, y, card.report.style.color, TITLE_SIZE);
        ui.setColor(0xFF29322D);
        ui.fillRoundRect(bounds.left + 8, bounds.top + 20, bounds.right - 8, bounds.top + 20.5f, .25f);
        y = bounds.top + 24.5f;
        for (FormattedCharSequence line : lines) {
            drawScaledSeq(graphics, font, line, x, y, TEXT, RADIO_BODY_SIZE);
            y += 10.5f;
        }
    }

    boolean click(double x, double y) {
        if (radioBounds != null && radioBounds.contains(x, y)) return true;
        for (Card card : cards) {
            boolean hitPoint = card.report.area <= 0
                    && Math.hypot(x - card.report.x, y - card.report.y) <= POINT_RADIUS + 3;
            if (card.report.hasRadio() && (card.bounds.contains(x, y) || hitPoint)) {
                String id = card.report.marker.id();
                openReport = id.equals(openReport) ? null : id;
                return true;
            }
        }
        openReport = null;
        return false;
    }

    void closeRadio() { openReport = null; }

    private static void drawPanel(ExtendedGuiGraphics ui, Bounds bounds, int fill, int border) {
        ui.setColor(fill);
        ui.fillRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, 4);
        ui.setColor(border);
        ui.setStrokeWidth(.75f);
        ui.strokeRoundRect(bounds.left + .5f, bounds.top + .5f, bounds.right - .5f, bounds.bottom - .5f, 4);
        ui.setStrokeWidth(1f);
    }

    private static float scaledWidth(Font font, String text, float size) {
        return font.width(text) * (size / 9f);
    }

    private static String fitScaled(Font font, String text, float width, float size) {
        int rawWidth = Math.max(1, Math.round(width * (9f / size)));
        return font.width(text) <= rawWidth ? text
                : font.plainSubstrByWidth(text, Math.max(0, rawWidth - font.width("…"))) + "…";
    }

    private static void drawScaled(GuiGraphics graphics, Font font, String text,
                                   float x, float y, int color, float size) {
        graphics.pose().pushPose();
        float scale = size / 9f;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1f);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    private static void drawScaledSeq(GuiGraphics graphics, Font font, FormattedCharSequence line,
                                      float x, float y, int color, float size) {
        graphics.pose().pushPose();
        float scale = size / 9f;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1f);
        graphics.drawString(font, line, 0, 0, color, false);
        graphics.pose().popPose();
    }

    private static int withAlpha(int color, int alpha) { return (color & 0xFFFFFF) | (alpha << 24); }
}
