package com.example.examplemod.client;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.compat.tacz.AttachmentHoverStats;
import com.example.examplemod.compat.tacz.GunHoverStats;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.inventory.InventoryOpenableItem;
import com.example.examplemod.inventory.NvgProfile;
import com.example.examplemod.inventory.ProjectYNvgStorage;
import com.example.examplemod.content.food.EnergyDrinkContent;
import com.example.examplemod.discovery.RaidIntelRules;
import com.example.examplemod.medical.CaffeineTabletsItem;
import com.example.examplemod.medical.MedicalBalance;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.pda.ProjectYQuestDirector;
import com.example.examplemod.trade.ProjectYFenceCatalog;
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
    public static final int POSITIVE_COLOR = 0xFF76CFA8;
    public static final int NEGATIVE_COLOR = 0xFFD47266;
    /** Separator between an effect value and its duration. */
    private static final String SPACER = " • ";

    private static final int COLOR_BODY = 0xF0141B1E;
    private static final int COLOR_BORDER = 0x9A485659;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int CARD_WIDTH = 264;
    /** Weapons get a wider card with a frameless model banner and a larger title. */
    private static final int WEAPON_CARD_WIDTH = 304;
    private static final int WEAPON_ICON_HEIGHT = 72;
    private static final int WEAPON_ICON_GAP = 10;
    private static final int WEAPON_TITLE_SIZE = 15;
    private static final int WEAPON_TITLE_LINE = 19;
    private static final int PAD_X = 13;
    private static final int PAD_Y = 12;
    private static final int ICON_SIZE = 44;
    private static final int TITLE_SIZE = 11;
    private static final int SUBTITLE_SIZE = 7;
    private static final int TEXT_SIZE = 8;
    private static final int LINE_HEIGHT = 11;
    private static final int SECTION_GAP = 10;
    private static final int ROW_GAP = 6;
    private static final int PROTECTION_PAD = 9;
    private static final int PROTECTION_ICON_SIZE = 14;
    private static final int PROTECTION_VALUE_SIZE = 11;
    /** Row icon markers: 0 = text only, 1 = suit upgrade chevron. */
    private static final int ROW_ICON_NONE = 0;
    private static final int ROW_ICON_UPGRADE = 1;
    private static final int ROW_ICON_SIZE = 10;
    private static final int ROW_ICON_GAP = 4;

    public enum Tone {
        NEUTRAL,
        POSITIVE,
        NEGATIVE,
        ACCENT
    }

    /**
     * Discrete artefact tier (1..3) and brightness grade (0..4, or -1 for containers).
     */
    public record ArtefactGrade(int tier, int brightness) {
    }

    /**
     * One "label — value" row. {@code icon} is {@link #ROW_ICON_NONE} for plain
     * text, or {@link #ROW_ICON_UPGRADE} to lead the label with the STALKER
     * upgrade chevron.
     */
    public record Row(String label, String value, int valueColor, int icon, Tone tone) {
        public Row(String label, String value, int valueColor) {
            this(label, value, valueColor, ROW_ICON_NONE, inferTone(valueColor));
        }

        public Row(String label, String value, int valueColor, int icon) {
            this(label, value, valueColor, icon, inferTone(valueColor));
        }

        public static Row of(String label, String value, int valueColor, Tone tone) {
            return new Row(label, value, valueColor, ROW_ICON_NONE, tone);
        }

        public static Row upgrade(String label, String value, int valueColor) {
            return new Row(label, value, valueColor, ROW_ICON_UPGRADE, Tone.ACCENT);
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
                          String actionKey, String actionLabel, List<Protection> protections,
                          String subtitle, Tone subtitleTone, ArtefactGrade grade, Row saleRow) {
        public Content(ItemStack icon, String title, String category, String description,
                       List<Row> rows, String footer, int footerColor,
                       String actionKey, String actionLabel, List<Protection> protections) {
            this(icon, title, category, description, rows, footer, footerColor,
                    actionKey, actionLabel, protections, "", Tone.NEUTRAL, null, null);
        }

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
            subtitle = subtitle == null ? "" : subtitle;
            subtitleTone = subtitleTone == null ? Tone.NEUTRAL : subtitleTone;
        }

        public Content withLeadingRows(List<Row> extra) {
            if (extra == null || extra.isEmpty()) {
                return this;
            }
            List<Row> next = new ArrayList<>(extra.size() + rows.size());
            next.addAll(extra);
            next.addAll(rows);
            return new Content(icon, title, category, description, next, footer, footerColor,
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow);
        }

        public Content withFooter(String nextFooter, int color) {
            return new Content(icon, title, category, description, rows, nextFooter, color,
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow);
        }

        public Content withActionHint(String key, String label) {
            return new Content(icon, title, category, description, rows, footer, footerColor,
                    Component.translatable(key).getString(), Component.translatable(label).getString(),
                    protections, subtitle, subtitleTone, grade, saleRow);
        }
    }

    private GlassHoverCard() {
    }

    private static Tone inferTone(int color) {
        if (color == POSITIVE_COLOR || color == EFFECT_GREEN || color == TEAL) {
            return Tone.POSITIVE;
        }
        if (color == NEGATIVE_COLOR || color == GlassTheme.DANGER) {
            return Tone.NEGATIVE;
        }
        if (color == AMBER || color == FieldInventoryTheme.ACCENT || color == GlassTheme.GOLD) {
            return Tone.ACCENT;
        }
        return Tone.NEUTRAL;
    }

    public static Content ofItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content(ItemStack.EMPTY, "", "", "", List.of(), "", 0, "", "", List.of());
        }
        String category = categoryOf(stack);
        String categoryLabel = categoryLabelOf(stack, category);
        Subtitle subtitle = headerSubtitle(stack, category, categoryLabel, true);
        List<Row> rows = new ArrayList<>();
        addItemStats(stack, rows, false, !subtitle.absorbedLootType());
        ArtefactGrade grade = ArtefactPresentation.grade(stack);
        int saleValue = ProjectYFenceCatalog.priceFor(stack);
        Row saleRow = saleValue > 0
                ? Row.of(Component.translatable("ui.examplemod.hover.sale").getString(),
                        roubles(saleValue), AMBER, Tone.ACCENT)
                : null;
        return new Content(stack, titleOf(stack), categoryLabel,
                descriptionOf(stack, category), rows, "", 0, "", "", armorProtections(stack),
                subtitle.text(), subtitle.tone(), grade, saleRow);
    }

    /**
     * Item card without the stat rows, for the trader preview of goods that
     * are neither weapons nor consumables: such a card must not read as a
     * specification sheet. What is being bought and on which terms is told
     * by the offer rows (price, stock, rank) instead. Weapons and
     * consumables go through {@link #ofTraderItem(ItemStack)} and keep their
     * combat stats and gameplay effects.
     */
    public static Content ofItemNoStats(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content(ItemStack.EMPTY, "", "", "", List.of(), "", 0, "", "", List.of());
        }
        List<Row> rows = new ArrayList<>();
        String category = categoryOf(stack);
        String categoryLabel = categoryLabelOf(stack, category);
        Subtitle subtitle = headerSubtitle(stack, category, categoryLabel, false);
        return new Content(stack, titleOf(stack), categoryLabel,
                descriptionOf(stack, category), rows, "", 0, "", "", armorProtections(stack),
                subtitle.text(), subtitle.tone(), null, null);
    }

    /**
     * Trader preview card: most ordinary goods stay without stat rows, but a
     * weapon shows its combat stats, because a gun is chosen by caliber,
     * damage and handling, not by the offer terms alone. Consumables also
     * show their gameplay effects (healing, radiation, speed, use duration),
     * the same rows the inventory card shows, since those numbers are what
     * the buyer actually pays for. Whether the item is on the contract is
     * shown by the "КОНТРАКТ" badge in the header and the star on the item
     * cell, so the rows themselves lead with the weapon, artefact and
     * consumable details.
     */
    public static Content ofTraderItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new Content(ItemStack.EMPTY, "", "", "", List.of(), "", 0, "", "", List.of());
        }
        List<Row> rows = new ArrayList<>();
        if (IGun.getIGunOrNull(stack) != null) {
            GunHoverStats.addRows(stack, rows);
        }
        ArtefactPresentation.addRows(stack, rows);
        addConsumableEffects(stack, rows);
        String category = categoryOf(stack);
        String categoryLabel = categoryLabelOf(stack, category);
        Subtitle subtitle = headerSubtitle(stack, category, categoryLabel, true);
        ArtefactGrade grade = ArtefactPresentation.grade(stack);
        return new Content(stack, titleOf(stack), categoryLabel,
                descriptionOf(stack, category), rows, "", 0, "", "", armorProtections(stack),
                subtitle.text(), subtitle.tone(), grade, null);
    }

    private record Subtitle(String text, Tone tone, boolean absorbedLootType) {
    }

    private static Subtitle headerSubtitle(ItemStack stack, String category, String categoryLabel,
                                           boolean includeSpecs) {
        boolean contractNeeded = ContractItemMarker.needed(stack);
        boolean suit = ArmorStats.get(ArmorStats.suitIdOf(stack)) != null;
        if (suit) {
            ArmorProfile armor = ArmorProfile.get(ArmorStats.suitIdOf(stack));
            if (armor != null) {
                String text = Component.translatable(armor.suitClass().titleKey()).getString()
                        + " · " + Component.translatable(armor.rank().titleKey()).getString();
                return new Subtitle(text.toUpperCase(Locale.ROOT), Tone.NEUTRAL, false);
            }
            return new Subtitle("", Tone.NEUTRAL, false);
        }
        List<String> parts = new ArrayList<>();
        Tone tone = Tone.NEUTRAL;
        boolean absorbedLoot = false;
        if (contractNeeded) {
            parts.add(Component.translatable("ui.examplemod.hover.contract").getString()
                    .toUpperCase(Locale.ROOT));
            tone = Tone.ACCENT;
        }
        if (!categoryLabel.isBlank() && !(contractNeeded && category.equals("quest"))) {
            parts.add(categoryLabel.toUpperCase(Locale.ROOT));
            if (!contractNeeded && category.equals("artefact")) {
                tone = Tone.POSITIVE;
            } else if (category.equals("quest")) {
                tone = Tone.ACCENT;
            }
        }
        if (parts.isEmpty() && stack.getItem() instanceof TradeLootContent.LootItem loot && !loot.categories().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (TradeLootContent.LootCategory lootCategory : TradeLootContent.LootCategory.values()) {
                if (loot.categories().contains(lootCategory)) {
                    names.add(Component.translatable("pda.examplemod.contract.category." + lootCategory.id())
                            .getString().toUpperCase(Locale.ROOT));
                }
            }
            if (!names.isEmpty()) {
                parts.add(String.join(", ", names));
                absorbedLoot = true;
            }
        }
        if (includeSpecs) {
            String attachmentMeta = AttachmentHoverStats.headerMeta(stack);
            if (!attachmentMeta.isBlank()) {
                parts.add(attachmentMeta.toUpperCase(Locale.ROOT));
            }
            var unique = com.example.examplemod.compat.tacz.UniqueWeapons.of(stack);
            if (unique != null) {
                parts.add("УНИКАЛЬНОЕ");
                parts.add(Component.translatable(unique.rank().titleKey()).getString()
                        .toUpperCase(Locale.ROOT));
                tone = Tone.ACCENT;
            }
        }
        return new Subtitle(String.join(" · ", parts), tone, absorbedLoot);
    }

    public static String titleOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        String title = ChatFormatting.stripFormatting(stack.getHoverName().getString());
        return title == null || title.isBlank() ? stack.getItem().toString() : title;
    }

    public static void addItemStats(ItemStack stack, List<Row> rows) {
        addItemStats(stack, rows, true, true);
    }

    private static void addItemStats(ItemStack stack, List<Row> rows, boolean includeSale,
                                     boolean includeLootType) {
        if (stack == null || stack.isEmpty() || rows == null) {
            return;
        }
        ArtefactPresentation.addRows(stack, rows);
        ArmorProfile armor = ArmorProfile.get(ArmorStats.suitIdOf(stack));
        if (stack.getItem() instanceof InventoryOpenableItem) {
            String key = stack.getDescriptionId();
            if (I18n.exists(key + ".opening")) rows.add(Row.of(
                    Component.translatable("ui.examplemod.hover.opening").getString(),
                    Component.translatable(key + ".opening").getString(), AMBER, Tone.ACCENT));
            if (I18n.exists(key + ".condition")) rows.add(new Row(
                    Component.translatable("ui.examplemod.hover.condition").getString(),
                    Component.translatable(key + ".condition").getString(), COLOR_MUTED));
        }
        if (includeLootType && stack.getItem() instanceof TradeLootContent.LootItem loot && !loot.categories().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (TradeLootContent.LootCategory category : TradeLootContent.LootCategory.values()) {
                if (loot.categories().contains(category)) {
                    names.add(Component.translatable(
                            "pda.examplemod.contract.category." + category.id()).getString());
                }
            }
            rows.add(new Row(Component.translatable("ui.examplemod.hover.loot_type").getString(),
                    String.join(", ", names), COLOR_TEXT));
        }
        var unique = com.example.examplemod.compat.tacz.UniqueWeapons.of(stack);
        if (unique != null) {
            rows.add(new Row("Обвесы", "Несъёмная комплектация", COLOR_MUTED));
        }
        String module = com.example.examplemod.armor.ArmorModifications.module(stack);
        if (!module.isEmpty() && com.example.examplemod.armor.ArmorProgression.profile(stack) == null) {
            rows.add(Row.upgrade("Модификация",
                    com.example.examplemod.armor.ArmorModifications.title(module), AMBER));
            rows.add(Row.of("Свойство", com.example.examplemod.armor.ArmorModifications.description(module),
                    POSITIVE_COLOR, Tone.POSITIVE));
        }
        var progressionProfile = com.example.examplemod.armor.ArmorProgression.profile(stack);
        if (progressionProfile != null) {
            var progress = com.example.examplemod.armor.ArmorProgression.state(stack);
            float speed = com.example.examplemod.armor.ArmorProgression.speedBonus(progressionProfile, progress);
            float healing = com.example.examplemod.armor.ArmorProgression.healingBonus(progressionProfile, progress);
            if (speed > 0) rows.add(Row.of("Подвижность", "+" + Math.round(speed * 100) + "%",
                    POSITIVE_COLOR, Tone.POSITIVE));
            if (healing > 0) rows.add(Row.of("Лечение", "+" + Math.round(healing * 100) + "%",
                    POSITIVE_COLOR, Tone.POSITIVE));
        }
        if (stack.getItem() instanceof com.example.examplemod.content.MutagenContent.MutagenItem mutagen) {
            rows.add(Row.of("Эффект", mutagen.protection() ? "−15% входящего урона" : "+15% скорости",
                    POSITIVE_COLOR, Tone.POSITIVE));
            rows.add(Row.of("Действует", "До конца текущего рейда", AMBER, Tone.ACCENT));
            rows.add(new Row("Применение", "В рейде · заменяет другой мутаген", COLOR_MUTED));
        }
        if (stack.getItem() instanceof com.example.examplemod.content.ModificationKitContent.KitItem) {
            // The kit explains itself through the description; only where it is
            // opened stays a row, so the card does not read as a spec sheet.
            rows.add(Row.of("Использование", "Мастерская убежища", AMBER, Tone.ACCENT));
        }
        if (armor != null && includeSale) {
            // Keep class and rank rows only for raw addItemStats callers; card headers render them as chips.
            rows.add(row("ui.examplemod.hover.class",
                    Component.translatable(armor.suitClass().titleKey()).getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.hover.gear_rank",
                    Component.translatable(armor.rank().titleKey()).getString(), AMBER));
        }
        if (ArmorConditionDisplay.applies(stack)) {
            int percent = ArmorConditionDisplay.percent(stack);
            Tone tone = percent <= 35 ? Tone.NEGATIVE : percent <= 70 ? Tone.ACCENT : Tone.POSITIVE;
            rows.add(Row.of(Component.translatable("ui.examplemod.hover.durability").getString(),
                    percent + "%", ArmorConditionDisplay.color(percent), tone));
        }
        NvgProfile nvgProfile = ProjectYNvgStorage.profileOf(stack);
        if (nvgProfile != null) {
            rows.add(row("ui.examplemod.hover.nvg_generation",
                    Component.translatable(nvgProfile.generationKey()).getString(), AMBER));
            rows.add(row("ui.examplemod.hover.nvg_spectrum",
                    Component.translatable(nvgProfile.spectrumKey()).getString(), AMBER));
            rows.add(row("ui.examplemod.hover.slot",
                    Component.translatable("ui.examplemod.hover.slot.nvg").getString(), COLOR_TEXT));
            rows.add(row("ui.examplemod.hover.key", ProjectYNvgClient.toggleKeyLabel(), COLOR_MUTED));
        }
        String caliber = AmmoLabels.of(stack);
        if (!caliber.isBlank()) {
            rows.add(row("ui.examplemod.hover.caliber", caliber, COLOR_TEXT));
        }
        GunHoverStats.addRows(stack, rows);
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
        addConsumableEffects(stack, rows);
        if (includeSale) {
            // Sale value needs no client state: the same static catalog prices the
            // fence payout, so the card always matches what the fence would pay.
            int saleValue = ProjectYFenceCatalog.priceFor(stack);
            if (saleValue > 0) {
                rows.add(row("ui.examplemod.hover.sale", roubles(saleValue), GlassTheme.GOLD));
            }
        }
    }

    /**
     * Gameplay effects of ordinary consumables (caffeine tablets, energy
     * drinks, medical items): healing, radiation, speed and use duration.
     * Shared by the inventory card and the trader card so both show the
     * same rows for the same item.
     */
    private static void addConsumableEffects(ItemStack stack, List<Row> rows) {
        if (stack.getItem() instanceof CaffeineTabletsItem) {
            rows.add(row("ui.examplemod.hover.effect.speed", "+20%", EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.effect_duration",
                    seconds(MedicalBalance.CAFFEINE_SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.use_duration",
                    seconds(MedicalBalance.CAFFEINE_USE_TICKS / 20).getString(), COLOR_MUTED));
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
    }

    /**
     * Positive consumable effects as green value rows instead of a grey
     * prose paragraph. Numbers are read from {@link MedicalBalance}, so the
     * card always matches the real gameplay values.
     */
    private static void addMedicalEffects(MedicalItem medical, List<Row> rows) {
        if (medical instanceof com.example.examplemod.medical.InfectionTabletItem tablet) {
            var spec = tablet.spec();
            if (spec.detoxType() != null && spec.detoxUnits() > 0 && spec.detoxDurationTicks() > 0) {
                String labelKey = switch (spec.detoxType()) {
                    case BIO -> "ui.examplemod.hover.infection.bio";
                    case THERMAL -> "ui.examplemod.hover.infection.thermal";
                    case RADIATION -> "ui.examplemod.hover.effect.radiation";
                    case PSI -> "ui.examplemod.hover.infection.psi";
                };
                rows.add(row(labelKey,
                        "−" + spec.detoxUnits() + SPACER + seconds(spec.detoxDurationTicks() / 20).getString(),
                        EFFECT_GREEN));
            }
            if (spec.toxicityDose() > 0) {
                rows.add(row("ui.examplemod.hover.effect.toxicity",
                        "+" + spec.toxicityDose(), GlassTheme.DANGER));
            }
            if (spec.slownessTicks() > 0) {
                rows.add(row("ui.examplemod.hover.effect.slowness",
                        seconds(spec.slownessTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (spec.weaknessTicks() > 0) {
                rows.add(row("ui.examplemod.hover.effect.weakness",
                        seconds(spec.weaknessTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (spec.nauseaTicks() > 0) {
                rows.add(row("ui.examplemod.hover.effect.nausea",
                        seconds(spec.nauseaTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (medical.hungerPercent() > 0) {
                rows.add(row("ui.examplemod.hover.effect.hunger",
                        "−" + medical.hungerPercent() + "%", GlassTheme.DANGER));
            }
            return;
        }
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
            // The scientific course clears bio and radiation at the same rate.
            // Psi is not treated by this kit, so it is not listed.
            String cureRate = "−" + MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND + "/"
                    + Component.translatable("ui.examplemod.hover.effect.second").getString();
            rows.add(row("ui.examplemod.hover.effect.bio", cureRate, EFFECT_GREEN));
            rows.add(row("ui.examplemod.hover.effect.radiation", cureRate, EFFECT_GREEN));
        }
    }

    private static Component seconds(Object value) {
        return Component.translatable("ui.examplemod.hover.seconds", value);
    }

    private static String categoryOf(ItemStack stack) {
        // Quest-bound stacks read as quest items wherever they lie: the tag
        // survives pickup and is the only marker the server sends.
        if (ProjectYQuestDirector.isQuestBound(stack)) {
            return "quest";
        }
        if (com.example.examplemod.content.ArtefactDetectorContent.isAnyDetector(stack)
                || ProjectYNvgStorage.isNvg(stack)
                || stack.getItem() instanceof com.example.examplemod.content.artefact.ArtefactContainerItem) {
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
        if (stack.getItem() instanceof com.example.examplemod.content.artefact.ArtefactItem) return "artefact";
        return stack.isEdible() ? "food" : "other";
    }

    private static String categoryLabelOf(ItemStack stack, String category) {
        if (category.equals("other")) {
            return "";
        }
        if (category.equals("weapon")) {
            // Players read the class (Пистолет, Винтовка) faster than the whole group.
            String gunClass = GunHoverStats.categoryOf(stack);
            if (!gunClass.isBlank()) {
                return gunClass;
            }
        }
        return Component.translatable("ui.examplemod.hover.category." + category).getString();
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
        draw(graphics, modern, font, content, mouseX, mouseY,
                clampLeft, clampTop, clampRight, clampBottom, accent, accentSoft, false);
    }

    /** Inventory, trade and fence opt into the shared matte field material. */
    public static void drawField(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                 Content content, double mouseX, double mouseY,
                                 int clampLeft, int clampTop, int clampRight, int clampBottom,
                                 int accent, int accentSoft) {
        draw(graphics, modern, font, content, mouseX, mouseY,
                clampLeft, clampTop, clampRight, clampBottom, accent, accentSoft, true);
    }

    private static void draw(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                              Content content, double mouseX, double mouseY,
                              int clampLeft, int clampTop, int clampRight, int clampBottom,
                              int accent, int accentSoft, boolean fieldMaterial) {
        if (content == null || (content.title().isBlank() && content.rows().isEmpty()
                && content.protections().isEmpty() && content.footer().isEmpty()
                && content.saleRow() == null && content.grade() == null)) {
            return;
        }
        int availableWidth = clampRight - clampLeft - 16;
        int availableHeight = clampBottom - clampTop - 16;
        if (availableWidth < 120 || availableHeight <= 0) {
            return;
        }
        boolean weapon = !content.icon().isEmpty() && IGun.getIGunOrNull(content.icon()) != null;
        int width = Math.min(weapon ? WEAPON_CARD_WIDTH : CARD_WIDTH, availableWidth);
        int textLeft = PAD_X;
        int textRight = width - PAD_X;
        int innerWidth = textRight - textLeft;
        boolean suit = !content.icon().isEmpty() && ArmorStats.get(ArmorStats.suitIdOf(content.icon())) != null;
        int iconSize = suit ? 52 : ICON_SIZE;
        int headerLeft = content.icon().isEmpty() || weapon ? textLeft : textLeft + iconSize + 10;
        int headerWidth = textRight - headerLeft;
        int titleSize = weapon ? WEAPON_TITLE_SIZE : TITLE_SIZE;
        int titleLine = weapon ? WEAPON_TITLE_LINE : 13;
        List<String> titleLines = wrapText(font, content.title(), headerWidth, titleSize);
        String subtitle = content.subtitle();
        if (subtitle.isBlank() && !content.category().isBlank() && !suit) {
            subtitle = content.category().toUpperCase(Locale.ROOT);
        }
        List<String> subtitleLines = wrapText(font, subtitle, headerWidth, SUBTITLE_SIZE);
        int headerTextHeight = titleLines.size() * titleLine
                + (subtitleLines.isEmpty() ? 0 : 2 + subtitleLines.size() * 10);
        int headerHeight;
        if (weapon) {
            headerHeight = (content.icon().isEmpty() ? 0 : WEAPON_ICON_HEIGHT + WEAPON_ICON_GAP)
                    + headerTextHeight;
        } else {
            headerHeight = Math.max(content.icon().isEmpty() ? 0 : iconSize, headerTextHeight);
        }

        // Full-width description directly on the matte surface below the header.
        List<String> descriptionLines = wrapText(font, content.description(), innerWidth, TEXT_SIZE);
        int descHeight = descriptionLines.isEmpty()
                ? 0 : (descriptionLines.size() - 1) * LINE_HEIGHT + TEXT_SIZE;

        ArtefactGrade grade = content.grade();
        int gradeHeight = grade == null ? 0 : 11;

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
            int lines = Math.max(1, Math.max(labels.size(), values.size()));
            int rowHeight = (lines - 1) * LINE_HEIGHT + TEXT_SIZE;
            rows.add(new WrappedRow(row, labels, values, lines, rowHeight));
        }
        int rowsHeight = 0;
        for (int i = 0; i < rows.size(); i++) {
            rowsHeight += rows.get(i).height();
            if (i < rows.size() - 1) {
                rowsHeight += ROW_GAP;
            }
        }

        ProtectionLayout protectionLayout = protectionLayout(font, content.protections(), innerWidth);
        Row saleRow = content.saleRow();
        int saleHeight = saleRow == null ? 0 : TEXT_SIZE;

        List<String> footerLines = wrapText(font, content.footer(), innerWidth, 7);
        boolean hasAction = !content.actionKey().isBlank() && !content.actionLabel().isBlank();
        int keyWidth = hasAction ? textWidth(font, content.actionKey(), 7) + 10 : 0;
        List<String> actionLines = hasAction
                ? wrapText(font, content.actionLabel(), innerWidth - keyWidth - 7, 7) : List.of();
        boolean hasFooter = !footerLines.isEmpty() || hasAction;

        int height = PAD_Y * 2 + headerHeight
                + (descHeight > 0 ? SECTION_GAP + descHeight : 0)
                + (gradeHeight > 0 ? SECTION_GAP + gradeHeight : 0)
                + (rowsHeight > 0 ? SECTION_GAP + rowsHeight : 0)
                + (protectionLayout != null ? SECTION_GAP + protectionLayout.height() : 0)
                + (saleHeight > 0 ? (SECTION_GAP + 3) + saleHeight : 0)
                + (hasFooter ? SECTION_GAP + (footerLines.isEmpty() ? 0 : footerLines.size() * LINE_HEIGHT) : 0)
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
            if (fieldMaterial) {
                FieldInventoryTheme.panel(graphics, modern, 0, 0, width, height);
            } else {
                GlassTheme.fillRoundRect(modern, -3, 3, width + 3, height + 5, 0x30000000, 9.0F);
                GlassTheme.fillRoundRect(modern, -1, -1, width + 1, height + 1, COLOR_BORDER, 7.0F);
                GlassTheme.fillRoundRect(modern, 0, 0, width, height, COLOR_BODY, 6.0F);
            }
            if (!content.icon().isEmpty()) {
                if (weapon) {
                    GlassItemIcons.renderModel(graphics, font, content.icon(),
                            width / 2, PAD_Y + WEAPON_ICON_HEIGHT / 2,
                            innerWidth, WEAPON_ICON_HEIGHT);
                } else {
                    // Icon sits directly on the card surface without an inner cell border.
                    GlassItemIcons.renderModel(graphics, font, content.icon(),
                            textLeft + iconSize / 2, PAD_Y + iconSize / 2, iconSize, iconSize,
                            !ArmorConditionDisplay.applies(content.icon()));
                    if (ArmorUpgradeIcon.hasModule(content.icon())) {
                        ArmorUpgradeIcon.drawBadge(graphics, textLeft + iconSize, PAD_Y + 1, 11);
                    }
                }
            }
            int titleTop;
            if (weapon) {
                titleTop = PAD_Y + (content.icon().isEmpty() ? 0 : WEAPON_ICON_HEIGHT + WEAPON_ICON_GAP);
            } else if (!content.icon().isEmpty()) {
                titleTop = PAD_Y + Math.max(0, (iconSize - headerTextHeight) / 2);
            } else {
                titleTop = PAD_Y;
            }
            int headerY = drawLines(graphics, font, titleLines, headerLeft, titleTop,
                    COLOR_TEXT, titleSize, titleLine);
            if (!subtitleLines.isEmpty()) {
                int subtitleColor = switch (content.subtitleTone()) {
                    case POSITIVE -> 0xFF7FA89E;
                    case NEGATIVE -> NEGATIVE_COLOR;
                    case ACCENT -> accent;
                    case NEUTRAL -> COLOR_MUTED;
                };
                drawLines(graphics, font, subtitleLines, headerLeft, headerY + 2,
                        subtitleColor, SUBTITLE_SIZE, 10);
            }

            int y = PAD_Y + headerHeight;
            if (descHeight > 0) {
                y += SECTION_GAP;
                drawLines(graphics, font, descriptionLines, textLeft, y,
                        0xFFC5CECC, TEXT_SIZE, LINE_HEIGHT);
                y += descHeight;
            }
            if (grade != null) {
                y += SECTION_GAP;
                drawArtefactGrade(graphics, modern, font, grade, textLeft, y, textRight, accent);
                y += gradeHeight;
            }
            if (!rows.isEmpty()) {
                y += SECTION_GAP;
                for (int i = 0; i < rows.size(); i++) {
                    WrappedRow wr = rows.get(i);
                    Row row = wr.row();
                    int labelLeft = textLeft;
                    if (row.icon() != ROW_ICON_NONE) {
                        drawRowIcon(graphics, row.icon(), textLeft, y,
                                fieldMaterial ? FieldInventoryTheme.ACCENT : AMBER);
                        labelLeft += ROW_ICON_SIZE + ROW_ICON_GAP;
                    }
                    drawLines(graphics, font, wr.labels(), labelLeft, y, COLOR_MUTED, TEXT_SIZE, LINE_HEIGHT);
                    int valueY = y;
                    int valueColor = resolvedValueColor(row, accent, fieldMaterial);
                    for (String line : wr.values()) {
                        drawText(graphics, font, line, textRight - textWidth(font, line, TEXT_SIZE),
                                valueY, valueColor, TEXT_SIZE);
                        valueY += LINE_HEIGHT;
                    }
                    y += wr.height();
                    if (i < rows.size() - 1) {
                        y += ROW_GAP;
                    }
                }
            }
            if (protectionLayout != null) {
                y += SECTION_GAP;
                drawProtectionSection(graphics, modern, font, protectionLayout,
                        textLeft, y, innerWidth, accent, fieldMaterial);
                y += protectionLayout.height();
            }
            if (saleRow != null) {
                y += SECTION_GAP + 3;
                drawText(graphics, font, saleRow.label(), textLeft, y, COLOR_MUTED, TEXT_SIZE);
                int priceColor = fieldMaterial && saleRow.valueColor() == AMBER
                        ? FieldInventoryTheme.ACCENT : saleRow.valueColor();
                drawText(graphics, font, saleRow.value(),
                        textRight - textWidth(font, saleRow.value(), TEXT_SIZE),
                        y, priceColor, TEXT_SIZE);
                y += saleHeight;
            }
            if (hasFooter) {
                y += SECTION_GAP;
                if (!footerLines.isEmpty()) {
                    y = drawLines(graphics, font, footerLines, textLeft, y,
                            fieldMaterial && content.footerColor() == AMBER
                                    ? FieldInventoryTheme.ACCENT : content.footerColor(), 7, LINE_HEIGHT);
                }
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

    private static void drawArtefactGrade(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          ArtefactGrade grade, int left, int top, int right, int accent) {
        String tierLabel = Component.translatable("artefact.examplemod.tier").getString()
                .toUpperCase(Locale.ROOT);
        drawText(graphics, font, tierLabel, left, top + 2, COLOR_MUTED, SUBTITLE_SIZE);
        int tickX = left + textWidth(font, tierLabel, SUBTITLE_SIZE) + 6;
        int tierCount = Math.max(1, Math.min(3, grade.tier()));
        for (int i = 0; i < tierCount; i++) {
            GlassTheme.fillRoundRect(modern, tickX, top + 1, tickX + 2, top + 10, accent, 0.8F);
            tickX += 4;
        }
        if (grade.brightness() < 0) {
            return;
        }
        int lit = Math.max(1, Math.min(5, grade.brightness() + 1));
        int tickW = 4;
        int tickGap = 2;
        int pipsWidth = 5 * tickW + 4 * tickGap;
        int pipsLeft = right - pipsWidth;
        String brightLabel = Component.translatable("artefact.examplemod.brightness").getString()
                .toUpperCase(Locale.ROOT);
        drawText(graphics, font, brightLabel,
                pipsLeft - 6 - textWidth(font, brightLabel, SUBTITLE_SIZE),
                top + 2, COLOR_MUTED, SUBTITLE_SIZE);
        int litColor = grade.brightness() >= 4 ? 0xFFFFC566
                : grade.brightness() >= 3 ? AMBER : accent;
        if (grade.brightness() >= 4) {
            GlassTheme.fillRoundRect(modern, pipsLeft - 2, top - 1, right + 2, top + 12,
                    0x2EFFAF32, 3.0F);
        }
        for (int i = 0; i < 5; i++) {
            int x = pipsLeft + i * (tickW + tickGap);
            int color = i < lit ? litColor : 0x3C5A6669;
            GlassTheme.fillRoundRect(modern, x, top + 1, x + tickW, top + 10, color, 1.2F);
        }
    }

    private record WrappedRow(Row row, List<String> labels, List<String> values, int lines, int height) {
    }

    private static int resolvedValueColor(Row row, int accent, boolean fieldMaterial) {
        if (row.tone() == Tone.POSITIVE) {
            return POSITIVE_COLOR;
        }
        if (row.tone() == Tone.NEGATIVE) {
            return NEGATIVE_COLOR;
        }
        if (fieldMaterial && row.valueColor() == AMBER) {
            return accent;
        }
        return row.valueColor();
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
                                               int accent, boolean fieldMaterial) {
        if (fieldMaterial) {
            FieldInventoryTheme.cell(modern, left, top, left + width, top + layout.height(),
                    true, false, false);
        } else {
            GlassTheme.fillRoundRect(modern, left - 1, top - 1, left + width + 1,
                    top + layout.height() + 1, 0x70414B4D, 4.0F);
            GlassTheme.fillRoundRect(modern, left, top, left + width, top + layout.height(),
                    0xC4182023, 3.0F);
        }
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
        ArmorStats stats = com.example.examplemod.armor.ArmorProgression.effective(stack);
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
    private static void drawRowIcon(GuiGraphics graphics, int icon, int x, int y, int color) {
        if (icon == ROW_ICON_UPGRADE) {
            // Center the 10 px glyph on the 8 px label line.
            ArmorUpgradeIcon.draw(graphics, x, y + 1, ROW_ICON_SIZE, color);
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
