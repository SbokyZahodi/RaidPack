package com.example.examplemod.client;

import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.discovery.RaidIntelRules;
import com.example.examplemod.medical.CaffeineTabletsItem;
import com.example.examplemod.medical.MedicalBalance;
import com.example.examplemod.medical.MedicalItem;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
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

    private static final int COLOR_BODY = 0xF0141B1E;
    private static final int COLOR_BORDER = 0x9A485659;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int CARD_WIDTH = 264;
    private static final int PAD_X = 12;
    private static final int PAD_Y = 12;
    private static final int ICON_SIZE = 44;
    private static final int TITLE_SIZE = 11;
    private static final int TEXT_SIZE = 8;
    private static final int LINE_HEIGHT = 11;

    public record Row(String label, String value, int valueColor) {
    }

    public record Content(ItemStack icon, String title, String category, String description,
                          List<Row> rows, String footer, int footerColor,
                          String actionKey, String actionLabel) {
        public Content {
            icon = icon == null || icon.isEmpty() ? ItemStack.EMPTY : icon.copyWithCount(1);
            title = title == null ? "" : title;
            category = category == null ? "" : category;
            description = description == null ? "" : description;
            rows = rows == null ? List.of() : List.copyOf(rows);
            footer = footer == null ? "" : footer;
            actionKey = actionKey == null ? "" : actionKey;
            actionLabel = actionLabel == null ? "" : actionLabel;
        }

        public Content withLeadingRows(List<Row> extra) {
            if (extra == null || extra.isEmpty()) {
                return this;
            }
            List<Row> next = new ArrayList<>(extra.size() + rows.size());
            next.addAll(extra);
            next.addAll(rows);
            return new Content(icon, title, category, description, next, footer, footerColor,
                    actionKey, actionLabel);
        }

        public Content withFooter(String nextFooter, int color) {
            return new Content(icon, title, category, description, rows, nextFooter, color,
                    actionKey, actionLabel);
        }

        public Content withActionHint(String key, String label) {
            return new Content(icon, title, category, description, rows, footer, footerColor,
                    Component.translatable(key).getString(), Component.translatable(label).getString());
        }
    }

    private GlassHoverCard() {
    }

    public static Content ofItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content(ItemStack.EMPTY, "", "", "", List.of(), "", 0, "", "");
        }
        List<Row> rows = new ArrayList<>();
        addItemStats(stack, rows);
        String category = categoryOf(stack);
        return new Content(stack, titleOf(stack),
                category.equals("other") ? ""
                        : Component.translatable("ui.examplemod.hover.category." + category).getString(),
                descriptionOf(stack, category), rows, "", 0, "", "");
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
        String caliber = AmmoLabels.of(stack);
        if (!caliber.isBlank()) {
            rows.add(row("ui.examplemod.hover.caliber", caliber, COLOR_TEXT));
        }
        rows.add(row("ui.examplemod.hover.count",
                Component.translatable("ui.examplemod.hover.pieces", stack.getCount()).getString(),
                COLOR_TEXT));
        addArmorRows(stack, rows);
        addGunRows(stack, rows);
        if (RaidIntelData.hasIntel(stack)) {
            RaidIntelRules.Status status = RaidIntelRules.status(RaidIntelData.session(stack),
                    RaidIntelClient.snapshot().session(), RaidIntelData.isRead(stack),
                    RaidIntelClient.snapshot().found());
            rows.add(row("ui.examplemod.intel.data",
                    Component.translatable("ui.examplemod.intel.stash").getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.intel.status",
                    Component.translatable("ui.examplemod.intel.status."
                            + status.name().toLowerCase(Locale.ROOT)).getString(), COLOR_MUTED));
            rows.add(row("ui.examplemod.intel.action",
                    Component.translatable("ui.examplemod.intel.read_hint").getString(), COLOR_MUTED));
        }
        if (stack.getItem() instanceof CaffeineTabletsItem) {
            rows.add(row("ui.examplemod.hover.movement_speed", "+20%", COLOR_TEXT));
            rows.add(row("ui.examplemod.hover.effect_duration",
                    Component.translatable("ui.examplemod.hover.seconds",
                            MedicalBalance.CAFFEINE_SPEED_TICKS / 20).getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.hover.use_duration",
                    Component.translatable("ui.examplemod.hover.seconds",
                            MedicalBalance.CAFFEINE_USE_TICKS / 20).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof MedicalItem medical) {
            rows.add(row("ui.examplemod.hover.use_duration",
                    Component.translatable("ui.examplemod.hover.seconds",
                            trimNumber(medical.getUseDuration(stack) / 20.0F)).getString(), COLOR_TEXT));
        }
    }

    private static String categoryOf(ItemStack stack) {
        if (IAmmo.getIAmmoOrNull(stack) != null) {
            return "ammo";
        }
        if (IGun.getIGunOrNull(stack) != null) {
            return "weapon";
        }
        if (ArmorStats.get(ArmorStats.suitIdOf(stack)) != null) {
            return "armor";
        }
        if (stack.getItem() instanceof MedicalItem) {
            return "medical";
        }
        if (RaidIntelData.hasIntel(stack)) {
            return "intel";
        }
        return stack.isEdible() ? "food" : "other";
    }

    private static String descriptionOf(ItemStack stack, String category) {
        String itemKey = stack.getDescriptionId() + ".description";
        if (I18n.exists(itemKey)) {
            return Component.translatable(itemKey).getString();
        }
        // Fallbacks may explain an effect or intel; ammo, armor and medical
        // boilerplate only repeated the category or the caliber row.
        if (!category.equals("food") && !category.equals("intel")) {
            return "";
        }
        String categoryKey = "ui.examplemod.hover.description." + category;
        if (!I18n.exists(categoryKey)) {
            return "";
        }
        return Component.translatable(categoryKey, AmmoLabels.of(stack)).getString();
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
        int availableWidth = clampRight - clampLeft - 16;
        int availableHeight = clampBottom - clampTop - 16;
        if (availableWidth < 120 || availableHeight <= 0) {
            return;
        }
        int width = Math.min(CARD_WIDTH, availableWidth);
        int textLeft = PAD_X;
        int textRight = width - PAD_X;
        int headerLeft = content.icon().isEmpty() ? textLeft : textLeft + ICON_SIZE + 10;
        int headerWidth = textRight - headerLeft;
        List<String> titleLines = wrapText(font, content.title(), headerWidth, TITLE_SIZE);
        List<String> categoryLines = wrapText(font, content.category().toUpperCase(Locale.ROOT),
                headerWidth, 7);
        List<String> descriptionLines = wrapText(font, content.description(), headerWidth, TEXT_SIZE);
        int headerHeight = Math.max(content.icon().isEmpty() ? 0 : ICON_SIZE,
                titleLines.size() * 13 + categoryLines.size() * 11
                        + (descriptionLines.isEmpty() ? 0 : 6 + descriptionLines.size() * LINE_HEIGHT));
        int innerWidth = textRight - textLeft;
        int labelWidth = 64;
        for (Row row : content.rows()) {
            labelWidth = Math.max(labelWidth, textWidth(font, row.label(), TEXT_SIZE));
        }
        labelWidth = Math.min(labelWidth, innerWidth / 2);
        int valueMax = innerWidth - labelWidth - 14;
        List<WrappedRow> rows = new ArrayList<>();
        for (Row row : content.rows()) {
            List<String> labels = wrapText(font, row.label(), labelWidth, TEXT_SIZE);
            List<String> values = wrapText(font, row.value(), valueMax, TEXT_SIZE);
            rows.add(new WrappedRow(row, labels, values,
                    Math.max(1, Math.max(labels.size(), values.size())) * LINE_HEIGHT + 6));
        }
        List<String> footerLines = wrapText(font, content.footer(), innerWidth, 7);
        boolean hasAction = !content.actionKey().isBlank() && !content.actionLabel().isBlank();
        int keyWidth = hasAction ? textWidth(font, content.actionKey(), 7) + 10 : 0;
        List<String> actionLines = hasAction
                ? wrapText(font, content.actionLabel(), innerWidth - keyWidth - 7, 7) : List.of();
        boolean hasRows = !content.rows().isEmpty();
        boolean hasFooter = !footerLines.isEmpty() || hasAction;
        int height = PAD_Y * 2 + headerHeight + (hasRows ? 13 : 0)
                + rows.stream().mapToInt(WrappedRow::height).sum()
                + (hasFooter ? 12 + footerLines.size() * LINE_HEIGHT : 0)
                + (hasAction ? Math.max(15, actionLines.size() * LINE_HEIGHT)
                        + (footerLines.isEmpty() ? 0 : 6) : 0);
        float cardScale = Math.min(1.0F, availableHeight / (float) height);
        int placedWidth = (int) Math.ceil(width * cardScale);
        int placedHeight = (int) Math.ceil(height * cardScale);
        int left = (int) Math.round(mouseX) + 14;
        int top = (int) Math.round(mouseY) + 12;
        if (left + placedWidth > clampRight - 8) {
            left = (int) Math.round(mouseX) - placedWidth - 10;
        }
        if (top + placedHeight > clampBottom - 8) {
            top = (int) Math.round(mouseY) - placedHeight - 8;
        }
        left = Math.max(clampLeft + 8, Math.min(clampRight - placedWidth - 8, left));
        top = Math.max(clampTop + 8, Math.min(clampBottom - placedHeight - 8, top));

        graphics.pose().pushPose();
        graphics.pose().translate(left, top, 400.0F);
        graphics.pose().scale(cardScale, cardScale, 1.0F);
        try {
            GlassTheme.fillRoundRect(modern, -3, 3, width + 3, height + 5, 0x30000000, 9.0F);
            GlassTheme.fillRoundRect(modern, -1, -1, width + 1, height + 1, COLOR_BORDER, 7.0F);
            GlassTheme.fillRoundRect(modern, 0, 0, width, height, COLOR_BODY, 6.0F);
            if (!content.icon().isEmpty()) {
                GlassTheme.fillRoundRect(modern, textLeft, PAD_Y, textLeft + ICON_SIZE,
                        PAD_Y + ICON_SIZE, 0x75445154, 4.0F);
                GlassTheme.fillRoundRect(modern, textLeft + 1, PAD_Y + 1, textLeft + ICON_SIZE - 1,
                        PAD_Y + ICON_SIZE - 1, 0xD21B2528, 3.0F);
                GlassItemIcons.renderModel(graphics, font, content.icon(),
                        textLeft + ICON_SIZE / 2, PAD_Y + ICON_SIZE / 2, ICON_SIZE - 6, ICON_SIZE - 6);
            }
            int y = drawLines(graphics, font, titleLines, headerLeft, PAD_Y,
                    COLOR_TEXT, TITLE_SIZE, 13);
            y = drawLines(graphics, font, categoryLines, headerLeft, y, accent, 7, 11);
            if (!descriptionLines.isEmpty()) {
                drawLines(graphics, font, descriptionLines, headerLeft, y + 6,
                        COLOR_MUTED, TEXT_SIZE, LINE_HEIGHT);
            }
            y = PAD_Y + headerHeight;
            if (hasRows) {
                y += 13;
            }
            for (WrappedRow row : rows) {
                drawLines(graphics, font, row.labels(), textLeft, y,
                        COLOR_MUTED, TEXT_SIZE, LINE_HEIGHT);
                int valueY = y;
                for (String line : row.values()) {
                    drawText(graphics, font, line, textRight - textWidth(font, line, TEXT_SIZE),
                            valueY, row.row().valueColor(), TEXT_SIZE);
                    valueY += LINE_HEIGHT;
                }
                y += row.height();
            }
            if (hasFooter) {
                y += 12;
                y = drawLines(graphics, font, footerLines, textLeft, y,
                        content.footerColor(), 7, LINE_HEIGHT);
                if (hasAction) {
                    y += footerLines.isEmpty() ? 0 : 6;
                    GlassTheme.fillRoundRect(modern, textLeft, y, textLeft + keyWidth, y + 15,
                            accentSoft, 3.0F);
                    GlassTheme.fillRoundRect(modern, textLeft + 1, y + 1,
                            textLeft + keyWidth - 1, y + 14, 0xE2232928, 2.0F);
                    drawText(graphics, font, content.actionKey(), textLeft + 5, y + 4, accent, 7);
                    drawLines(graphics, font, actionLines, textLeft + keyWidth + 7, y + 4,
                            COLOR_MUTED, 7, LINE_HEIGHT);
                }
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private record WrappedRow(Row row, List<String> labels, List<String> values, int height) {
    }

    private static int drawLines(GuiGraphics graphics, Font font, List<String> lines,
                                 int x, int y, int color, int size, int lineHeight) {
        for (String line : lines) {
            drawText(graphics, font, line, x, y, color, size);
            y += lineHeight;
        }
        return y;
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
        if (text.isBlank()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\\R", -1)) {
            String current = "";
            for (String word : paragraph.strip().split("\\s+")) {
                if (word.isEmpty()) {
                    continue;
                }
                String candidate = current.isEmpty() ? word : current + " " + word;
                if (textWidth(font, candidate, size) <= maxWidth) {
                    current = candidate;
                    continue;
                }
                if (!current.isEmpty()) {
                    lines.add(current);
                }
                if (textWidth(font, word, size) <= maxWidth) {
                    current = word;
                    continue;
                }
                current = "";
                // A custom name, translated caliber or identifier may have no spaces.
                // Split on code points so even those values stay inside their column.
                for (int offset = 0; offset < word.length();) {
                    int nextOffset = offset + Character.charCount(word.codePointAt(offset));
                    String next = word.substring(offset, nextOffset);
                    if (!current.isEmpty() && textWidth(font, current + next, size) > maxWidth) {
                        lines.add(current);
                        current = "";
                    }
                    current += next;
                    offset = nextOffset;
                }
            }
            if (!current.isEmpty()) {
                lines.add(current);
            } else if (paragraph.isBlank()) {
                lines.add("");
            }
        }
        return lines;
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
