package com.example.examplemod.client;

import com.example.examplemod.armor.ArmorStats;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact glass hover card for item descriptions across Project Y screens.
 *
 * <p>Vanilla {@code GuiGraphics.renderTooltip} is a fat Minecraft plate and
 * is not used in Project Y UI. Screens pass design-space mouse coordinates
 * while the 960×540 transform is active.</p>
 */
public final class GlassHoverCard {
    public static final int AMBER = GlassTheme.ACCENT;
    public static final int AMBER_SOFT = GlassTheme.ACCENT_SOFT;
    public static final int TEAL = GlassTheme.TEAL;
    public static final int TEAL_SOFT = GlassTheme.TEAL_SOFT;

    private static final int COLOR_BODY = 0xF2141A22;
    private static final int COLOR_BORDER = 0x8A3B514C;
    private static final int COLOR_DIVIDER = 0x573B514C;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int MIN_WIDTH = 156;
    private static final int MAX_WIDTH = 220;
    private static final int PAD_X = 12;
    private static final int PAD_Y = 9;

    public record Row(String label, String value, int valueColor) {
    }

    public record Content(String title, List<Row> rows, String footer, int footerColor) {
        public Content {
            title = title == null ? "" : title;
            rows = rows == null ? List.of() : List.copyOf(rows);
            footer = footer == null ? "" : footer;
        }

        public Content withLeadingRows(List<Row> extra) {
            if (extra == null || extra.isEmpty()) {
                return this;
            }
            List<Row> next = new ArrayList<>(extra.size() + rows.size());
            next.addAll(extra);
            next.addAll(rows);
            return new Content(title, next, footer, footerColor);
        }

        public Content withFooter(String nextFooter, int color) {
            return new Content(title, rows, nextFooter, color);
        }
    }

    private GlassHoverCard() {
    }

    public static Content ofItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content("", List.of(), "", 0);
        }
        List<Row> rows = new ArrayList<>();
        addItemStats(stack, rows);
        return new Content(titleOf(stack), rows, "", 0);
    }

    public static String titleOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        String title = ChatFormatting.stripFormatting(stack.getHoverName().getString());
        return title == null || title.isBlank() ? stack.getItem().toString() : title;
    }

    public static void addItemStats(ItemStack stack, List<Row> rows) {
        if (stack == null || stack.isEmpty() || rows == null) {
            return;
        }
        if (stack.getCount() > 1) {
            rows.add(row("ui.examplemod.hover.count", String.valueOf(stack.getCount()), COLOR_TEXT));
        }
        addArmorRows(stack, rows);
        addGunRows(stack, rows);
    }

    public static Row row(String labelKey, String value, int valueColor) {
        return new Row(Component.translatable(labelKey).getString(), value, valueColor);
    }

    public static String roubles(int value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ') + " ₽";
    }

    public static void draw(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                            Content content, double mouseX, double mouseY,
                            int clampLeft, int clampTop, int clampRight, int clampBottom,
                            int accent, int accentSoft) {
        if (content == null || (content.title().isBlank() && content.rows().isEmpty()
                && content.footer().isEmpty())) {
            return;
        }
        int innerMax = MAX_WIDTH - PAD_X * 2;
        List<String> titleLines = wrapText(font, content.title(), innerMax, 9);
        int contentWidth = 0;
        for (String line : titleLines) {
            contentWidth = Math.max(contentWidth, textWidth(font, line, 9));
        }
        for (Row row : content.rows()) {
            contentWidth = Math.max(contentWidth,
                    textWidth(font, row.label(), 6) + 16 + textWidth(font, row.value(), 8));
        }
        if (!content.footer().isEmpty()) {
            contentWidth = Math.max(contentWidth, textWidth(font, content.footer(), 6));
        }
        int width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, contentWidth + PAD_X * 2));
        boolean hasRows = !content.rows().isEmpty();
        boolean hasFooter = !content.footer().isEmpty();
        int height = PAD_Y + titleLines.size() * 11
                + (hasRows || hasFooter ? 8 : 0)
                + content.rows().size() * 13
                + (hasFooter ? 14 : 0) + PAD_Y;
        int left = (int) Math.round(mouseX) + 14;
        int top = (int) Math.round(mouseY) + 12;
        if (left + width > clampRight - 8) {
            left = (int) Math.round(mouseX) - width - 10;
        }
        if (top + height > clampBottom - 8) {
            top = (int) Math.round(mouseY) - height - 8;
        }
        left = Math.max(clampLeft + 8, Math.min(clampRight - width - 8, left));
        top = Math.max(clampTop + 8, Math.min(clampBottom - height - 8, top));

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        try {
            GlassTheme.drawGlassBody(modern, graphics, left, top, left + width, top + height,
                    6.0F, COLOR_BODY, COLOR_BORDER);
            int textLeft = left + PAD_X;
            int textRight = left + width - PAD_X;
            int y = top + PAD_Y;
            for (String line : titleLines) {
                drawText(graphics, font, line, textLeft, y, COLOR_TEXT, 9);
                y += 11;
            }
            if (hasRows || hasFooter) {
                y += 3;
                graphics.fill(textLeft, y, textRight, y + 1, COLOR_DIVIDER);
                y += 6;
            }
            for (Row row : content.rows()) {
                drawText(graphics, font, row.label(), textLeft, y + 1, COLOR_DIM, 6);
                int valueWidth = textWidth(font, row.value(), 8);
                drawText(graphics, font, row.value(), textRight - valueWidth, y, row.valueColor(), 8);
                y += 13;
            }
            if (hasFooter) {
                y += 1;
                graphics.fill(textLeft, y, textRight, y + 1, COLOR_DIVIDER);
                y += 5;
                drawText(graphics, font, content.footer(), textLeft, y, content.footerColor(), 6);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void addArmorRows(ItemStack stack, List<Row> rows) {
        ArmorStats stats = ArmorStats.get(ArmorStats.suitIdOf(stack));
        if (stats == null) {
            return;
        }
        rows.add(row("ui.examplemod.hover.defense",
                stats.defense() + " / " + String.format(Locale.ROOT, "%.1f", stats.toughness()),
                COLOR_TEXT));
        rows.add(row("ui.examplemod.hover.bullets",
                "−" + Math.round(stats.bullet() * 100.0F) + "%", COLOR_TEXT));
        rows.add(row("ui.examplemod.hover.mutants",
                "−" + Math.round(stats.mutant() * 100.0F) + "%", COLOR_TEXT));
        rows.add(row("ui.examplemod.hover.infection",
                Component.translatable("ui.examplemod.hover.infection_value",
                        Math.round(stats.bio() * 100.0F), Math.round(stats.thermal() * 100.0F),
                        Math.round(stats.radiation() * 100.0F), Math.round(stats.psi() * 100.0F))
                        .getString(), COLOR_MUTED));
    }

    private static void addGunRows(ItemStack stack, List<Row> rows) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return;
        }
        TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index -> {
            TimelessAPI.getClientAmmoIndex(index.getGunData().getAmmoId()).ifPresent(ammo -> {
                String caliber = ChatFormatting.stripFormatting(
                        Component.translatable(ammo.getName()).getString());
                if (caliber != null && !caliber.isBlank()) {
                    rows.add(row("ui.examplemod.hover.caliber", caliber, COLOR_MUTED));
                }
            });
            var bullet = index.getBulletData();
            float damage = bullet.getDamageAmount();
            int pellets = bullet.getBulletAmount();
            String value = pellets > 1
                    ? trimNumber(damage) + " × " + pellets
                    : trimNumber(damage);
            rows.add(row("ui.examplemod.hover.damage", value, COLOR_TEXT));
        });
    }

    private static String trimNumber(float value) {
        return value == Math.floor(value)
                ? String.valueOf((int) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    private static List<String> wrapText(Font font, String text, int maxWidth, int size) {
        if (text.isBlank() || textWidth(font, text, size) <= maxWidth) {
            return text.isBlank() ? List.of() : List.of(text);
        }
        String[] words = text.split(" ");
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (current.isEmpty() || textWidth(font, candidate, size) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
            } else {
                lines.add(current.toString());
                current.setLength(0);
                current.append(word);
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines.isEmpty() ? List.of(text) : lines;
    }

    private static int textWidth(Font font, String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, int x, int y,
                                 int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale),
                Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }
}
