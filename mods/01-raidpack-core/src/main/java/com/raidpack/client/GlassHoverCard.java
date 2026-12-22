package com.raidpack.client;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorStats;
import com.raidpack.compat.tacz.AttachmentHoverStats;
import com.raidpack.compat.tacz.GunHoverStats;
import com.raidpack.compat.tacz.TaczWeaponBalance;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.discovery.RaidIntelData;
import com.raidpack.inventory.HeadlampProfile;
import com.raidpack.inventory.InventoryOpenableItem;
import com.raidpack.inventory.NvgProfile;
import com.raidpack.inventory.ProjectYNvgStorage;
import com.raidpack.content.food.EnergyDrinkContent;
import com.raidpack.discovery.RaidIntelRules;
import com.raidpack.medical.CaffeineTabletsItem;
import com.raidpack.medical.MedicalBalance;
import com.raidpack.medical.MedicalItem;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.trade.ProjectYFenceCatalog;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Compact glass hover card for item descriptions across Project Y screens.
 *
 * <p>Vanilla {@code GuiGraphics.renderTooltip} is a fat Minecraft plate and
 * is not used in Project Y UI. Screens pass design-space mouse coordinates
 * while the 960×540 transform is active.</p>
 */
public final class GlassHoverCard {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    public static final int AMBER = GlassTheme.ACCENT;
    public static final int AMBER_SOFT = GlassTheme.ACCENT_SOFT;
    public static final int TEAL = GlassTheme.TEAL;
    public static final int TEAL_SOFT = GlassTheme.TEAL_SOFT;
    /** Positive/consumable effect values: healing, radiation purge, buffs. */
    public static final int EFFECT_GREEN = GlassTheme.TEAL_BRIGHT;
    public static final int POSITIVE_COLOR = 0xFF7EB88A;
    public static final int NEGATIVE_COLOR = 0xFFD47266;
    /** Separator between an effect value and its duration. */
    private static final String SPACER = " • ";

    private static final int COLOR_BODY = 0xF0141B1E;
    private static final int COLOR_BORDER = 0x9A485659;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int CARD_WIDTH = 236;
    /** Weapons get a wider card with a frameless model banner and a larger title. */
    private static final int WEAPON_CARD_WIDTH = 290;
    private static final int WEAPON_ICON_HEIGHT = 72;
    private static final int WEAPON_ICON_GAP = 10;
    private static final int WEAPON_TITLE_SIZE = 15;
    private static final int WEAPON_TITLE_LINE = 19;
    private static final int PAD_X = 13;
    private static final int PAD_Y = 12;
    private static final int ICON_SIZE = 44;
    private static final int BADGE_ICON_SIZE = 22;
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
    private static final float MIN_DRAW_ALPHA = 0.03F;
    private static final HoverCardAnimator<CardPayload> ANIMATOR = new HoverCardAnimator<>();

    private enum SurfaceStyle {
        GLASS,
        FIELD
    }

    public enum Tone {
        NEUTRAL,
        POSITIVE,
        NEGATIVE,
        ACCENT
    }

    /** Optional flat GUI icon shown in the header of non-item stat/info hover cards. */
    public record BadgeIcon(ResourceLocation texture, int sourceSize, int tintArgb) {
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

    /** Suit reduction; contamination rows show their gameplay level, physical rows carry their class cap. */
    public record Protection(ProtectionVisuals type, float fraction, int level, float cap) {
        public Protection(ProtectionVisuals type, float fraction, int level) {
            this(type, fraction, level, 0.0F);
        }

        public String percent() {
            return Math.round(fraction * 100.0F) + "%";
        }
    }

    public record Content(ItemStack icon, String title, String category, String description,
                          List<Row> rows, String footer, int footerColor,
                          String actionKey, String actionLabel, List<Protection> protections,
                          String subtitle, Tone subtitleTone, ArtefactGrade grade, Row saleRow,
                          BadgeIcon badgeIcon) {
        public Content(ItemStack icon, String title, String category, String description,
                       List<Row> rows, String footer, int footerColor,
                       String actionKey, String actionLabel, List<Protection> protections,
                       String subtitle, Tone subtitleTone, ArtefactGrade grade, Row saleRow) {
            this(icon, title, category, description, rows, footer, footerColor,
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow, null);
        }

        public Content(ItemStack icon, String title, String category, String description,
                       List<Row> rows, String footer, int footerColor,
                       String actionKey, String actionLabel, List<Protection> protections) {
            this(icon, title, category, description, rows, footer, footerColor,
                    actionKey, actionLabel, protections, "", Tone.NEUTRAL, null, null, null);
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
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow, badgeIcon);
        }


        public Content withDescription(String nextDescription) {
            return new Content(icon, title, category, nextDescription, rows, footer, footerColor,
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow, badgeIcon);
        }

        public Content withFooter(String nextFooter, int color) {
            return new Content(icon, title, category, description, rows, nextFooter, color,
                    actionKey, actionLabel, protections, subtitle, subtitleTone, grade, saleRow, badgeIcon);
        }

        public Content withActionHint(String key, String label) {
            return new Content(icon, title, category, description, rows, footer, footerColor,
                    Component.translatable(key).getString(), Component.translatable(label).getString(),
                    protections, subtitle, subtitleTone, grade, saleRow, badgeIcon);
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

    /** Compact explanatory hover card for character stats, protections and artefact influences. */
    public static Content ofStat(BadgeIcon badgeIcon, String title, String subtitle, Tone subtitleTone,
                                 String description, List<Row> rows) {
        return new Content(ItemStack.EMPTY, title, "", description, rows, "", 0, "", "", List.of(),
                subtitle, subtitleTone, null, null, badgeIcon);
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
                ? Row.of(Component.translatable("ui.raidpack.hover.sale").getString(),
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
        addAmmoPenetrationRow(stack, rows);
        addArmorPropertyRows(stack, rows, true);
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
            parts.add(Component.translatable("ui.raidpack.hover.contract").getString()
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
                    names.add(Component.translatable("pda.raidpack.contract.category." + lootCategory.id())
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
            var unique = com.raidpack.compat.tacz.UniqueWeapons.of(stack);
            if (unique != null) {
                parts.add(tr("g1.hover.unique"));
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
                    Component.translatable("ui.raidpack.hover.opening").getString(),
                    Component.translatable(key + ".opening").getString(), AMBER, Tone.ACCENT));
            if (I18n.exists(key + ".condition")) rows.add(new Row(
                    Component.translatable("ui.raidpack.hover.condition").getString(),
                    Component.translatable(key + ".condition").getString(), COLOR_MUTED));
        }
        if (includeLootType && stack.getItem() instanceof TradeLootContent.LootItem loot && !loot.categories().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (TradeLootContent.LootCategory category : TradeLootContent.LootCategory.values()) {
                if (loot.categories().contains(category)) {
                    names.add(Component.translatable(
                            "pda.raidpack.contract.category." + category.id()).getString());
                }
            }
            rows.add(new Row(Component.translatable("ui.raidpack.hover.loot_type").getString(),
                    String.join(", ", names), COLOR_TEXT));
        }
        var hideoutNeeds = com.raidpack.hideout.client.HideoutNeededClient.needsFor(stack);
        for (var need : hideoutNeeds) {
            String stationName = tr(com.raidpack.hideout.HideoutRules.title(need.station()));
            String value = com.raidpack.hideout.HideoutProgression.TIER2_ROUTE_STATION.equals(need.station())
                    ? tr("g2.hover.hideout_need_route_value", stationName, need.contributed(), need.required())
                    : tr("g2.hover.hideout_need_value", stationName,
                            com.raidpack.hideout.HideoutProgression.roman(need.targetLevel()),
                            need.contributed(), need.required());
            rows.add(Row.upgrade(
                    tr("g2.hover.hideout_need"),
                    value,
                    AMBER));
        }
        var itemKey = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (itemKey != null && com.raidpack.hideout.client.HideoutNeededClient.isTier2Unlocked()
                && com.raidpack.hideout.HideoutProgression.isPassExchangeIngredient(itemKey.toString())) {
            rows.add(Row.upgrade(
                    tr("g2.hover.pass_exchange"),
                    tr("g2.hover.pass_exchange_value"),
                    AMBER));
        }
        if (stack.getItem() instanceof com.raidpack.content.RadioCassetteContent.CassetteItem cassette) {
            rows.add(Row.of(tr("g2.hover.cassette_track"), tr(cassette.trackKey()), AMBER, Tone.ACCENT));
            rows.add(new Row(tr("g2.hover.cassette_use"), tr("g2.hover.cassette_use_value"), COLOR_MUTED));
        }
        if (com.raidpack.content.HideoutStorageContent.isStorageItem(stack.getItem())
                && stack.getItem() instanceof net.minecraft.world.item.BlockItem blockItem) {
            int cap = com.raidpack.decor.CrateCapacity.forBlock(blockItem.getBlock());
            var filter = com.raidpack.decor.CrateFilter.forBlock(blockItem.getBlock());
            rows.add(Row.of(tr("g2.hover.storage_capacity"), tr("g2.hover.storage_cells", cap), AMBER, Tone.ACCENT));
            if (filter != com.raidpack.decor.CrateFilter.NONE && !filter.hintKey().isBlank()) {
                rows.add(new Row(tr("g2.hover.storage_filter"), tr(filter.hintKey()), COLOR_TEXT));
            }
        }
        var unique = com.raidpack.compat.tacz.UniqueWeapons.of(stack);
        if (unique != null) {
            rows.add(new Row(tr("g1.hover.attachments"), tr("g1.hover.attachments_value"), COLOR_MUTED));
        }
        String module = com.raidpack.armor.ArmorModifications.module(stack);
        if (!module.isEmpty() && com.raidpack.armor.ArmorProgression.profile(stack) == null) {
            rows.add(Row.upgrade(tr("g1.hover.modification"),
                    com.raidpack.armor.ArmorModifications.title(module), AMBER));
            rows.add(Row.of(tr("g1.hover.property"), com.raidpack.armor.ArmorModifications.description(module),
                    POSITIVE_COLOR, Tone.POSITIVE));
        }
        addArmorPropertyRows(stack, rows, false);
        if (stack.getItem() instanceof com.raidpack.content.MutagenContent.MutagenItem mutagen) {
            rows.add(Row.of(tr("g1.hover.effect"), mutagen.protection() ? tr("g1.hover.mutagen_protection") : tr("g1.hover.mutagen_speed"),
                    POSITIVE_COLOR, Tone.POSITIVE));
            rows.add(Row.of(tr("g1.hover.duration"), tr("g1.hover.duration_value"), AMBER, Tone.ACCENT));
            rows.add(new Row(tr("g1.hover.application"), tr("g1.hover.application_value"), COLOR_MUTED));
        }
        if (stack.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem) {
            String mode = com.raidpack.ai.events.AnomalyScannerItem.modeOf(stack);
            if (com.raidpack.ai.events.AnomalyScannerItem.MODE_FIELD_SCAN.equals(mode)) {
                boolean done = com.raidpack.ai.events.AnomalyScannerItem.isDone(stack);
                int pct = com.raidpack.ai.events.AnomalyScannerItem.progressOf(stack);
                String statusValue = done
                        ? Component.translatable("ui.raidpack.hover.scanner.done").getString()
                        : Component.translatable("ui.raidpack.hover.scanner.progress", pct).getString();
                rows.add(Row.of(Component.translatable("ui.raidpack.hover.scanner.state").getString(),
                        statusValue, done ? POSITIVE_COLOR : AMBER, done ? Tone.POSITIVE : Tone.ACCENT));
            } else if (com.raidpack.ai.events.AnomalyScannerItem.MODE_LOST.equals(mode)) {
                rows.add(Row.of(Component.translatable("ui.raidpack.hover.scanner.state").getString(),
                        Component.translatable("ui.raidpack.hover.scanner.recorded").getString(),
                        POSITIVE_COLOR, Tone.POSITIVE));
            }
        }
        if (stack.getItem() instanceof com.raidpack.content.ModificationKitContent.KitItem
                || stack.getItem() instanceof com.raidpack.content.ModificationKitContent.SmallKitItem) {
            // The kit explains itself through the description; only where it is
            // opened stays a row, so the card does not read as a spec sheet.
            rows.add(Row.of(tr("g1.hover.usage"), tr("g1.hover.usage_value"), AMBER, Tone.ACCENT));
        }
        if (armor != null && includeSale) {
            // Keep class and rank rows only for raw addItemStats callers; card headers render them as chips.
            rows.add(row("ui.raidpack.hover.class",
                    Component.translatable(armor.suitClass().titleKey()).getString(), COLOR_TEXT));
            rows.add(row("ui.raidpack.hover.gear_rank",
                    Component.translatable(armor.rank().titleKey()).getString(), AMBER));
        }
        if (ArmorConditionDisplay.applies(stack)) {
            int percent = ArmorConditionDisplay.percent(stack);
            Tone tone = percent <= 35 ? Tone.NEGATIVE : percent <= 70 ? Tone.ACCENT : Tone.POSITIVE;
            rows.add(Row.of(Component.translatable("ui.raidpack.hover.durability").getString(),
                    percent + "%", ArmorConditionDisplay.color(percent), tone));
        }
        NvgProfile nvgProfile = ProjectYNvgStorage.profileOf(stack);
        if (nvgProfile != null) {
            rows.add(row("ui.raidpack.hover.nvg_generation",
                    Component.translatable(nvgProfile.generationKey()).getString(), AMBER));
            rows.add(row("ui.raidpack.hover.nvg_spectrum",
                    Component.translatable(nvgProfile.spectrumKey()).getString(), AMBER));
            rows.add(row("ui.raidpack.hover.slot",
                    Component.translatable("ui.raidpack.hover.slot.nvg").getString(), COLOR_TEXT));
            rows.add(row("ui.raidpack.hover.key", ProjectYNvgClient.toggleKeyLabel(), COLOR_MUTED));
        }
        HeadlampProfile headlampProfile = ProjectYNvgStorage.headlampProfileOf(stack);
        if (headlampProfile != null) {
            rows.add(row("ui.raidpack.hover.headlamp_type",
                    Component.translatable(headlampProfile.typeKey()).getString(), AMBER));
            rows.add(row("ui.raidpack.hover.headlamp_range",
                    Component.translatable(headlampProfile.beamKey()).getString(), AMBER));
            rows.add(row("ui.raidpack.hover.slot",
                    Component.translatable("ui.raidpack.hover.slot.nvg").getString(), COLOR_TEXT));
            rows.add(row("ui.raidpack.hover.key", ProjectYNvgClient.toggleKeyLabel(), COLOR_MUTED));
        }
        String caliber = AmmoLabels.of(stack);
        if (!caliber.isBlank()) {
            rows.add(row("ui.raidpack.hover.caliber", caliber, COLOR_TEXT));
            addAmmoPenetrationRow(stack, rows);
        }
        GunHoverStats.addRows(stack, rows);
        AttachmentHoverStats.addRows(stack, rows);
        if (RaidIntelData.hasIntel(stack)) {
            RaidIntelRules.Status status = RaidIntelClient.status(stack);
            boolean hotZone = RaidIntelData.isHotZone(stack);
            rows.add(row("ui.raidpack.intel.data",
                    Component.translatable(hotZone ? "ui.raidpack.intel.hotzone_stash" : "ui.raidpack.intel.stash")
                            .getString(), COLOR_TEXT));
            if (hotZone) {
                String siteKey = RaidIntelData.hotZoneSite(stack);
                if (!siteKey.isBlank()) {
                    rows.add(row("ui.raidpack.intel.site",
                            Component.translatable(siteKey).getString(), COLOR_TEXT));
                }
            }
            rows.add(row("ui.raidpack.intel.status",
                    Component.translatable("ui.raidpack.intel.status."
                            + status.name().toLowerCase(Locale.ROOT)).getString(), COLOR_MUTED));
            rows.add(row("ui.raidpack.intel.action",
                    Component.translatable("ui.raidpack.intel.read_hint").getString(), COLOR_MUTED));
        }
        addConsumableEffects(stack, rows);
        if (includeSale) {
            // Sale value needs no client state: the same static catalog prices the
            // fence payout, so the card always matches what the fence would pay.
            int saleValue = ProjectYFenceCatalog.priceFor(stack);
            if (saleValue > 0) {
                rows.add(row("ui.raidpack.hover.sale", roubles(saleValue), GlassTheme.GOLD));
            }
        }
    }

    private static void addAmmoPenetrationRow(ItemStack stack, List<Row> rows) {
        IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
        if (ammo == null) {
            return;
        }
        float penetration = TaczWeaponBalance.armorPenetration(ammo.getAmmoId(stack));
        if (penetration > 0.0F) {
            rows.add(row("ui.raidpack.hover.armor_penetration",
                    Math.round(penetration * 100.0F) + "%", COLOR_TEXT));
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
            rows.add(row("ui.raidpack.hover.effect.speed", "+20%", EFFECT_GREEN));
            rows.add(row("ui.raidpack.hover.effect_duration",
                    seconds(MedicalBalance.CAFFEINE_SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.raidpack.hover.use_duration",
                    seconds(MedicalBalance.CAFFEINE_USE_TICKS / 20).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof EnergyDrinkContent.EnergyDrinkItem drink) {
            // Field drink: the cheap everyday alternative to caffeine tablets.
            rows.add(row("ui.raidpack.hover.effect.speed",
                    "+" + (EnergyDrinkContent.SPEED_AMPLIFIER + 1) * 20 + "%", EFFECT_GREEN));
            rows.add(row("ui.raidpack.hover.effect_duration",
                    seconds(EnergyDrinkContent.SPEED_TICKS / 20).getString(), EFFECT_GREEN));
            rows.add(row("ui.raidpack.hover.use_duration",
                    seconds(trimNumber(drink.getUseDuration(stack) / 20.0F)).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof com.raidpack.medical.CustomMedkitItem) {
            addCustomMedkitEffects(stack, rows);
            rows.add(row("ui.raidpack.hover.use_duration",
                    seconds(trimNumber(stack.getUseDuration() / 20.0F)).getString(), COLOR_MUTED));
        } else if (stack.getItem() instanceof MedicalItem medical) {
            addMedicalEffects(medical, rows);
            rows.add(row("ui.raidpack.hover.use_duration",
                    seconds(trimNumber(medical.getUseDuration(stack) / 20.0F)).getString(), COLOR_MUTED));
        }
    }

    /**
     * Positive consumable effects as green value rows instead of a grey
     * prose paragraph. Numbers are read from {@link MedicalBalance}, so the
     * card always matches the real gameplay values.
     */
    private static void addCustomMedkitEffects(ItemStack stack, List<Row> rows) {
        List<String> parts = com.raidpack.medical.CustomMedkitItem.components(stack);
        if (parts.isEmpty()) {
            rows.add(row("ui.raidpack.hover.custom_medkit_contents",
                    tr("ui.raidpack.hover.custom_medkit_empty"), COLOR_MUTED));
            return;
        }
        for (int i = 0; i < parts.size(); i++) {
            String id = parts.get(i);
            var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            var item = rl == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(rl);
            String name = item != null && item != net.minecraft.world.item.Items.AIR
                    ? new ItemStack(item).getHoverName().getString() : id;
            String label = i == 0 ? tr("ui.raidpack.hover.custom_medkit_contents") : "";
            rows.add(new Row(label, name, EFFECT_GREEN));
        }
        if (parts.contains("raidpack:enterosorbent_tablets")) {
            rows.add(row("ui.raidpack.hover.effect.toxicity",
                    com.raidpack.infection.ToxicityRules.formatBloodPhDelta(
                            MedicalBalance.ENTEROSORBENT_CURE_AMOUNT, true)
                            + SPACER + seconds(MedicalBalance.ENTEROSORBENT_DURATION_TICKS / 20).getString(),
                    EFFECT_GREEN));
        }
        int totalTox = com.raidpack.medical.CustomMedkitRules.totalToxicity(parts);
        if (totalTox > 0) {
            rows.add(row("ui.raidpack.hover.effect.toxicity",
                    com.raidpack.infection.ToxicityRules.formatBloodPhDelta(totalTox, false),
                    GlassTheme.DANGER));
        }
        int totalHunger = com.raidpack.medical.CustomMedkitRules.totalHunger(parts);
        if (totalHunger > 0) {
            rows.add(row("ui.raidpack.hover.effect.hunger", "−" + totalHunger + "%", GlassTheme.DANGER));
        }
    }

    private static void addMedicalEffects(MedicalItem medical, List<Row> rows) {
        if (medical instanceof com.raidpack.medical.InfectionTabletItem tablet) {
            var spec = tablet.spec();
            if (spec.detoxType() != null && spec.detoxUnits() > 0 && spec.detoxDurationTicks() > 0) {
                String labelKey = switch (spec.detoxType()) {
                    case BIO -> "ui.raidpack.hover.infection.bio";
                    case THERMAL -> "ui.raidpack.hover.infection.thermal";
                    case RADIATION -> "ui.raidpack.hover.effect.radiation";
                    case PSI -> "ui.raidpack.hover.infection.psi";
                };
                float perSecond = spec.detoxUnits() * 20.0F / spec.detoxDurationTicks();
                rows.add(row(labelKey,
                        tr("g1.artefact.per_second", "−" + trimNumber(perSecond))
                                + SPACER + seconds(spec.detoxDurationTicks() / 20).getString(),
                        EFFECT_GREEN));
            }
            if (spec.toxicityDose() > 0) {
                rows.add(row("ui.raidpack.hover.effect.toxicity",
                        com.raidpack.infection.ToxicityRules.formatBloodPhDelta(spec.toxicityDose(), false),
                        GlassTheme.DANGER));
            }
            if (spec.slownessTicks() > 0) {
                rows.add(row("ui.raidpack.hover.effect.slowness",
                        seconds(spec.slownessTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (spec.weaknessTicks() > 0) {
                rows.add(row("ui.raidpack.hover.effect.weakness",
                        seconds(spec.weaknessTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (spec.nauseaTicks() > 0) {
                rows.add(row("ui.raidpack.hover.effect.nausea",
                        seconds(spec.nauseaTicks() / 20).getString(), GlassTheme.DANGER));
            }
            if (medical.hungerPercent() > 0) {
                rows.add(row("ui.raidpack.hover.effect.hunger",
                        "−" + medical.hungerPercent() + "%", GlassTheme.DANGER));
            }
            return;
        }
        if (medical instanceof com.raidpack.medical.EnterosorbentTabletsItem) {
            rows.add(row("ui.raidpack.hover.effect.toxicity",
                    com.raidpack.infection.ToxicityRules.formatBloodPhDelta(
                            MedicalBalance.ENTEROSORBENT_CURE_AMOUNT, true)
                            + SPACER
                            + seconds(MedicalBalance.ENTEROSORBENT_DURATION_TICKS / 20).getString(),
                    EFFECT_GREEN));
            if (medical.hungerPercent() > 0) {
                rows.add(row("ui.raidpack.hover.effect.hunger",
                        "−" + medical.hungerPercent() + "%", GlassTheme.DANGER));
            }
            return;
        }
        if (medical.regenTicks() > 0) {
            rows.add(row("ui.raidpack.hover.effect.health",
                    "+" + Math.round(medical.healFraction() * 100.0F) + "%"
                            + SPACER + seconds(medical.regenTicks() / 20).getString(), EFFECT_GREEN));
        } else if (medical.healAmount() > 0) {
            rows.add(row("ui.raidpack.hover.effect.health",
                    "+" + trimNumber(medical.healAmount()), EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 0 && medical.regenTicks() > 0) {
            rows.add(row("ui.raidpack.hover.effect.radiation",
                    tr("g1.artefact.per_second", "−" + MedicalBalance.MEDKIT_RADIATION_CURE_PER_SECOND),
                    EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 2) {
            rows.add(row("ui.raidpack.hover.effect.speed",
                    "+20%" + SPACER + seconds(MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS / 20).getString(),
                    EFFECT_GREEN));
        }
        if (medical.regenAmplifier() == 3) {
            // The scientific course clears bio and radiation at the same rate.
            // Psi is not treated by this kit, so it is not listed.
            String cureRate = tr("g1.artefact.per_second", "−" + MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND);
            rows.add(row("ui.raidpack.hover.effect.bio", cureRate, EFFECT_GREEN));
            rows.add(row("ui.raidpack.hover.effect.radiation", cureRate, EFFECT_GREEN));
        }
        if (medical.toxicityDose() > 0) {
            rows.add(row("ui.raidpack.hover.effect.toxicity",
                    com.raidpack.infection.ToxicityRules.formatBloodPhDelta(medical.toxicityDose(), false),
                    GlassTheme.DANGER));
        }
        if (medical.hungerPercent() > 0) {
            rows.add(row("ui.raidpack.hover.effect.hunger",
                    "−" + medical.hungerPercent() + "%", GlassTheme.DANGER));
        }
    }

    private static Component seconds(Object value) {
        return Component.translatable("ui.raidpack.hover.seconds", value);
    }

    private static String categoryOf(ItemStack stack) {
        // Quest-bound stacks read as quest items wherever they lie: the tag
        // survives pickup and is the only marker the server sends.
        if (ProjectYQuestDirector.isQuestBound(stack)) {
            return "quest";
        }
        if (com.raidpack.content.ArtefactDetectorContent.isAnyDetector(stack)
                || ProjectYNvgStorage.isHeadDevice(stack)
                || stack.getItem() instanceof com.raidpack.content.artefact.ArtefactContainerItem) {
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
        if (stack.getItem() instanceof com.raidpack.content.artefact.ArtefactItem) return "artefact";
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
        return Component.translatable("ui.raidpack.hover.category." + category).getString();
    }

    private static String descriptionOf(ItemStack stack, String category) {
        var unique = com.raidpack.compat.tacz.UniqueWeapons.of(stack);
        if (unique != null) return unique.description();
        if (category.equals("attachment")) {
            return AttachmentHoverStats.descriptionOf(stack);
        }
        // Medical cards also carry a short prose description above the
        // effect rows, so players can tell what the preparation is for
        // without reading the stat rows only.
        String itemKey = stack.getDescriptionId() + ".description";
        if (I18n.exists(itemKey)) {
            return Component.translatable(itemKey).getString();
        }
        // Fallbacks may explain an effect or intel; ammo, armor and medical
        // boilerplate only repeated the category or the caliber row.
        if (!category.equals("food") && !category.equals("intel")) {
            return "";
        }
        String categoryKey = "ui.raidpack.hover.description." + category;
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
        draw(graphics, modern, font, content, null, mouseX, mouseY,
                clampLeft, clampTop, clampRight, clampBottom, clampTop, accent, accentSoft, SurfaceStyle.GLASS);
    }

    /** Inventory, trade and fence opt into the shared matte field material. */
    public static void drawField(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                 Content content, double mouseX, double mouseY,
                                 int clampLeft, int clampTop, int clampRight, int clampBottom,
                                 int accent, int accentSoft) {
        draw(graphics, modern, font, content, null, mouseX, mouseY,
                clampLeft, clampTop, clampRight, clampBottom, clampTop, accent, accentSoft, SurfaceStyle.FIELD);
    }

    /** Anchors the matte field hover card beside an item rect so it avoids covering it or the toolbar. */
    public static void drawFieldAnchored(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                         Content content, int[] anchorRect, double mouseX, double mouseY,
                                         int clampLeft, int clampTop, int clampRight, int clampBottom,
                                         int preferredTop, int accent, int accentSoft) {
        draw(graphics, modern, font, content, anchorRect, mouseX, mouseY,
                clampLeft, clampTop, clampRight, clampBottom, preferredTop, accent, accentSoft, SurfaceStyle.FIELD);
    }

    /**
     * Continues any active gap-grace or fade-out animation on frames where no
     * item is hovered. Call this in the empty-hover branch of screens that draw
     * {@link GlassHoverCard} so moving across cell gaps never flickers.
     */
    public static void drawIdle(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                double mouseX, double mouseY) {
        HoverCardAnimator.RenderState<CardPayload> state = ANIMATOR.updateIdle(
                System.nanoTime(), currentScreenToken(), mouseX, mouseY);
        if (state != null) {
            renderAnimated(graphics, modern, font, state);
        }
    }

    /** Dismisses any active or fading hover card immediately (e.g. when a context menu opens). */
    public static void dismiss() {
        ANIMATOR.reset();
    }

    /** True while a hover card is visible or fading out. */
    public static boolean isAnimating() {
        return ANIMATOR.isVisible();
    }

    private static Object currentScreenToken() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.screen : null;
    }

    private static void draw(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                              Content content, int[] anchorRect, double mouseX, double mouseY,
                              int clampLeft, int clampTop, int clampRight, int clampBottom,
                              int preferredTop, int accent, int accentSoft, SurfaceStyle surface) {
        if (content == null || (content.title().isBlank() && content.rows().isEmpty()
                && content.protections().isEmpty() && content.footer().isEmpty()
                && content.saleRow() == null && content.grade() == null)) {
            drawIdle(graphics, modern, font, mouseX, mouseY);
            return;
        }
        int availableWidth = clampRight - clampLeft - 16;
        int availableHeight = clampBottom - clampTop - 16;
        if (availableWidth < 120 || availableHeight <= 0) {
            return;
        }
        CardLayout layout = computeLayout(font, content, availableWidth, availableHeight);
        int placedWidth = layout.placedWidth();
        int placedHeight = layout.placedHeight();
        int left;
        int top;
        if (anchorRect != null && anchorRect.length == 4) {
            left = anchorRect[2] + 8;
            if (left + placedWidth > clampRight - 8) {
                left = anchorRect[0] - placedWidth - 8;
            }
            left = Math.max(clampLeft + 8, Math.min(clampRight - placedWidth - 8, left));
            int effectiveMinTop = (clampBottom - preferredTop - 8 >= placedHeight)
                    ? preferredTop : (clampTop + 8);
            top = anchorRect[1];
            if (top + placedHeight > clampBottom - 8) {
                top = clampBottom - placedHeight - 8;
            }
            top = Math.max(effectiveMinTop, Math.min(clampBottom - placedHeight - 8, top));
        } else {
            left = (int) Math.round(mouseX) + 14;
            top = (int) Math.round(mouseY) + 12;
            if (left + placedWidth > clampRight - 8) {
                left = (int) Math.round(mouseX) - placedWidth - 10;
            }
            if (top + placedHeight > clampBottom - 8) {
                top = (int) Math.round(mouseY) - placedHeight - 8;
            }
            left = Math.max(clampLeft + 8, Math.min(clampRight - placedWidth - 8, left));
            top = Math.max(clampTop + 8, Math.min(clampBottom - placedHeight - 8, top));
        }

        ContentKey contentKey = new ContentKey(content);
        TargetKey targetKey = anchorRect != null && anchorRect.length == 4
                ? new TargetKey(contentKey, true, anchorRect[0], anchorRect[1], anchorRect[2], anchorRect[3])
                : new TargetKey(contentKey, false, 0, 0, 0, 0);
        CardPayload payload = new CardPayload(content, layout, accent, accentSoft, surface);

        HoverCardAnimator.RenderState<CardPayload> state = ANIMATOR.updateHover(
                System.nanoTime(), currentScreenToken(), mouseX, mouseY,
                targetKey, contentKey, payload, left, top);
        if (state != null) {
            renderAnimated(graphics, modern, font, state);
        }
    }

    private static CardLayout computeLayout(Font font, Content content, int availableWidth, int availableHeight) {
        boolean weapon = !content.icon().isEmpty() && IGun.getIGunOrNull(content.icon()) != null;
        int width = Math.min(weapon ? WEAPON_CARD_WIDTH : CARD_WIDTH, availableWidth);
        int textLeft = PAD_X;
        int textRight = width - PAD_X;
        int innerWidth = textRight - textLeft;
        boolean suit = !content.icon().isEmpty() && ArmorStats.get(ArmorStats.suitIdOf(content.icon())) != null;
        boolean hasBadge = content.icon().isEmpty() && content.badgeIcon() != null;
        int iconSize = hasBadge ? BADGE_ICON_SIZE : (suit ? 52 : ICON_SIZE);
        int headerLeft = (content.icon().isEmpty() && !hasBadge) || weapon
                ? textLeft : textLeft + iconSize + (hasBadge ? 9 : 10);
        int headerWidth = textRight - headerLeft;
        int titleSize = weapon ? WEAPON_TITLE_SIZE : TITLE_SIZE;
        int titleLine = weapon ? WEAPON_TITLE_LINE : 13;
        List<String> titleLines = wrapText(font, content.title(), headerWidth, titleSize);
        ArtefactGrade grade = content.grade();
        boolean inlineTier = grade != null && grade.brightness() < 0;
        String tierPillText = inlineTier
                ? Component.translatable("artefact.raidpack.tier").getString().toUpperCase(Locale.ROOT)
                        + " " + romanTier(grade.tier())
                : "";
        int tierPillWidth = inlineTier ? textWidth(font, tierPillText, SUBTITLE_SIZE) + 8 : 0;
        String subtitle = content.subtitle();
        if (subtitle.isBlank() && !content.category().isBlank() && !suit) {
            subtitle = content.category().toUpperCase(Locale.ROOT);
        }
        int subtitleMaxWidth = inlineTier && headerWidth - tierPillWidth - 6 >= 48
                ? headerWidth - tierPillWidth - 6 : headerWidth;
        List<String> subtitleLines = wrapText(font, subtitle, subtitleMaxWidth, SUBTITLE_SIZE);
        boolean hasSubtitleRow = !subtitleLines.isEmpty() || inlineTier;
        int headerTextHeight = titleLines.size() * titleLine
                + (hasSubtitleRow ? 2 + Math.max(1, subtitleLines.size()) * 10 : 0);
        int headerHeight;
        if (weapon) {
            headerHeight = (content.icon().isEmpty() ? 0 : WEAPON_ICON_HEIGHT + WEAPON_ICON_GAP)
                    + headerTextHeight;
        } else {
            headerHeight = Math.max(content.icon().isEmpty() && !hasBadge ? 0 : iconSize, headerTextHeight);
        }

        // Full-width description directly on the matte surface below the header.
        List<String> descriptionLines = wrapText(font, content.description(), innerWidth, TEXT_SIZE);
        int descHeight = descriptionLines.isEmpty()
                ? 0 : (descriptionLines.size() - 1) * LINE_HEIGHT + TEXT_SIZE;

        int gradeHeight = (grade == null || inlineTier) ? 0 : 11;

        List<WrappedRow> rows = new ArrayList<>();
        int rowGap = 10;
        for (Row row : content.rows()) {
            int iconExtra = row.icon() == ROW_ICON_NONE ? 0 : ROW_ICON_SIZE + ROW_ICON_GAP;
            int naturalLabel = textWidth(font, row.label(), TEXT_SIZE) + iconExtra;
            int naturalValue = textWidth(font, row.value(), TEXT_SIZE);
            int labelMax;
            int valueMax;
            if (naturalLabel + rowGap + naturalValue <= innerWidth) {
                labelMax = Math.max(18, naturalLabel - iconExtra);
                valueMax = Math.max(18, naturalValue);
            } else {
                int labelSlot = Math.min(naturalLabel, Math.max(innerWidth - rowGap - naturalValue, innerWidth / 2));
                labelSlot = Math.max(48, Math.min(innerWidth - 52, labelSlot));
                labelMax = Math.max(18, labelSlot - iconExtra);
                valueMax = Math.max(36, innerWidth - labelSlot - rowGap);
            }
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
        return new CardLayout(weapon, width, height, textLeft, textRight, innerWidth, iconSize,
                headerLeft, titleSize, titleLine, titleLines, grade, inlineTier, tierPillText,
                tierPillWidth, subtitleLines, headerTextHeight, headerHeight, descriptionLines,
                descHeight, gradeHeight, rows, protectionLayout, saleRow, saleHeight, footerLines,
                hasAction, keyWidth, actionLines, hasFooter, cardScale, placedWidth, placedHeight);
    }

    private static void renderAnimated(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                       HoverCardAnimator.RenderState<CardPayload> state) {
        float alpha = state.alpha();
        if (alpha < MIN_DRAW_ALPHA) {
            return;
        }
        CardPayload payload = state.payload();
        Content content = payload.content();
        CardLayout layout = payload.layout();
        int accent = payload.accent();
        int accentSoft = payload.accentSoft();
        SurfaceStyle surface = payload.surface();
        boolean fieldMaterial = surface == SurfaceStyle.FIELD;
        int styledAccentColor = fieldMaterial ? accent : AMBER;
        float detailProgress = state.detailProgress();

        boolean weapon = layout.weapon();
        int width = layout.width();
        int height = layout.height();
        int textLeft = layout.textLeft();
        int textRight = layout.textRight();
        int innerWidth = layout.innerWidth();
        int iconSize = layout.iconSize();
        int headerLeft = layout.headerLeft();
        int titleSize = layout.titleSize();
        int titleLine = layout.titleLine();
        List<String> titleLines = layout.titleLines();
        ArtefactGrade grade = layout.grade();
        boolean inlineTier = layout.inlineTier();
        String tierPillText = layout.tierPillText();
        int tierPillWidth = layout.tierPillWidth();
        List<String> subtitleLines = layout.subtitleLines();
        int headerTextHeight = layout.headerTextHeight();
        int headerHeight = layout.headerHeight();
        List<String> descriptionLines = layout.descriptionLines();
        int descHeight = layout.descHeight();
        int gradeHeight = layout.gradeHeight();
        List<WrappedRow> rows = layout.rows();
        ProtectionLayout protectionLayout = layout.protectionLayout();
        Row saleRow = layout.saleRow();
        int saleHeight = layout.saleHeight();
        List<String> footerLines = layout.footerLines();
        boolean hasAction = layout.hasAction();
        int keyWidth = layout.keyWidth();
        List<String> actionLines = layout.actionLines();
        boolean hasFooter = layout.hasFooter();
        float cardScale = layout.cardScale();

        graphics.pose().pushPose();
        if (state.settled()) {
            graphics.pose().translate(Math.round(state.x()), Math.round(state.y()), 400.0F);
            graphics.pose().scale(cardScale, cardScale, 1.0F);
        } else {
            float scaledWidth = width * cardScale;
            float scaledHeight = height * cardScale;
            float cx = state.x() + scaledWidth * 0.5F;
            float cy = state.y() + state.offsetY() + scaledHeight * 0.5F;
            graphics.pose().translate(cx, cy, 400.0F);
            graphics.pose().scale(cardScale * state.scale(), cardScale * state.scale(), 1.0F);
            graphics.pose().translate(-width * 0.5F, -height * 0.5F, 0.0F);
        }
        try {
            if (fieldMaterial) {
                FieldInventoryTheme.floatingPanel(graphics, modern, 0, 0, width, height, alpha);
            } else {
                GlassTheme.fillRoundRect(modern, -3, 3, width + 3, height + 5,
                        fadeColor(0x30000000, alpha), 9.0F);
                GlassTheme.fillRoundRect(modern, -1, -1, width + 1, height + 1,
                        fadeColor(COLOR_BORDER, alpha), 7.0F);
                GlassTheme.fillRoundRect(modern, 0, 0, width, height,
                        fadeColor(COLOR_BODY, alpha), 6.0F);
            }
            if (!content.icon().isEmpty()) {
                if (weapon) {
                    if (alpha >= 0.999F) {
                        GlassItemIcons.renderModel(graphics, font, content.icon(),
                                width / 2, PAD_Y + WEAPON_ICON_HEIGHT / 2,
                                innerWidth, WEAPON_ICON_HEIGHT);
                    } else if (alpha >= 0.25F) {
                        // 3D TaCZ weapon models use cutout/solid render types that do not
                        // alpha-blend and discard below 0.1; emerge smoothly from the dark
                        // graphite panel tone to avoid any cutout pop or flash.
                        float gunReveal = smoothstep((alpha - 0.25F) / 0.75F);
                        float tint = 0.12F + 0.88F * gunReveal;
                        float gunScale = 0.96F + 0.04F * gunReveal;
                        graphics.flush();
                        graphics.setColor(tint, tint, tint, 1.0F);
                        graphics.pose().pushPose();
                        graphics.pose().translate(width / 2.0F, PAD_Y + WEAPON_ICON_HEIGHT / 2.0F, 0.0F);
                        graphics.pose().scale(gunScale, gunScale, 1.0F);
                        try {
                            GlassItemIcons.renderModel(graphics, font, content.icon(),
                                    0, 0, innerWidth, WEAPON_ICON_HEIGHT);
                        } finally {
                            graphics.pose().popPose();
                            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                        }
                    }
                    ArmorUpgradeIcon.drawUniqueBadge(graphics, content.icon(),
                            textRight, PAD_Y + 1, 13, alpha);
                } else {
                    // Icon sits directly on the card surface without an inner cell border.
                    if (alpha >= 0.999F) {
                        GlassItemIcons.renderModel(graphics, font, content.icon(),
                                textLeft + iconSize / 2, PAD_Y + iconSize / 2, iconSize, iconSize,
                                !ArmorConditionDisplay.applies(content.icon()));
                    } else {
                        graphics.flush();
                        graphics.setColor(1.0F, 1.0F, 1.0F, alpha);
                        try {
                            GlassItemIcons.renderModel(graphics, font, content.icon(),
                                    textLeft + iconSize / 2, PAD_Y + iconSize / 2, iconSize, iconSize,
                                    !ArmorConditionDisplay.applies(content.icon()));
                        } finally {
                            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                        }
                    }
                    if (ArmorUpgradeIcon.hasModule(content.icon())) {
                        ArmorUpgradeIcon.drawBadge(graphics, textLeft + iconSize, PAD_Y + 1, 11, alpha);
                    }
                }
            } else if (content.badgeIcon() != null) {
                BadgeIcon badge = content.badgeIcon();
                int badgeY = PAD_Y + Math.max(0, (headerHeight - iconSize) / 2);
                int argb = badge.tintArgb();
                float ba = (((argb >>> 24) & 0xFF) / 255.0F) * alpha;
                float br = ((argb >>> 16) & 0xFF) / 255.0F;
                float bg = ((argb >>> 8) & 0xFF) / 255.0F;
                float bb = (argb & 0xFF) / 255.0F;
                int src = badge.sourceSize();
                SmoothGuiTextures.drawTinted(graphics, badge.texture(), br, bg, bb, ba, () ->
                        graphics.blit(badge.texture(), textLeft, badgeY, iconSize, iconSize,
                                0.0F, 0.0F, src, src, src, src));
            }
            int titleTop;
            if (weapon) {
                titleTop = PAD_Y + (content.icon().isEmpty() ? 0 : WEAPON_ICON_HEIGHT + WEAPON_ICON_GAP);
            } else if (!content.icon().isEmpty() || content.badgeIcon() != null) {
                titleTop = PAD_Y + Math.max(0, (headerHeight - headerTextHeight) / 2);
            } else {
                titleTop = PAD_Y;
            }
            int headerY = drawLines(graphics, font, titleLines, headerLeft, titleTop,
                    fadeColor(COLOR_TEXT, alpha), titleSize, titleLine);
            if (!subtitleLines.isEmpty()) {
                int subtitleColor = switch (content.subtitleTone()) {
                    case POSITIVE -> POSITIVE_COLOR;
                    case NEGATIVE -> NEGATIVE_COLOR;
                    case ACCENT -> accent;
                    case NEUTRAL -> COLOR_MUTED;
                };
                drawLines(graphics, font, subtitleLines, headerLeft, headerY + 2,
                        fadeColor(subtitleColor, alpha), SUBTITLE_SIZE, 10);
            }
            if (inlineTier) {
                int pillX = subtitleLines.isEmpty()
                        ? headerLeft
                        : headerLeft + textWidth(font, subtitleLines.get(0), SUBTITLE_SIZE) + 6;
                if (pillX + tierPillWidth > textRight) {
                    pillX = textRight - tierPillWidth;
                }
                int pillY = headerY + 1;
                GlassTheme.fillRoundRect(modern, pillX, pillY, pillX + tierPillWidth, pillY + 10,
                        fadeColor(accent, alpha), 2.5F);
                drawText(graphics, font, tierPillText, pillX + 4, pillY + 2,
                        fadeColor(fieldMaterial ? 0xFF0D0E10 : 0xFF13191D, alpha), SUBTITLE_SIZE);
            }

            int y = PAD_Y + headerHeight;
            if (descHeight > 0) {
                y += SECTION_GAP;
                drawLines(graphics, font, descriptionLines, textLeft, y,
                        fadeColor(fieldMaterial ? 0xFFC7C8CC : 0xFFC5CECC, alpha), TEXT_SIZE, LINE_HEIGHT);
                y += descHeight;
            }
            if (grade != null && !inlineTier) {
                y += SECTION_GAP;
                drawArtefactGrade(graphics, modern, font, grade, textLeft, y, textRight, accent,
                        alpha, detailProgress);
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
                                fadeColor(styledAccentColor, alpha));
                        labelLeft += ROW_ICON_SIZE + ROW_ICON_GAP;
                    }
                    drawLines(graphics, font, wr.labels(), labelLeft, y,
                            fadeColor(COLOR_MUTED, alpha), TEXT_SIZE, LINE_HEIGHT);
                    int valueY = y;
                    int valueColor = fadeColor(resolvedValueColor(row, accent, fieldMaterial), alpha);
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
                        textLeft, y, innerWidth, accent, surface, alpha, detailProgress);
                y += protectionLayout.height();
            }
            if (saleRow != null) {
                y += SECTION_GAP + 3;
                drawText(graphics, font, saleRow.label(), textLeft, y,
                        fadeColor(COLOR_MUTED, alpha), TEXT_SIZE);
                int priceColor = fieldMaterial && saleRow.valueColor() == AMBER
                        ? styledAccentColor : saleRow.valueColor();
                drawText(graphics, font, saleRow.value(),
                        textRight - textWidth(font, saleRow.value(), TEXT_SIZE),
                        y, fadeColor(priceColor, alpha), TEXT_SIZE);
                y += saleHeight;
            }
            if (hasFooter) {
                y += SECTION_GAP;
                if (!footerLines.isEmpty()) {
                    y = drawLines(graphics, font, footerLines, textLeft, y,
                            fadeColor(fieldMaterial && content.footerColor() == AMBER
                                    ? styledAccentColor : content.footerColor(), alpha),
                            7, LINE_HEIGHT);
                }
                if (hasAction) {
                    y += footerLines.isEmpty() ? 0 : 6;
                    GlassTheme.fillRoundRect(modern, textLeft, y, textLeft + keyWidth, y + 15,
                            fadeColor(accentSoft, alpha), 3.0F);
                    GlassTheme.fillRoundRect(modern, textLeft + 1, y + 1,
                            textLeft + keyWidth - 1, y + 14,
                            fadeColor(fieldMaterial ? 0xE216171A : 0xE2232928, alpha), 2.0F);
                    drawText(graphics, font, content.actionKey(), textLeft + 5, y + 4,
                            fadeColor(accent, alpha), 7);
                    drawLines(graphics, font, actionLines, textLeft + keyWidth + 7, y + 4,
                            fadeColor(COLOR_MUTED, alpha), 7, LINE_HEIGHT);
                }
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private record CardPayload(Content content, CardLayout layout, int accent, int accentSoft,
                               SurfaceStyle surface) {
    }

    private record CardLayout(boolean weapon, int width, int height, int textLeft, int textRight,
                              int innerWidth, int iconSize, int headerLeft, int titleSize,
                              int titleLine, List<String> titleLines, ArtefactGrade grade,
                              boolean inlineTier, String tierPillText, int tierPillWidth,
                              List<String> subtitleLines, int headerTextHeight, int headerHeight,
                              List<String> descriptionLines, int descHeight, int gradeHeight,
                              List<WrappedRow> rows, ProtectionLayout protectionLayout,
                              Row saleRow, int saleHeight, List<String> footerLines,
                              boolean hasAction, int keyWidth, List<String> actionLines,
                              boolean hasFooter, float cardScale, int placedWidth, int placedHeight) {
    }

    /** Semantic identity of a card's content, comparing ItemStack by item + NBT instead of reference. */
    private static final class ContentKey {
        private final Content content;
        private final int hash;

        private ContentKey(Content content) {
            this.content = content;
            int iconHash = content.icon().isEmpty() ? 0
                    : Objects.hash(content.icon().getItem(), content.icon().getTag());
            this.hash = Objects.hash(iconHash, content.title(), content.category(), content.description(),
                    content.rows(), content.footer(), content.footerColor(), content.actionKey(),
                    content.actionLabel(), content.protections(), content.subtitle(),
                    content.subtitleTone(), content.grade(), content.saleRow(), content.badgeIcon());
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof ContentKey other)) return false;
            Content a = this.content;
            Content b = other.content;
            if (a.icon().isEmpty() != b.icon().isEmpty()) return false;
            if (!a.icon().isEmpty() && !ItemStack.isSameItemSameTags(a.icon(), b.icon())) return false;
            return a.footerColor() == b.footerColor()
                    && a.subtitleTone() == b.subtitleTone()
                    && Objects.equals(a.title(), b.title())
                    && Objects.equals(a.category(), b.category())
                    && Objects.equals(a.description(), b.description())
                    && Objects.equals(a.rows(), b.rows())
                    && Objects.equals(a.footer(), b.footer())
                    && Objects.equals(a.actionKey(), b.actionKey())
                    && Objects.equals(a.actionLabel(), b.actionLabel())
                    && Objects.equals(a.protections(), b.protections())
                    && Objects.equals(a.subtitle(), b.subtitle())
                    && Objects.equals(a.grade(), b.grade())
                    && Objects.equals(a.saleRow(), b.saleRow())
                    && Objects.equals(a.badgeIcon(), b.badgeIcon());
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private record TargetKey(ContentKey contentKey, boolean anchored,
                             int anchorLeft, int anchorTop, int anchorRight, int anchorBottom) {
    }

    private static int fadeColor(int color, float alpha) {
        return alpha >= 0.999F ? color : GlassTheme.withAlpha(color, alpha);
    }

    private static float smoothstep(float t) {
        float x = HoverCardAnimator.clamp01(t);
        return x * x * (3.0F - 2.0F * x);
    }

    private static String romanTier(int tier) {
        return switch (Math.max(1, Math.min(3, tier))) {
            case 1 -> "I";
            case 2 -> "II";
            default -> "III";
        };
    }

    private static void drawArtefactGrade(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          ArtefactGrade grade, int left, int top, int right, int accent,
                                          float alpha, float detailProgress) {
        String tierLabel = Component.translatable("artefact.raidpack.tier").getString()
                .toUpperCase(Locale.ROOT);
        drawText(graphics, font, tierLabel, left, top + 2, fadeColor(COLOR_MUTED, alpha), SUBTITLE_SIZE);
        int tickX = left + textWidth(font, tierLabel, SUBTITLE_SIZE) + 6;
        int tierCount = Math.max(1, Math.min(3, grade.tier()));
        for (int i = 0; i < tierCount; i++) {
            GlassTheme.fillRoundRect(modern, tickX, top + 1, tickX + 2, top + 10,
                    fadeColor(accent, alpha), 0.8F);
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
        String brightLabel = Component.translatable("artefact.raidpack.brightness").getString()
                .toUpperCase(Locale.ROOT);
        drawText(graphics, font, brightLabel,
                pipsLeft - 6 - textWidth(font, brightLabel, SUBTITLE_SIZE),
                top + 2, fadeColor(COLOR_MUTED, alpha), SUBTITLE_SIZE);
        int litColor = grade.brightness() >= 4 ? 0xFFFFC566
                : grade.brightness() >= 3 ? AMBER : accent;
        if (grade.brightness() >= 4) {
            GlassTheme.fillRoundRect(modern, pipsLeft - 2, top - 1, right + 2, top + 12,
                    fadeColor(0x2EFFAF32, alpha * detailProgress), 3.0F);
        }
        for (int i = 0; i < 5; i++) {
            int x = pipsLeft + i * (tickW + tickGap);
            int color;
            if (i < lit) {
                float pipT = HoverCardAnimator.clamp01((detailProgress - i * 0.08F) / 0.60F);
                float pipAlpha = alpha * (0.35F + 0.65F * HoverCardAnimator.easeOutCubic(pipT));
                color = fadeColor(litColor, pipAlpha);
            } else {
                color = fadeColor(0x3C5A6669, alpha);
            }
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

    private static void addArmorPropertyRows(ItemStack stack, List<Row> rows, boolean includeMaxDurability) {
        var profile = com.raidpack.armor.ArmorProgression.profile(stack);
        if (profile == null) {
            return;
        }
        var progress = com.raidpack.armor.ArmorProgression.state(stack);
        boolean intact = com.raidpack.armor.ArmorDurability.protectionFactor(stack) > 0.0F;
        float speed = com.raidpack.armor.ArmorProgression.netSpeedModifier(profile, progress, intact);
        float healing = com.raidpack.armor.ArmorProgression.healingBonus(profile, progress);

        var weight = profile.weightClass();
        Tone weightTone = weight == ArmorProfile.WeightClass.LIGHT ? Tone.POSITIVE
                : weight == ArmorProfile.WeightClass.MEDIUM ? Tone.NEUTRAL : Tone.NEGATIVE;
        int weightColor = weightTone == Tone.POSITIVE ? POSITIVE_COLOR
                : weightTone == Tone.NEGATIVE ? NEGATIVE_COLOR : COLOR_TEXT;
        rows.add(Row.of(tr("g1.hover.weight"),
                Component.translatable(weight.titleKey()).getString(), weightColor, weightTone));

        var head = profile.headProtection();
        Tone headTone = head == ArmorProfile.HeadProtection.ARMORED ? Tone.POSITIVE
                : head == ArmorProfile.HeadProtection.LIGHT ? Tone.NEUTRAL : Tone.NEGATIVE;
        int headColor = headTone == Tone.POSITIVE ? POSITIVE_COLOR
                : headTone == Tone.NEGATIVE ? NEGATIVE_COLOR : COLOR_TEXT;
        rows.add(Row.of(tr("g1.hover.head"),
                Component.translatable(head.titleKey()).getString(), headColor, headTone));

        var breathing = profile.breathing();
        Tone breathTone = breathing == ArmorProfile.Breathing.CLOSED_CIRCUIT ? Tone.POSITIVE
                : breathing == ArmorProfile.Breathing.FILTER ? Tone.ACCENT : Tone.NEUTRAL;
        int breathColor = breathTone == Tone.POSITIVE ? POSITIVE_COLOR
                : breathTone == Tone.ACCENT ? AMBER : COLOR_MUTED;
        rows.add(Row.of(tr("g1.hover.breathing"),
                Component.translatable(breathing.titleKey()).getString(), breathColor, breathTone));

        int speedPct = Math.round(speed * 100);
        if (speedPct > 0) rows.add(Row.of(tr("g1.hover.mobility"), tr("g1.hover.percent_plus", speedPct),
                POSITIVE_COLOR, Tone.POSITIVE));
        else if (speedPct < 0) rows.add(Row.of(tr("g1.hover.mobility"), tr("g1.hover.percent_minus", -speedPct),
                NEGATIVE_COLOR, Tone.NEGATIVE));

        if (healing > 0) rows.add(Row.of(tr("g1.hover.healing"), tr("g1.hover.percent_plus", Math.round(healing * 100)),
                POSITIVE_COLOR, Tone.POSITIVE));
        var spec = progress.specialization();
        if (spec != com.raidpack.armor.ArmorProgression.Specialization.NONE) {
            rows.add(Row.of(tr("g1.hover.specialization"),
                    Component.translatable(spec.titleKey()).getString(), AMBER, Tone.ACCENT));
            switch (spec) {
                case COMBAT -> rows.add(Row.of(tr("g1.hover.armor_wear"),
                        tr("g1.hover.percent_minus", 35), POSITIVE_COLOR, Tone.POSITIVE));
                case SCIENTIFIC -> rows.add(Row.of(tr("g1.hover.infection_clearance"),
                        tr("g1.artefact.per_second", "+" + com.raidpack.armor.ArmorProgression.SCIENTIFIC_CLEARANCE_PER_SECOND),
                        POSITIVE_COLOR, Tone.POSITIVE));
                case EXPLORER -> {
                    rows.add(Row.of(tr("g1.hover.fatigue"),
                            tr("g1.hover.percent_minus", 25), POSITIVE_COLOR, Tone.POSITIVE));
                    rows.add(Row.of(tr("g1.hover.regen"),
                            tr("g1.hover.regen_value"), POSITIVE_COLOR, Tone.POSITIVE));
                }
                default -> { }
            }
        }
        if (includeMaxDurability) {
            rows.add(Row.of(Component.translatable("ui.raidpack.hover.durability").getString(),
                    String.valueOf(profile.stats().durability()), COLOR_TEXT, Tone.NEUTRAL));
        }
    }

    private static ProtectionLayout protectionLayout(Font font, List<Protection> protections, int width) {
        if (protections.isEmpty()) {
            return null;
        }
        int contentWidth = width - PROTECTION_PAD * 2;
        int valueWidth = protections.stream().mapToInt(protection -> {
            int pctW = textWidth(font, protection.percent(), PROTECTION_VALUE_SIZE);
            int pillW = protection.level() >= 1 ? Math.max(12, textWidth(font, romanTier(protection.level()), 7) + 6) + 5 : 0;
            return pctW + pillW;
        }).max().orElse(0);
        int labelWidth = Math.max(40, contentWidth - PROTECTION_ICON_SIZE - 8 - valueWidth - 8);
        List<WrappedProtection> rows = new ArrayList<>();
        for (Protection protection : protections) {
            List<String> labels = wrapText(font,
                    protection.type().label(), labelWidth, TEXT_SIZE);
            int headerH = protection.type() == ProtectionVisuals.BULLET ? 15
                    : protection.type() == ProtectionVisuals.BIO ? 19 : 0;
            rows.add(new WrappedProtection(protection, labels,
                    Math.max(24, labels.size() * LINE_HEIGHT + 11) + headerH));
        }
        int height = PROTECTION_PAD * 2 + rows.stream().mapToInt(WrappedProtection::height).sum();
        return new ProtectionLayout(rows, valueWidth, height);
    }

    private static void drawProtectionSection(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                               ProtectionLayout layout, int left, int top, int width,
                                               int accent, SurfaceStyle surface,
                                               float alpha, float detailProgress) {
        boolean field = surface == SurfaceStyle.FIELD;
        if (field) {
            FieldInventoryTheme.cell(modern, left, top, left + width, top + layout.height(),
                    true, false, false, alpha);
        } else {
            GlassTheme.fillRoundRect(modern, left - 1, top - 1, left + width + 1,
                    top + layout.height() + 1, fadeColor(0x70414B4D, alpha), 4.0F);
            GlassTheme.fillRoundRect(modern, left, top, left + width, top + layout.height(),
                    fadeColor(0xC4182023, alpha), 3.0F);
        }
        int contentLeft = left + PROTECTION_PAD;
        int contentRight = left + width - PROTECTION_PAD;
        int labelLeft = contentLeft + PROTECTION_ICON_SIZE + 8;
        float meterWidth = Math.max(20.0F, contentRight - labelLeft);
        float meterFactor = 0.25F + 0.75F * detailProgress;
        int trackColor = fadeColor(field ? 0x5216181C : 0x363A4649, alpha);
        int tickOnFill = fadeColor(field ? 0x880C0D0F : 0x88151D20, alpha);
        int tickOnTrack = fadeColor(field ? 0x666E7176 : 0x667B888D, alpha);
        int pillAccentRgb = field ? (accent & 0x00FFFFFF) : 0x00FFAF32;
        int pillBg = fadeColor(0x28000000 | pillAccentRgb, alpha);
        int pillBorder = fadeColor(0x6E000000 | pillAccentRgb, alpha);
        int pillTextColor = fadeColor(field ? accent : AMBER, alpha);
        int y = top + PROTECTION_PAD;
        for (WrappedProtection row : layout.rows()) {
            int rowTop = y;
            Protection protection = row.protection();
            ProtectionVisuals type = protection.type();
            if (type == ProtectionVisuals.BULLET) {
                drawText(graphics, font, tr("g1.hover.physical_protection"),
                        contentLeft, y + 1, fadeColor(COLOR_MUTED, alpha), 7);
                y += 15;
            } else if (type == ProtectionVisuals.BIO) {
                y += 4;
                drawText(graphics, font, tr("g1.hover.anomaly_effects"),
                        contentLeft, y + 1, fadeColor(COLOR_MUTED, alpha), 7);
                y += 15;
            }
            type.draw(graphics, contentLeft, y + 2, PROTECTION_ICON_SIZE, alpha);
            int textBottom = drawLines(graphics, font, row.labels(), labelLeft, y + 1,
                    fadeColor(COLOR_TEXT, alpha), TEXT_SIZE, LINE_HEIGHT);

            String value = protection.percent();
            int valueW = textWidth(font, value, PROTECTION_VALUE_SIZE);
            int valueLeft = contentRight - valueW;
            int valueColor = protection.fraction() > 0.001F
                    ? fadeColor(COLOR_TEXT, alpha) : fadeColor(COLOR_MUTED, alpha);
            drawText(graphics, font, value, valueLeft, y + 1, valueColor, PROTECTION_VALUE_SIZE);

            // Tier pill (I / II / III) to the left of contamination percentage, matching CharacterStatsPanel.
            if (protection.level() >= 1) {
                String tier = romanTier(protection.level());
                int pillTextW = textWidth(font, tier, 7);
                int pillW = Math.max(12, pillTextW + 6);
                int pillRight = valueLeft - 5;
                int pillLeft = pillRight - pillW;
                int pillTop = y;
                int pillBottom = y + 10;
                GlassTheme.fillRoundRect(modern, pillLeft, pillTop, pillRight, pillBottom, pillBg, 2.0F);
                modern.setColor(pillBorder);
                modern.setStrokeWidth(0.55F);
                modern.strokeRoundRect(pillLeft + 0.5F, pillTop + 0.5F, pillRight - 0.5F, pillBottom - 0.5F, 2.0F);
                drawText(graphics, font, tier, pillLeft + (pillW - pillTextW) / 2, pillTop + 2, pillTextColor, 7);
            }

            // Full-width rounded meter directly under label + value, matching CharacterStatsPanel.
            float meterTop = Math.max(y + 13.5F, textBottom + 2.5F);
            float meterHeight = 3.5F;
            float shownRatio = Math.max(0.0F, Math.min(1.0F, protection.fraction() * meterFactor));
            modern.setColor(trackColor);
            modern.fillRoundRect(labelLeft, meterTop, contentRight, meterTop + meterHeight, 1.5F);
            float fillWidth = meterWidth * shownRatio;
            if (fillWidth > 0.5F) {
                modern.setColor(fadeColor(type.color, alpha));
                modern.fillRoundRect(labelLeft, meterTop, labelLeft + fillWidth, meterTop + meterHeight, 1.5F);
            }
            boolean isChannel = type == ProtectionVisuals.BIO || type == ProtectionVisuals.THERMAL
                    || type == ProtectionVisuals.RADIATION || type == ProtectionVisuals.PSI;
            if (isChannel) {
                for (float threshold : new float[]{0.30F, 0.60F, 0.90F}) {
                    float tickX = labelLeft + meterWidth * threshold;
                    modern.setColor(shownRatio >= threshold ? tickOnFill : tickOnTrack);
                    modern.fillRoundRect(tickX - 0.5F, meterTop, tickX + 0.5F, meterTop + meterHeight, 0.2F);
                }
            }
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
        ArmorStats stats = com.raidpack.armor.ArmorProgression.effective(stack);
        if (stats == null) {
            return List.of();
        }
        ArmorProfile profile = com.raidpack.armor.ArmorProgression.profile(stack);
        boolean intact = profile != null && com.raidpack.armor.ArmorDurability.protectionFactor(stack) > 0.0F;
        float physicalCap = com.raidpack.armor.ArmorBalanceRules.physicalProtectionCap(
                intact ? profile.suitClass() : null);
        List<Protection> protections = new ArrayList<>();
        for (ProtectionVisuals type : ProtectionVisuals.values()) {
            float fraction = type.fraction(stats);
            boolean physical = type == ProtectionVisuals.BULLET || type == ProtectionVisuals.RUPTURE;
            boolean channel = !physical && type != ProtectionVisuals.ANOMALY;
            protections.add(new Protection(type, fraction,
                    channel ? ArmorStats.protectionLevel(fraction) : -1,
                    physical ? physicalCap : 0.0F));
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
            // Center the 10 px glyph on the 8 px label's visual cap height.
            ArmorUpgradeIcon.draw(graphics, x, y - 1, ROW_ICON_SIZE, color);
        }
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, int x, int y,
                                 int color, int size) {
        // Minecraft treats text alpha < 4 as unspecified (0xFF opaque); skip tiny alpha to avoid flashes.
        if (((color >>> 24) & 0xFF) < 4) {
            return;
        }
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale),
                Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }
}
