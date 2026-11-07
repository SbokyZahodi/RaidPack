package com.example.examplemod.client;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.compat.tacz.AttachmentHoverStats;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.content.food.EnergyDrinkContent;
import com.example.examplemod.content.food.SyntheticDrinkContent;
import com.example.examplemod.discovery.RaidIntelRules;
import com.example.examplemod.medical.CaffeineTabletsItem;
import com.example.examplemod.medical.MedicalBalance;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.trade.ProjectYFenceCatalog;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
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
    /** Positive/consumable effect values: healing, radiation purge, buffs. */
    public static final int EFFECT_GREEN = GlassTheme.TEAL_BRIGHT;
    /** Separator between an effect value and its duration. */
    private static final String SPACER = " • ";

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
    private static final int PROTECTION_PAD = 9;
    private static final int PROTECTION_ICON_SIZE = 14;
    private static final int PROTECTION_VALUE_SIZE = 11;
    /** Row icon markers: 0 = text only, 1 = suit upgrade chevron. */
    private static final int ROW_ICON_NONE = 0;
    private static final int ROW_ICON_UPGRADE = 1;
    private static final int ROW_ICON_SIZE = 10;
    private static final int ROW_ICON_GAP = 4;
    /**
     * One "label — value" row. {@code icon} is {@link #ROW_ICON_NONE} for plain
     * text, or {@link #ROW_ICON_UPGRADE} to lead the label with the STALKER
     * upgrade chevron.
     */
    public record Row(String label, String value, int valueColor, int icon) {
        public Row(String label, String value, int valueColor) {
            this(label, value, valueColor, ROW_ICON_NONE);
        }

        public static Row upgrade(String label, String value, int valueColor) {
            return new Row(label, value, valueColor, ROW_ICON_UPGRADE);
        }
    }

    /** Suit reduction; contamination rows also show their gameplay protection level. */
    public record Protection(ProtectionVisuals type, float fraction, int level) {
        public String percent() {
            return Math.round(fraction * 100.0F) + "%";
        }
    }

    public record Content(ItemStack icon, String title, String category, String description,
                          List<Row> rows, String footer, int footerColor,
                          String actionKey, String actionLabel, List<Protection> protections) {
        public Content {
            icon = icon == null || icon.isEmpty() ? ItemStack.EMPTY : icon.copyWithCount(1);
            title = title == null ? "" : title;
            category = category == null ? "" : category;
            description = description == null ? "" : description;
            rows = rows == null ? List.of() : List.copyOf(rows);
            footer = footer == null ? "" : footer;
            actionKey = actionKey == null ? "" : actionKey;
            actionLabel = actionLabel == null ? "" : actionLabel;
            protections = protections == null ? List.of() : List.copyOf(protections);
        }

        public Content withLeadingRows(List<Row> extra) {
            if (extra == null || extra.isEmpty()) {
                return this;
            }
            List<Row> next = new ArrayList<>(extra.size() + rows.size());
            next.addAll(extra);
            next.addAll(rows);
            return new Content(icon, title, category, description, next, footer, footerColor,
                    actionKey, actionLabel, protections);
        }

        public Content withFooter(String nextFooter, int color) {
            return new Content(icon, title, category, description, rows, nextFooter, color,
                    actionKey, actionLabel, protections);
        }

        public Content withActionHint(String key, String label) {
            return new Content(icon, title, category, description, rows, footer, footerColor,
                    Component.translatable(key).getString(), Component.translatable(label).getString(),
                    protections);
        }
    }

    private GlassHoverCard() {
    }

    public static Content ofItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content(ItemStack.EMPTY, "", "", "", List.of(), "", 0, "", "", List.of());
        }
        List<Row> rows = new ArrayList<>();
        addItemStats(stack, rows);
        String category = categoryOf(stack);
        return new Content(stack, titleOf(stack),
                category.equals("other") ? ""
                        : Component.translatable("ui.examplemod.hover.category." + category).getString(),
                descriptionOf(stack, category), rows, "", 0, "", "", armorProtections(stack));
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
        ArmorProfile armor = ArmorProfile.get(ArmorStats.suitIdOf(stack));
        var unique = com.example.examplemod.compat.tacz.UniqueWeapons.of(stack);
        if (unique != null) {
            rows.add(new Row("Серия", "Уникальное оружие", AMBER));
            rows.add(new Row("Ранг", Component.translatable(unique.rank().titleKey()).getString(), AMBER));
            rows.add(new Row("Обвесы", "Несъёмная комплектация", COLOR_MUTED));
        }
        String module = com.example.examplemod.armor.ArmorModifications.module(stack);
        if (!module.isEmpty()) {
            rows.add(Row.upgrade("Модификация",
                    com.example.examplemod.armor.ArmorModifications.title(module), AMBER));
            rows.add(new Row("Свойство", com.example.examplemod.armor.ArmorModifications.description(module), EFFECT_GREEN));
        }
        if (stack.getItem() instanceof com.example.examplemod.content.MutagenContent.MutagenItem mutagen) {
            rows.add(new Row("Эффект", mutagen.protection() ? "−15% входящего урона" : "+15% скорости", EFFECT_GREEN));
            rows.add(new Row("Действует", "До конца текущего рейда", AMBER));
            rows.add(new Row("Применение", "В рейде · заменяет другой мутаген", COLOR_MUTED));
        }
        if (stack.getItem() instanceof com.example.examplemod.content.ModificationKitContent.KitItem) {
            // The kit explains itself through the description; only where it is
            // opened stays a row, so the card does not read as a spec sheet.
            rows.add(new Row("Использование", "Мастерская убежища", AMBER));
        }
        if (armor != null) {
            rows.add(row("ui.examplemod.hover.class",
                    Component.translatable(armor.suitClass().titleKey()).getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.hover.gear_rank",
                    Component.translatable(armor.rank().titleKey()).getString(), AMBER));
        }
        String caliber = AmmoLabels.of(stack);
        if (!caliber.isBlank()) {
            rows.add(row("ui.examplemod.hover.caliber", caliber, COLOR_TEXT));
        }
        addGunRows(stack, rows);
        AttachmentHoverStats.addRows(stack, rows);
        if (RaidIntelData.hasIntel(stack)) {
            RaidIntelRules.Status status = RaidIntelClient.status(stack);
            rows.add(row("ui.examplemod.intel.data",
                    Component.translatable("ui.examplemod.intel.stash").getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.intel.status",
                    Component.translatable("ui.examplemod.intel.status."
                            + status.name().toLowerCase(Locale.ROOT)).getString(), COLOR_MUTED));
            rows.add(row("ui.examplemod.intel.action",
                    Component.translatable("ui.examplemod.intel.read_hint").getString(), COLOR_MUTED));
        }
        if (stack.getItem() instanceof CaffeineTabletsItem) {
            rows.add(row("ui.examplemod.hover.effect.speed", "+20%", EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.effect_duration",
                    seconds(MedicalBalance.CAFFEINE_SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.use_duration",
                    seconds(MedicalBalance.CAFFEINE_USE_TICKS / 20).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof SyntheticDrinkContent.SyntheticDrinkItem drink) {
            rows.add(row("ui.examplemod.hover.effect.speed",
                    "+" + (SyntheticDrinkContent.SPEED_AMPLIFIER + 1) * 20 + "%", EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.effect_duration",
                    seconds(SyntheticDrinkContent.SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.use_duration",
                    seconds(trimNumber(drink.getUseDuration(stack) / 20.0F)).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof EnergyDrinkContent.EnergyDrinkItem drink) {
            // Field drink: the cheap everyday alternative to caffeine tablets.
            rows.add(row("ui.examplemod.hover.effect.speed",
                    "+" + (EnergyDrinkContent.SPEED_AMPLIFIER + 1) * 20 + "%", EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.effect_duration",
                    seconds(EnergyDrinkContent.SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.use_duration",
                    seconds(trimNumber(drink.getUseDuration(stack) / 20.0F)).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof MedicalItem medical) {
            addMedicalEffects(medical, rows);
            rows.add(row("ui.examplemod.hover.use_duration",
                    seconds(trimNumber(medical.getUseDuration(stack) / 20.0F)).getString(), COLOR_MUTED));
        }
        // Sale value needs no client state: the same static catalog prices the
        // fence payout, so the card always matches what the fence would pay.
        int saleValue = ProjectYFenceCatalog.priceFor(stack);
        if (saleValue > 0) {
            rows.add(row("ui.examplemod.hover.sale", roubles(saleValue), GlassTheme.GOLD));
        }
    }

    /**
     * Positive consumable effects as green value rows instead of a grey
     * prose paragraph. Numbers are read from {@link MedicalBalance}, so the
     * card always matches the real gameplay values.
     */
    private static void addMedicalEffects(MedicalItem medical, List<Row> rows) {
        if (medical.regenTicks() > 0) {
            rows.add(row("ui.examplemod.hover.effect.health",
                    "+" + Math.round(medical.healFraction() * 100.0F) + "%"
                            + SPACER + seconds(medical.regenTicks() / 20).getString(), EFFECT_GREEN));
        } else if (medical.healAmount() > 0) {
            rows.add(row("ui.examplemod.hover.effect.health",
                    "+" + trimNumber(medical.healAmount()), EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 0 && medical.regenTicks() > 0) {
            rows.add(row("ui.examplemod.hover.effect.radiation",
                    "−" + MedicalBalance.MEDKIT_RADIATION_CURE_PER_SECOND + "/"
                            + Component.translatable("ui.examplemod.hover.effect.second").getString(),
                    EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 2) {
            rows.add(row("ui.examplemod.hover.effect.speed",
                    "+20%" + SPACER + seconds(MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS / 20).getString(),
                    EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 3) {
            rows.add(row("ui.examplemod.hover.effect.contamination",
                    "−" + MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND + "/"
                            + Component.translatable("ui.examplemod.hover.effect.second").getString(),
                    EFFECT_GREEN));
        }
    }

    private static Component seconds(Object value) {
        return Component.translatable("ui.examplemod.hover.seconds", value);
    }

    private static String categoryOf(ItemStack stack) {
        if (stack.is(com.example.examplemod.content.ArtefactDetectorContent.OTKLIK.get())) {
            return "device";
        }
        if (IAmmo.getIAmmoOrNull(stack) != null) {
            return "ammo";
        }
        if (IGun.getIGunOrNull(stack) != null) {
            return "weapon";
        }
        if (IAttachment.getIAttachmentOrNull(stack) != null) {
            return "attachment";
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
        var unique = com.example.examplemod.compat.tacz.UniqueWeapons.of(stack);
        if (unique != null) return unique.description();
        if (category.equals("attachment")) {
            return AttachmentHoverStats.descriptionOf(stack);
        }
        // Medical effects read as green stat rows; a grey paragraph would
        // only duplicate them, so the prose description is not shown.
        if (category.equals("medical")) {
            return "";
        }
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
                && content.protections().isEmpty() && content.footer().isEmpty())) {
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
        boolean suit = !content.icon().isEmpty() && ArmorStats.get(ArmorStats.suitIdOf(content.icon())) != null;
        int iconSize = suit ? 52 : ICON_SIZE;
        int headerLeft = content.icon().isEmpty() ? textLeft : textLeft + iconSize + 10;
        int headerWidth = textRight - headerLeft;
        List<String> titleLines = wrapText(font, content.title(), headerWidth, TITLE_SIZE);
        List<String> categoryLines = wrapText(font, suit ? "" : content.category().toUpperCase(Locale.ROOT),
                headerWidth, 7);
        List<String> descriptionLines = wrapText(font, content.description(), headerWidth, TEXT_SIZE);
        int headerHeight = Math.max(content.icon().isEmpty() ? 0 : iconSize,
                titleLines.size() * 13 + categoryLines.size() * 11
                        + (descriptionLines.isEmpty() ? 0 : 6 + descriptionLines.size() * LINE_HEIGHT));
        int innerWidth = textRight - textLeft;
        int labelWidth = 64;
        for (Row row : content.rows()) {
            labelWidth = Math.max(labelWidth, textWidth(font, row.label(), TEXT_SIZE)
                    + (row.icon() == ROW_ICON_NONE ? 0 : ROW_ICON_SIZE + ROW_ICON_GAP));
        }
        labelWidth = Math.min(labelWidth, innerWidth / 2);
        int valueMax = innerWidth - labelWidth - 14;
        List<WrappedRow> rows = new ArrayList<>();
        for (Row row : content.rows()) {
            int labelMax = Math.max(18, labelWidth
                    - (row.icon() == ROW_ICON_NONE ? 0 : ROW_ICON_SIZE + ROW_ICON_GAP));
            List<String> labels = wrapText(font, row.label(), labelMax, TEXT_SIZE);
            List<String> values = wrapText(font, row.value(), valueMax, TEXT_SIZE);
            rows.add(new WrappedRow(row, labels, values,
                    Math.max(1, Math.max(labels.size(), values.size())) * LINE_HEIGHT + 6));
        }
        ProtectionLayout protectionLayout = protectionLayout(font, content.protections(), innerWidth);
        List<String> footerLines = wrapText(font, content.footer(), innerWidth, 7);
        boolean hasAction = !content.actionKey().isBlank() && !content.actionLabel().isBlank();
        int keyWidth = hasAction ? textWidth(font, content.actionKey(), 7) + 10 : 0;
        List<String> actionLines = hasAction
                ? wrapText(font, content.actionLabel(), innerWidth - keyWidth - 7, 7) : List.of();
        boolean hasRows = !content.rows().isEmpty();
        boolean hasFooter = !footerLines.isEmpty() || hasAction;
        int height = PAD_Y * 2 + headerHeight + (hasRows ? 13 : 0)
                + rows.stream().mapToInt(WrappedRow::height).sum()
                + (protectionLayout == null ? 0 : 10 + protectionLayout.height())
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
                GlassTheme.fillRoundRect(modern, textLeft, PAD_Y, textLeft + iconSize,
                        PAD_Y + iconSize, 0x75445154, 4.0F);
                GlassTheme.fillRoundRect(modern, textLeft + 1, PAD_Y + 1, textLeft + iconSize - 1,
                        PAD_Y + iconSize - 1, 0xD21B2528, 3.0F);
                GlassItemIcons.renderModel(graphics, font, content.icon(),
                        textLeft + iconSize / 2, PAD_Y + iconSize / 2, iconSize - 6, iconSize - 6);
                if (ArmorUpgradeIcon.hasModule(content.icon())) {
                    // STALKER mark: the upgraded suit keeps a chevron on its icon.
                    ArmorUpgradeIcon.drawBadge(graphics, textLeft + iconSize, PAD_Y + 1, 11);
                }
            }
            int titleTop = suit ? PAD_Y + Math.max(0, (iconSize - titleLines.size() * 13) / 2) : PAD_Y;
            int y = drawLines(graphics, font, titleLines, headerLeft, titleTop,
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
                int labelLeft = textLeft;
                if (row.row().icon() != ROW_ICON_NONE) {
                    drawRowIcon(graphics, row.row().icon(), textLeft, y);
                    labelLeft += ROW_ICON_SIZE + ROW_ICON_GAP;
                }
                drawLines(graphics, font, row.labels(), labelLeft, y,
                        COLOR_MUTED, TEXT_SIZE, LINE_HEIGHT);
                int valueY = y;
                for (String line : row.values()) {
                    drawText(graphics, font, line, textRight - textWidth(font, line, TEXT_SIZE),
                            valueY, row.row().valueColor(), TEXT_SIZE);
                    valueY += LINE_HEIGHT;
                }
                y += row.height();
            }
            if (protectionLayout != null) {
                y += 10;
                drawProtectionSection(graphics, modern, font, protectionLayout,
                        textLeft, y, innerWidth, accent);
                y += protectionLayout.height();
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

    private record WrappedProtection(Protection protection, List<String> labels, int height) {
    }

    private record ProtectionLayout(List<WrappedProtection> rows, int valueWidth, int height) {
    }

    private static ProtectionLayout protectionLayout(Font font, List<Protection> protections, int width) {
        if (protections.isEmpty()) {
            return null;
        }
        int contentWidth = width - PROTECTION_PAD * 2;
        int valueWidth = protections.stream().mapToInt(protection ->
                textWidth(font, protection.percent(), PROTECTION_VALUE_SIZE)).max().orElse(0);
        int labelWidth = contentWidth - PROTECTION_ICON_SIZE - 9 - valueWidth - 14;
        List<WrappedProtection> rows = new ArrayList<>();
        for (Protection protection : protections) {
            List<String> labels = wrapText(font,
                    protection.type().label, labelWidth, TEXT_SIZE);
            rows.add(new WrappedProtection(protection, labels,
                    Math.max(26, labels.size() * LINE_HEIGHT + 9)
                            + (protection.type() == ProtectionVisuals.BULLET
                            || protection.type() == ProtectionVisuals.BIO ? 22 : 0)));
        }
        int height = PROTECTION_PAD * 2 + rows.stream().mapToInt(WrappedProtection::height).sum();
        return new ProtectionLayout(rows, valueWidth, height);
    }
    private static void drawProtectionSection(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                               ProtectionLayout layout, int left, int top, int width,
                                               int accent) {
        GlassTheme.fillRoundRect(modern, left - 1, top - 1, left + width + 1,
                top + layout.height() + 1, 0x70414B4D, 4.0F);
        GlassTheme.fillRoundRect(modern, left, top, left + width, top + layout.height(),
                0xC4182023, 3.0F);
        int contentLeft = left + PROTECTION_PAD;
        int contentRight = left + width - PROTECTION_PAD;
        int labelLeft = contentLeft + PROTECTION_ICON_SIZE + 9;
        int meterRight = contentRight - layout.valueWidth() - 14;
        int y = top + PROTECTION_PAD;
        for (WrappedProtection row : layout.rows()) {
            int rowTop = y;
            ProtectionVisuals type = row.protection().type();
            if (type == ProtectionVisuals.BULLET || type == ProtectionVisuals.BIO) {
                drawText(graphics, font, type == ProtectionVisuals.BULLET
                        ? "ФИЗИЧЕСКАЯ ЗАЩИТА" : "АНОМАЛЬНЫЕ ВОЗДЕЙСТВИЯ",
                        contentLeft, y + 2, COLOR_MUTED, 7);
                y += 22;
            }
            type.draw(graphics, contentLeft, y + 1, PROTECTION_ICON_SIZE);
            int meterTop = drawLines(graphics, font, row.labels(), labelLeft, y,
                    COLOR_TEXT, TEXT_SIZE, LINE_HEIGHT) + 1;
            FieldHudArt.meter(modern, labelLeft, meterTop, meterRight - labelLeft, 4,
                    row.protection().fraction(), type.color);
            String value = row.protection().percent();
            drawText(graphics, font, value,
                    contentRight - textWidth(font, value, PROTECTION_VALUE_SIZE), y + 2,
                    COLOR_TEXT, PROTECTION_VALUE_SIZE);
            y = rowTop + row.height();
        }
    }

    private static int drawLines(GuiGraphics graphics, Font font, List<String> lines,
                                 int x, int y, int color, int size, int lineHeight) {
        for (String line : lines) {
            drawText(graphics, font, line, x, y, color, size);
            y += lineHeight;
        }
        return y;
    }

    private static List<Protection> armorProtections(ItemStack stack) {
        // Show the numbers the suit actually has with its module fitted, not the bare table.
        ArmorStats stats = com.example.examplemod.armor.ArmorModifications.adjusted(
                com.example.examplemod.armor.ArmorModifications.module(stack),
                ArmorStats.get(ArmorStats.suitIdOf(stack)));
        if (stats == null) {
            return List.of();
        }
        List<Protection> protections = new ArrayList<>();
        for (ProtectionVisuals type : ProtectionVisuals.values()) {
            float fraction = type.fraction(stats);
            boolean channel = type != ProtectionVisuals.BULLET && type != ProtectionVisuals.RUPTURE
                    && type != ProtectionVisuals.ELECTRIC;
            protections.add(new Protection(type, fraction, channel ? ArmorStats.protectionLevel(fraction) : -1));
        }
        return List.copyOf(protections);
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

    /** Leading mark for a row; only the suit upgrade chevron exists for now. */
    private static void drawRowIcon(GuiGraphics graphics, int icon, int x, int y) {
        if (icon == ROW_ICON_UPGRADE) {
            // Center the 10 px glyph on the 8 px label line.
            ArmorUpgradeIcon.draw(graphics, x, y + 1, ROW_ICON_SIZE, AMBER);
        }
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
