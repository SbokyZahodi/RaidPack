package com.example.examplemod.client;

import com.example.examplemod.network.SyncMapMarkersPacket.Marker;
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
    private static final int PANEL = 0xF5161E18, TEXT = 0xFFF0EEE6, MUTED = 0xFFC2B492;
    private static final float POINT_RADIUS = 10, CARD_HEIGHT = 31, INSET = 6;
    private static final int RADIO_WIDTH = 228;
    private static final Bounds CARD_AREA = new Bounds(PdaMapView.LEFT + 10, PdaMapView.TOP + 42,
            PdaMapView.RIGHT - 10, PdaMapView.BOTTOM - 41);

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
        AIRDROP(PdaGlyphs.Icon.PARACHUTE, AMBER, "Груз на земле"),
        ASSIST(PdaGlyphs.Icon.WAVEFORM, AMBER, "Со слов сталкера"),
        RIFT(PdaGlyphs.Icon.RIFT, VIOLET, "Установка стабилизации"),
        UNSTABLE(PdaGlyphs.Icon.RADIATION, AMBER, "Повышенный фон"),
        HOTZONE(PdaGlyphs.Icon.PERIMETER, RUST, "Границы участка"),
        ROAMER(PdaGlyphs.Icon.WAVEFORM, AMBER, "Координаты стоянки"),
        LUCKY(PdaGlyphs.Icon.WAVEFORM, AMBER, "Координаты по рации"),
        BOSS(PdaGlyphs.Icon.HAZARD, RUST, "Вооружённый отряд");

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
                case "roamer" -> ROAMER;
                case "lucky" -> LUCKY;
                case "boss" -> BOSS;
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

    boolean drawMark(ExtendedGuiGraphics ui, Marker marker, float x, float y, double scale) {
        Style style = Style.of(marker.kind());
        if (style == null) return false;
        float area = (float) (marker.radius() * scale);
        float extent = Math.max(area, style == Style.RIFT ? 23 : POINT_RADIUS);
        if (x + extent < PdaMapView.LEFT || x - extent > PdaMapView.RIGHT
                || y + extent < PdaMapView.TOP || y - extent > PdaMapView.BOTTOM) return true;

        if (style == Style.ASSIST && area > 0) {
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
            ui.setStrokeWidth(1);
            ui.strokeCircle(x, y, area);
        } else {
            drawPoint(ui, style, x, y);
            reservePoint(x, y, POINT_RADIUS + 2);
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

    private static void drawPoint(ExtendedGuiGraphics ui, Style style, float x, float y) {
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
        ui.setColor(withAlpha(style.color, 200));
        ui.setStrokeWidth(.8f);
        ui.strokeRoundRect(x - POINT_RADIUS, y - POINT_RADIUS, x + POINT_RADIUS, y + POINT_RADIUS, 3);
        PdaGlyphs.draw(ui, style.icon, x - 7, y - 7, 14, style.color);
    }

    void drawCards(GuiGraphics graphics, ExtendedGuiGraphics ui, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        Card openCard = null;
        for (Report report : reports) {
            String subtitle = Component.translatableWithFallback("pda.examplemod.map.event." + report.marker.kind(),
                    report.style.fallback).getString();
            float width = Math.min(256, Math.max(font.width(report.marker.label()), font.width(subtitle))
                    + 35 + (report.hasRadio() ? 14 : 0));
            Bounds bounds = placeCard(report, width);
            if (bounds == null) continue;
            blocked.add(bounds);
            Card card = new Card(report, bounds, subtitle);
            cards.add(card);
            if (report.marker.id().equals(openReport)) openCard = card;
        }
        for (Card card : cards) drawLeader(ui, card);
        for (Card card : cards) drawCard(graphics, ui, font, card, mouseX, mouseY);
        if (openCard != null) drawRadio(graphics, ui, font, openCard);
        if (reports.stream().noneMatch(report -> report.marker.id().equals(openReport))) openReport = null;
    }

    private Bounds placeCard(Report report, float width) {
        float x = Mth.clamp(report.x, CARD_AREA.left, CARD_AREA.right);
        float y = Mth.clamp(report.y, CARD_AREA.top, CARD_AREA.bottom);
        float gap = Math.min(70, Math.max(19, report.area * .68f));
        float after = x + gap, before = x - gap - width;
        return firstFree(width, CARD_HEIGHT,
                before, y + 19, after, y + 19, before, y - 39, after, y - 39,
                x - width / 2, y + gap + INSET, x - width / 2, y - gap - CARD_HEIGHT - INSET,
                before, y - CARD_HEIGHT / 2, after, y - CARD_HEIGHT / 2);
    }

    private Bounds firstFree(float width, float height, float... positions) {
        if (width > CARD_AREA.right - CARD_AREA.left || height > CARD_AREA.bottom - CARD_AREA.top) return null;
        for (int i = 0; i < positions.length; i += 2) {
            float left = Mth.clamp(positions[i], CARD_AREA.left, CARD_AREA.right - width);
            float top = Mth.clamp(positions[i + 1], CARD_AREA.top, CARD_AREA.bottom - height);
            Bounds bounds = Bounds.sized(left, top, width, height);
            Bounds padded = new Bounds(left - 3, top - 3, bounds.right + 3, bounds.bottom + 3);
            if (blocked.stream().noneMatch(padded::overlaps)) return bounds;
        }
        return null;
    }

    private static void drawLeader(ExtendedGuiGraphics ui, Card card) {
        Report report = card.report;
        Bounds bounds = card.bounds;
        float endX = Mth.clamp(report.x, bounds.left, bounds.right);
        float endY = Mth.clamp(report.y, bounds.top + 6, bounds.bottom - 6);
        if (report.x > bounds.left && report.x < bounds.right) {
            endY = report.y < bounds.top ? bounds.top : bounds.bottom;
        }
        float dx = endX - report.x, dy = endY - report.y;
        float length = Mth.sqrt(dx * dx + dy * dy);
        float start = report.area > 0 ? report.area * (report.style == Style.UNSTABLE ? .75f : 1) : POINT_RADIUS + 1;
        if (length <= start + 2) return;
        float startX = report.x + dx / length * start;
        float startY = report.y + dy / length * start;
        ui.setColor(0xC7141812);
        PdaGlyphs.line(ui, startX, startY, endX, endY, 1.05f);
        ui.setColor(withAlpha(report.style.color, 223));
        PdaGlyphs.line(ui, startX, startY, endX, endY, .5f);
    }

    private void drawCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font, Card card,
                          double mouseX, double mouseY) {
        Bounds bounds = card.bounds;
        Report report = card.report;
        boolean expanded = report.marker.id().equals(openReport);
        boolean hovered = report.hasRadio() && bounds.contains(mouseX, mouseY);
        drawPanel(ui, bounds, withAlpha(report.style.color, hovered || expanded ? 236 : 157));
        PdaGlyphs.draw(ui, report.style.icon, bounds.left + INSET, bounds.top + 8, 15, report.style.color);
        int x = Math.round(bounds.left + 27), y = Math.round(bounds.top + 6);
        int textWidth = Math.round(bounds.right - x - (report.hasRadio() ? 20 : 6));
        graphics.drawString(font, fit(font, report.marker.label(), textWidth), x, y, TEXT, false);
        graphics.drawString(font, fit(font, card.subtitle, textWidth), x, y + 11, MUTED, false);
        if (report.hasRadio()) {
            float arrowX = bounds.right - 10, arrowY = bounds.top + CARD_HEIGHT / 2;
            float direction = expanded ? -1 : 1;
            ui.setColor(report.style.color);
            PdaGlyphs.line(ui, arrowX - 3, arrowY - direction, arrowX, arrowY + 2 * direction, .46f);
            PdaGlyphs.line(ui, arrowX, arrowY + 2 * direction, arrowX + 3, arrowY - direction, .46f);
        }
    }

    private void drawRadio(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font, Card card) {
        Marker marker = card.report.marker;
        List<FormattedCharSequence> lines = font.split(Component.literal(marker.radioText()), RADIO_WIDTH - 20);
        int height = 28 + lines.size() * 11;
        Bounds anchor = card.bounds;
        Bounds bounds = firstFree(RADIO_WIDTH, height, anchor.left, anchor.top - height - 7,
                anchor.left, anchor.bottom + 7, anchor.right + 8, anchor.top,
                anchor.left - RADIO_WIDTH - 8, anchor.top,
                CARD_AREA.left, CARD_AREA.top, CARD_AREA.left, CARD_AREA.bottom - height);
        if (bounds == null) return;
        radioBounds = bounds;
        int x = Math.round(bounds.left + 10), y = Math.round(bounds.top + 8);
        drawPanel(ui, bounds, withAlpha(card.report.style.color, 200));
        graphics.drawString(font, fit(font, marker.speaker(), RADIO_WIDTH - 20), x, y, card.report.style.color, false);
        y += 14;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, x, y, TEXT, false);
            y += 11;
        }
    }

    boolean click(double x, double y) {
        if (radioBounds != null && radioBounds.contains(x, y)) return true;
        for (Card card : cards) {
            if (card.report.hasRadio() && card.bounds.contains(x, y)) {
                String id = card.report.marker.id();
                openReport = id.equals(openReport) ? null : id;
                return true;
            }
        }
        openReport = null;
        return false;
    }

    void closeRadio() { openReport = null; }

    private static void drawPanel(ExtendedGuiGraphics ui, Bounds bounds, int border) {
        ui.setColor(PANEL);
        ui.fillRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, 4);
        ui.setColor(border);
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, 4);
    }

    private static String fit(Font font, String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("…")) + "…";
    }

    private static int withAlpha(int color, int alpha) { return (color & 0xFFFFFF) | (alpha << 24); }
}
