package com.raidpack.client;

import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Shared Modern UI notification symbols and bounded, word-wrapped text. */
final class NotificationPresentation {
    private NotificationPresentation() {
    }

    /**
     * Draws the symbol that sits inside the notification icon slot.
     *
     * <p>{@link NotificationHud} reserves the icon space without a background;
     * every kind contributes a frameless mark on the same 24-unit grid.</p>
     */
    static void drawIcon(GuiGraphics graphics, ExtendedGuiGraphics ui, TaskNotificationClient.Kind kind,
                         float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24, size / 24, 1);
        ui.setColor(color);
        ui.setStrokeWidth(Math.max(1.5F, 22.0F / Math.max(8.0F, size)));
        try {
            if (kind == TaskNotificationClient.Kind.ITEM) {
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.CRATE, 0, 0, 24, color);
            } else if (kind == TaskNotificationClient.Kind.TASK) {
                // A heavier bare checkmark reads as "done" without a checkbox frame.
                ui.setStrokeWidth(2.2F);
                line(ui, 4, 12.5F, 9.5F, 18);
                line(ui, 9.5F, 18, 20, 6);
            } else if (kind == TaskNotificationClient.Kind.CASH) {
                drawCoins(ui);
            } else if (kind == TaskNotificationClient.Kind.SALE) {
                ui.strokeRoundRect(2, 6, 22, 21, 2.5F);
                line(ui, 4, 6, 4, 3);
                line(ui, 4, 3, 18, 3);
                line(ui, 18, 3, 20, 6);
                ui.strokeRoundRect(15, 11, 23, 16, 1.5F);
                ui.fillCircle(18, 13.5F, 0.7F);
            } else if (kind == TaskNotificationClient.Kind.CHECKPOINT) {
                // Same binoculars as the territory marker on the quest map.
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.SCOUT, 0, 0, 24, color);
            } else if (kind == TaskNotificationClient.Kind.STASH) {
                // Shadow of Chernobyl's stash marker: three identical equilateral
                // triangles forming a centered triforce inside a circular ring, so all
                // three outer corners keep the exact same gap to the rim.
                ui.strokeCircle(12, 12, 10);
                float rTri = 7.45F;
                float k = 0.44F;
                float halfSpan = rTri * 0.8660254F;
                float topY = 12.0F - rTri;
                float baseY = 12.0F + rTri * 0.5F;
                float triH = k * 1.5F * rTri;
                float triHalfW = k * halfSpan;
                triangle(ui, 12.0F, topY, topY + triH, triHalfW);
                triangle(ui, 12.0F - halfSpan + triHalfW, baseY - triH, baseY, triHalfW);
                triangle(ui, 12.0F + halfSpan - triHalfW, baseY - triH, baseY, triHalfW);
            } else if (kind == TaskNotificationClient.Kind.DELIVERY) {
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.CRATE, 0, 0, 24, color);
            } else if (kind == TaskNotificationClient.Kind.MAP) {
                ui.strokeRoundRect(4, 5, 20, 21, 2); ui.strokeCircle(12, 8, 3);
                line(ui, 12, 11, 12, 16);
            } else if (kind == TaskNotificationClient.Kind.WARNING) {
                line(ui, 12, 2, 23, 21); line(ui, 23, 21, 1, 21);
                line(ui, 1, 21, 12, 2); line(ui, 12, 8, 12, 14); ui.fillCircle(12, 18, 1);
            } else if (kind == TaskNotificationClient.Kind.BACKPACK) {
                ui.strokeRoundRect(4, 7, 20, 22, 3); ui.strokeRoundRect(8, 2, 16, 8, 2);
                ui.strokeRoundRect(7, 14, 17, 20, 2);
            } else if (kind == TaskNotificationClient.Kind.RADIO) {
                drawWaveformBar(ui, 3.0F, 9.0F, 15.0F);
                drawWaveformBar(ui, 7.0F, 5.5F, 18.5F);
                drawWaveformBar(ui, 11.0F, 2.5F, 21.5F);
                drawWaveformBar(ui, 15.0F, 5.5F, 18.5F);
                drawWaveformBar(ui, 19.0F, 9.0F, 15.0F);
            } else if (kind == TaskNotificationClient.Kind.RANK_UP
                    || kind == TaskNotificationClient.Kind.RANK_DOWN) {
                // Two chevrons: the direction is readable at the 18 px slot size.
                ui.setStrokeWidth(2.1F);
                if (kind == TaskNotificationClient.Kind.RANK_UP) {
                    line(ui, 5, 13.5F, 12, 6.5F); line(ui, 12, 6.5F, 19, 13.5F);
                    line(ui, 5, 20.5F, 12, 13.5F); line(ui, 12, 13.5F, 19, 20.5F);
                } else {
                    line(ui, 5, 3.5F, 12, 10.5F); line(ui, 12, 10.5F, 19, 3.5F);
                    line(ui, 5, 10.5F, 12, 17.5F); line(ui, 12, 17.5F, 19, 10.5F);
                }
            } else if (kind == TaskNotificationClient.Kind.RAID) {
                ui.strokeRoundRect(4, 2, 20, 22, 2);
                line(ui, 8, 7, 16, 7);
                line(ui, 8, 12, 16, 12);
                line(ui, 8, 17, 13, 17);
            } else {
                // Envelope: a recognizable message, rather than a pixelated radio pulse.
                ui.strokeRoundRect(2, 5, 22, 19, 3);
                line(ui, 3, 6, 12, 13);
                line(ui, 12, 13, 21, 6);
            }
        } finally {
            ui.setStrokeWidth(1);
            ui.pose().popPose();
        }
    }

    /** Filled upright triangle apex (apexX, apexY), base at baseY with the given half-width. */
    private static void triangle(ExtendedGuiGraphics ui, float apexX, float apexY,
                                 float baseY, float halfWidth) {
        // Contiguous horizontal strips (pause PLAY glyph pattern) stay antialiased
        // at small slot sizes; raw GUI vertices produced jagged, rim-merged edges.
        int rows = 28;
        float height = baseY - apexY;
        float step = height / rows;
        for (int row = 0; row < rows; row++) {
            float top = apexY + row * step;
            float bottom = Math.min(baseY, top + step * 1.08F);
            float half = halfWidth * (row + 0.5F) / rows;
            ui.fillRoundRect(apexX - half, top, apexX + half, bottom, 0);
        }
    }

    static void drawRewardIcon(ExtendedGuiGraphics ui, boolean rating,
                               float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24, size / 24, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.4F);
        try {
            if (rating) {
                float[] star = {12, 2, 15, 9, 22, 9, 16.5F, 14, 18.5F, 22,
                        12, 17.5F, 5.5F, 22, 7.5F, 14, 2, 9, 9, 9, 12, 2};
                for (int i = 2; i < star.length; i += 2) {
                    line(ui, star[i - 2], star[i - 1], star[i], star[i + 1]);
                }
            } else {
                // Three stacked coin rims, built from the same antialiased strokes.
                drawCoins(ui);
            }
        } finally {
            ui.setStrokeWidth(1);
            ui.pose().popPose();
        }
    }

    /** Money mark shared by the cash card slot and the amber reward token. */
    private static void drawCoins(ExtendedGuiGraphics ui) {
        ui.strokeRoundRect(6, 2, 22, 8, 3);
        line(ui, 6, 5, 6, 10);
        line(ui, 22, 5, 22, 10);
        ui.strokeRoundRect(6, 7, 22, 13, 3);
        ui.strokeRoundRect(2, 12, 18, 18, 3);
        line(ui, 2, 15, 2, 20);
        line(ui, 18, 15, 18, 20);
        ui.strokeRoundRect(2, 17, 18, 23, 3);
    }

    private static void drawWaveformBar(ExtendedGuiGraphics ui, float x, float top, float bottom) {
        ui.fillRoundRect(x, top, x + 2.2F, bottom, 1.1F);
    }

    /** Fixed grouping spaces keep amounts readable in every client language. */
    static String signedNumber(long value) {
        return (value >= 0 ? "+" : "") + groupedNumber(value);
    }

    /** Unsigned grouped value for absolute numbers such as the current rating. */
    static String groupedNumber(long value) {
        return String.format(java.util.Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-0.75F, -0.75F, length + 0.75F, 0.75F, 0.75F);
        ui.pose().popPose();
    }

    /** Splits long tokens too; reserves ellipsis space only on the final visible line. */
    static List<String> lines(Font font, Component text, int width, int maxLines) {
        if (width <= 0 || maxLines <= 0) {
            return List.of();
        }
        String remaining = plainText(text).replaceAll("\\s+", " ").trim();
        List<String> result = new ArrayList<>();
        while (!remaining.isEmpty() && result.size() < maxLines) {
            if (font.width(remaining) <= width) {
                result.add(remaining);
                break;
            }
            if (result.size() == maxLines - 1) {
                result.add(fit(font, remaining, width));
                break;
            }
            String prefix = font.plainSubstrByWidth(remaining, width);
            if (prefix.isEmpty()) {
                break;
            }
            int space = prefix.lastIndexOf(' ');
            // Grouped amounts like "78 000 ₽" use plain spaces; never break a number in half.
            while (space > 0 && space + 1 < remaining.length()
                    && Character.isDigit(prefix.charAt(space - 1))
                    && Character.isDigit(remaining.charAt(space + 1))) {
                space = prefix.lastIndexOf(' ', space - 1);
            }
            int end = space > 0 ? space : prefix.length();
            result.add(remaining.substring(0, end).stripTrailing());
            remaining = remaining.substring(end).stripLeading();
        }
        return List.copyOf(result);
    }

    /** Keep authored paragraph breaks in full notification messages. */
    static List<String> paragraphs(Font font, Component text, int width) {
        String value = plainText(text).trim();
        if (value.isEmpty()) return List.of();
        List<String> result = new ArrayList<>();
        for (String paragraph : value.split("\\R", -1)) {
            if (paragraph.isBlank()) result.add("");
            else result.addAll(lines(font, Component.literal(paragraph), width, Integer.MAX_VALUE));
        }
        return List.copyOf(result);
    }

    static String fit(Font font, String text, int width) {
        if (width <= 0) {
            return "";
        }
        if (font.width(text) <= width) {
            return text;
        }
        String dots = font.plainSubstrByWidth("...", width);
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width(dots)))
                .stripTrailing() + dots;
    }

    /** Item names may contain legacy color codes; notification colors belong to the PDA palette. */
    static String plainText(Component text) {
        return ChatFormatting.stripFormatting(text.getString());
    }
}
