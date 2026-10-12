package com.example.examplemod.client;

import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Shared Modern UI notification symbols and bounded, word-wrapped text. */
final class NotificationPresentation {
    private NotificationPresentation() {
    }

    static void drawIcon(ExtendedGuiGraphics ui, TaskNotificationClient.Kind kind,
                         float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24, size / 24, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.5F);
        try {
            if (kind == TaskNotificationClient.Kind.ITEM) {
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.CRATE, 0, 0, 24, color);
            } else if (kind == TaskNotificationClient.Kind.TASK) {
                ui.strokeRoundRect(3, 3, 21, 21, 2.5F);
                line(ui, 7, 12, 10.5F, 15.5F);
                line(ui, 10.5F, 15.5F, 17, 8.5F);
            } else if (kind == TaskNotificationClient.Kind.CASH || kind == TaskNotificationClient.Kind.SALE) {
                ui.strokeRoundRect(2, 6, 22, 21, 2.5F);
                line(ui, 4, 6, 4, 3);
                line(ui, 4, 3, 18, 3);
                line(ui, 18, 3, 20, 6);
                ui.strokeRoundRect(15, 11, 23, 16, 1.5F);
                ui.fillCircle(18, 13.5F, 0.7F);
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

    static void drawRewardIcon(ExtendedGuiGraphics ui, boolean reputation,
                               float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24, size / 24, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.4F);
        try {
            if (reputation) {
                float[] star = {12, 2, 15, 9, 22, 9, 16.5F, 14, 18.5F, 22,
                        12, 17.5F, 5.5F, 22, 7.5F, 14, 2, 9, 9, 9, 12, 2};
                for (int i = 2; i < star.length; i += 2) {
                    line(ui, star[i - 2], star[i - 1], star[i], star[i + 1]);
                }
            } else {
                // Three stacked coin rims, built from the same antialiased strokes.
                ui.strokeRoundRect(6, 2, 22, 8, 3);
                line(ui, 6, 5, 6, 10);
                line(ui, 22, 5, 22, 10);
                ui.strokeRoundRect(6, 7, 22, 13, 3);
                ui.strokeRoundRect(2, 12, 18, 18, 3);
                line(ui, 2, 15, 2, 20);
                line(ui, 18, 15, 18, 20);
                ui.strokeRoundRect(2, 17, 18, 23, 3);
            }
        } finally {
            ui.setStrokeWidth(1);
            ui.pose().popPose();
        }
    }

    /** Fixed grouping spaces keep amounts readable in every client language. */
    static String signedNumber(long value) {
        return (value >= 0 ? "+" : "")
                + String.format(java.util.Locale.ROOT, "%,d", value).replace(',', ' ');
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
            int end = space > 0 ? space : prefix.length();
            result.add(remaining.substring(0, end).stripTrailing());
            remaining = remaining.substring(end).stripLeading();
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
