package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorProgression;
import com.raidpack.armor.ArmorStats;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Redesigned character statistics panel for the inventory "СТАТЫ" tab.
 *
 * <p>Shows physical and anomalous protection channels with tier markers and
 * artefact deltas, followed by a dedicated icon-backed list of worn artefact
 * influences and epic passive traits. Every row highlights on hover and exposes
 * a rich {@link GlassHoverCard} explanation.</p>
 */
final class CharacterStatsPanel {
    private static final int ICON_SOURCE_SIZE = 128;
    private static final int PROTECTION_ICON_SOURCE_SIZE = 64;

    private static final int PAD_X = 14;
    private static final int ROW_INSET_X = 10;
    private static final int PROTECTION_ROW_HEIGHT = 23;
    private static final int PROTECTION_ROW_GAP = 2;
    private static final int INFLUENCE_ROW_HEIGHT = 19;
    private static final int INFLUENCE_ROW_GAP = 2;
    private static final int INFLUENCE_ROW_PITCH = INFLUENCE_ROW_HEIGHT + INFLUENCE_ROW_GAP;

    private static final int COLOR_TEXT = FieldInventoryTheme.TEXT;
    private static final int COLOR_TEXT_HOVER = 0xFFFFFFFF;
    private static final int COLOR_MUTED = FieldInventoryTheme.MUTED;
    private static final int COLOR_DIM = FieldInventoryTheme.DIM;
    private static final int COLOR_ACCENT = FieldInventoryTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    private static final int COLOR_ROW_HOVER = 0x483A2B14;
    private static final int COLOR_UNIQUE_FILL = 0x1EFFAF32;
    private static final int COLOR_UNIQUE_HOVER = 0x38FFAF32;
    private static final int COLOR_METER_TRACK = 0x62090A0C;
    private static final int COLOR_TICK_ON_FILL = 0x880E0F11;
    private static final int COLOR_TICK_ON_TRACK = 0x4C7A7E84;

    private static final ResourceLocation ICON_UNIQUE_TRAIT = statIcon("unique_trait");
    private static final Map<Stat, ResourceLocation> STAT_ICONS = new EnumMap<>(Stat.class);

    static {
        STAT_ICONS.put(Stat.MAX_HEALTH, statIcon("max_health"));
        STAT_ICONS.put(Stat.COMBAT_STABILITY, statIcon("combat_stability"));
        STAT_ICONS.put(Stat.MOVE_SPEED, statIcon("move_speed"));
        STAT_ICONS.put(Stat.SPRINT, statIcon("sprint"));
        STAT_ICONS.put(Stat.HEALING_SPEED, statIcon("healing_speed"));
        STAT_ICONS.put(Stat.REGEN, statIcon("regen"));
        STAT_ICONS.put(Stat.INFECTION_CLEARANCE, statIcon("infection_clearance"));
        STAT_ICONS.put(Stat.DETOXIFICATION, statIcon("detoxification"));
        STAT_ICONS.put(Stat.METABOLISM, statIcon("metabolism"));
    }

    private record InfluenceSpec(Stat stat, String descKey) { }

    private static final List<InfluenceSpec> INFLUENCE_ORDER = List.of(
            new InfluenceSpec(Stat.MAX_HEALTH, "g1.inventory.influence_max_health.desc"),
            new InfluenceSpec(Stat.COMBAT_STABILITY, "g1.inventory.influence_stability.desc"),
            new InfluenceSpec(Stat.MOVE_SPEED, "g1.inventory.influence_move_speed.desc"),
            new InfluenceSpec(Stat.SPRINT, "g1.inventory.influence_sprint.desc"),
            new InfluenceSpec(Stat.HEALING_SPEED, "g1.inventory.influence_healing.desc"),
            new InfluenceSpec(Stat.REGEN, "g1.inventory.influence_regen.desc"),
            new InfluenceSpec(Stat.INFECTION_CLEARANCE, "g1.inventory.influence_clearance.desc"),
            new InfluenceSpec(Stat.DETOXIFICATION, "g1.inventory.influence_detox.desc"),
            new InfluenceSpec(Stat.METABOLISM, "g1.inventory.influence_metabolism.desc"));

    record HoveredStat(GlassHoverCard.Content card, int[] anchorRect) { }

    private int influenceScroll;
    private int lastMaxScroll;
    private HoveredStat hoveredStat;

    private static ResourceLocation statIcon(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/icons/" + name + ".png");
    }

    private static String tr(String key) {
        return Component.translatable(key).getString();
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    void resetScroll() {
        influenceScroll = 0;
        hoveredStat = null;
    }

    HoveredStat hoveredStat() {
        return hoveredStat;
    }

    void clearHover() {
        hoveredStat = null;
    }

    boolean handleScroll(double designX, double designY, double scrollDelta,
                         int panelLeft, int panelTop, int panelRight, int panelBottom) {
        if (designX < panelLeft || designX >= panelRight
                || designY < panelTop || designY >= panelBottom) {
            return false;
        }
        if (lastMaxScroll > 0 && scrollDelta != 0.0D) {
            int step = INFLUENCE_ROW_PITCH;
            influenceScroll = Math.max(0, Math.min(lastMaxScroll,
                    influenceScroll - (int) Math.signum(scrollDelta) * step));
        }
        // Consume wheel over the stats panel so scrolling never switches weapons accidentally.
        return true;
    }

    void render(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                ItemStack armorStack, ItemStack containerStack,
                int panelLeft, int panelTop, int panelRight, int panelBottom,
                double designMouseX, double designMouseY,
                float originX, float originY, float layoutScale, boolean allowHover) {
        hoveredStat = null;

        ArmorStats armorStats = ArmorProgression.effective(armorStack);
        if (armorStats == null) {
            armorStats = ArmorStats.none();
        }
        com.raidpack.armor.ArmorProfile armorProfile = ArmorProgression.profile(armorStack);
        boolean armorIntact = armorProfile != null
                && com.raidpack.armor.ArmorDurability.protectionFactor(armorStack) > 0.0F;
        float physicalCap = com.raidpack.armor.ArmorBalanceRules.physicalProtectionCap(
                armorIntact ? armorProfile.suitClass() : null);
        ArtefactProperties.Effects artefactEffects = ArtefactContainerItem.effects(containerStack);

        int innerLeft = panelLeft + PAD_X;
        int innerRight = panelRight - PAD_X;
        int rowLeft = panelLeft + ROW_INSET_X;
        int rowRight = panelRight - ROW_INSET_X;

        // Header: shield emblem, title, and equipped suit label on the right.
        ProtectionVisuals.drawIcon(graphics, ProtectionVisuals.SHIELD, innerLeft, panelTop + 11, 14, 1.0F);
        String title = tr("g1.inventory.stats_title");
        int titleX = innerLeft + 20;
        drawText(graphics, font, title, titleX, panelTop + 14, COLOR_TEXT);

        String suitLabel = armorStack == null || armorStack.isEmpty()
                ? tr("g1.inventory.stats_no_suit")
                : GlassHoverCard.titleOf(armorStack);
        int maxSuitWidth = Math.max(24, innerRight - (titleX + font.width(title) + 8));
        drawScaledRightEllipsized(graphics, font, suitLabel, innerRight, panelTop + 15,
                maxSuitWidth, 0.85F, armorStack == null || armorStack.isEmpty() ? COLOR_DIM : COLOR_MUTED);

        graphics.fill(innerLeft, panelTop + 30, innerRight, panelTop + 31, FieldInventoryTheme.DIVIDER);

        // Section 1: Physical protection (Bullet, Rupture)
        int y = panelTop + 36;
        drawScaledText(graphics, font, tr("g1.inventory.physical_protection"), innerLeft, y, 0.80F, COLOR_MUTED);
        y += 10;
        for (ProtectionVisuals type : ProtectionVisuals.values()) {
            if (type == ProtectionVisuals.BIO) {
                y += 5;
                drawScaledText(graphics, font, tr("g1.inventory.anomaly_effects"), innerLeft, y, 0.80F, COLOR_MUTED);
                y += 10;
            }
            drawProtectionRow(graphics, modern, font, type, armorStats, artefactEffects, physicalCap,
                    rowLeft, y, rowRight, innerLeft, innerRight, designMouseX, designMouseY, allowHover);
            y += PROTECTION_ROW_HEIGHT + PROTECTION_ROW_GAP;
        }

        // Divider before Artefact Influence
        int dividerY = y + 4;
        graphics.fill(innerLeft, dividerY, innerRight, dividerY + 1, FieldInventoryTheme.DIVIDER);

        // Section 3: Artefact influences & epic unique traits
        int artefactHeaderY = dividerY + 6;
        drawScaledText(graphics, font, tr("g1.inventory.artefact_influence"),
                innerLeft, artefactHeaderY, 0.80F, COLOR_MUTED);

        if (containerStack != null && containerStack.getItem() instanceof ArtefactContainerItem) {
            long occupied = ArtefactContainerItem.contents(containerStack).stream()
                    .filter(stack -> !stack.isEmpty()).count();
            String counter = occupied + "/" + ArtefactProperties.CAPACITY;
            drawScaledRight(graphics, font, counter, innerRight, artefactHeaderY, 0.80F,
                    occupied > 0 ? COLOR_ACCENT : COLOR_DIM);
        }

        int listTop = artefactHeaderY + 11;
        int listBottom = panelBottom - 11;
        drawArtefactSection(graphics, modern, font, artefactEffects,
                panelLeft, panelRight, rowLeft, rowRight, innerLeft, innerRight,
                listTop, listBottom, designMouseX, designMouseY, originX, originY, layoutScale, allowHover);
    }

    private void drawProtectionRow(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                   ProtectionVisuals type, ArmorStats armorStats,
                                   ArtefactProperties.Effects artefactEffects, float physicalCap,
                                   int rowLeft, int rowTop, int rowRight, int innerLeft, int innerRight,
                                   double designMouseX, double designMouseY, boolean allowHover) {
        int rowBottom = rowTop + PROTECTION_ROW_HEIGHT;
        boolean hovered = allowHover && inside(designMouseX, designMouseY, rowLeft, rowTop, rowRight, rowBottom);
        if (hovered) {
            drawHoverPlate(modern, rowLeft, rowTop, rowRight, rowBottom, COLOR_ROW_HOVER, COLOR_ACCENT_SOFT);
        }

        float suitFraction = type.fraction(armorStats);
        int artefactQuarters = artefactProtectionQuarters(type, artefactEffects);
        boolean additive = type == ProtectionVisuals.BULLET || type == ProtectionVisuals.RUPTURE;
        float totalRatio = combinedProtection(suitFraction, artefactQuarters, additive, physicalCap);

        type.draw(graphics, innerLeft, rowTop + 3, 16);

        int textLeft = innerLeft + 22;
        drawText(graphics, font, type.label(), textLeft, rowTop + 2, hovered ? COLOR_TEXT_HOVER : COLOR_TEXT);

        String valueText = Math.round(totalRatio * 100.0F) + "%";
        int valueWidth = font.width(valueText);
        int valueLeft = innerRight - valueWidth;
        drawText(graphics, font, valueText, valueLeft, rowTop + 2,
                totalRatio > 0.001F ? (hovered ? COLOR_TEXT_HOVER : COLOR_TEXT) : COLOR_DIM);

        // Compact badge to the left of the percentage: tier pill for contamination channels,
        // or signed artefact contribution delta for physical/anomaly protection.
        if (isContaminationChannel(type)) {
            int level = ArmorStats.protectionLevel(totalRatio);
            if (level >= 1) {
                String tier = romanTier(level);
                int pillTextW = Math.round(font.width(tier) * 0.78F);
                int pillW = Math.max(12, pillTextW + 6);
                int pillRight = valueLeft - 5;
                int pillLeft = pillRight - pillW;
                int pillTop = rowTop + 1;
                int pillBottom = rowTop + 11;
                GlassTheme.fillRoundRect(modern, pillLeft, pillTop, pillRight, pillBottom, 0x28FFAF32, 2.0F);
                modern.setColor(0x70FFAF32);
                modern.setStrokeWidth(0.55F);
                modern.strokeRoundRect(pillLeft + 0.5F, pillTop + 0.5F, pillRight - 0.5F, pillBottom - 0.5F, 2.0F);
                drawScaledCentered(graphics, font, tier, (pillLeft + pillRight) * 0.5F, pillTop + 2, 0.78F, COLOR_ACCENT);
            }
        } else if (artefactQuarters != 0) {
            Stat stat = protectionArtefactStat(type);
            String delta = ArtefactPresentation.signed(artefactQuarters);
            int deltaColor = ArtefactPresentation.color(stat, artefactQuarters);
            drawScaledRight(graphics, font, delta, valueLeft - 5, rowTop + 3, 0.80F, deltaColor);
        }

        // Full-width rounded meter under the label + value
        float meterLeft = textLeft;
        float meterRight = innerRight;
        float meterWidth = meterRight - meterLeft;
        float meterTop = rowTop + 15.5F;
        float meterHeight = 3.5F;
        modern.setColor(COLOR_METER_TRACK);
        modern.fillRoundRect(meterLeft, meterTop, meterRight, meterTop + meterHeight, 1.5F);
        float fillWidth = meterWidth * Math.max(0.0F, Math.min(1.0F, totalRatio));
        if (fillWidth > 0.5F) {
            modern.setColor(type.color);
            modern.fillRoundRect(meterLeft, meterTop, meterLeft + fillWidth, meterTop + meterHeight, 1.5F);
        }

        // Subtle 30% / 60% / 90% threshold notches on contamination channels
        if (isContaminationChannel(type)) {
            for (float threshold : new float[]{0.30F, 0.60F, 0.90F}) {
                float tickX = meterLeft + meterWidth * threshold;
                boolean covered = totalRatio >= threshold;
                modern.setColor(covered ? COLOR_TICK_ON_FILL : COLOR_TICK_ON_TRACK);
                modern.fillRoundRect(tickX - 0.5F, meterTop, tickX + 0.5F, meterTop + meterHeight, 0.2F);
            }
        }

        if (hovered) {
            hoveredStat = new HoveredStat(
                    buildProtectionCard(type, suitFraction, artefactQuarters, totalRatio),
                    new int[]{rowLeft, rowTop, rowRight, rowBottom});
        }
    }

    private void drawArtefactSection(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                     ArtefactProperties.Effects effects,
                                     int panelLeft, int panelRight, int rowLeft, int rowRight,
                                     int innerLeft, int innerRight, int listTop, int listBottom,
                                     double designMouseX, double designMouseY,
                                     float originX, float originY, float layoutScale, boolean allowHover) {
        List<InfluenceSpec> activeInfluences = new ArrayList<>();
        for (InfluenceSpec spec : INFLUENCE_ORDER) {
            if (effects.quarters(spec.stat()) != 0) {
                activeInfluences.add(spec);
            }
        }
        List<UniqueEffect> activeUniques = new ArrayList<>(effects.uniques());

        int totalRows = activeInfluences.size() + activeUniques.size();
        int viewportHeight = Math.max(1, listBottom - listTop);
        if (totalRows == 0) {
            lastMaxScroll = 0;
            influenceScroll = 0;
            int emptyTop = listTop + 6;
            int emptyBottom = Math.min(listBottom, emptyTop + 26);
            GlassTheme.fillRoundRect(modern, rowLeft, emptyTop, rowRight, emptyBottom, 0x3408090B, 3.5F);
            modern.setColor(0x4E3A3D42);
            modern.setStrokeWidth(0.55F);
            modern.strokeRoundRect(rowLeft + 0.5F, emptyTop + 0.5F, rowRight - 0.5F, emptyBottom - 0.5F, 3.5F);
            String emptyText = tr("g1.inventory.stats_no_artefacts");
            drawScaledCentered(graphics, font, emptyText,
                    (rowLeft + rowRight) * 0.5F, emptyTop + 9, 0.90F, COLOR_DIM);
            return;
        }

        int contentHeight = totalRows * INFLUENCE_ROW_PITCH - INFLUENCE_ROW_GAP;
        lastMaxScroll = Math.max(0, contentHeight - viewportHeight);
        influenceScroll = Math.max(0, Math.min(influenceScroll, lastMaxScroll));

        boolean hasScroll = lastMaxScroll > 0;
        int effectiveRowRight = hasScroll ? rowRight - 6 : rowRight;
        int effectiveInnerRight = hasScroll ? innerRight - 6 : innerRight;
        boolean mouseInViewport = allowHover
                && inside(designMouseX, designMouseY, rowLeft, listTop, effectiveRowRight, listBottom);

        graphics.enableScissor(
                (int) Math.floor(originX + panelLeft * layoutScale),
                (int) Math.floor(originY + listTop * layoutScale),
                (int) Math.ceil(originX + panelRight * layoutScale),
                (int) Math.ceil(originY + listBottom * layoutScale));
        try {
            int rowIndex = 0;
            for (InfluenceSpec spec : activeInfluences) {
                int rowTop = listTop + rowIndex * INFLUENCE_ROW_PITCH - influenceScroll;
                int rowBottom = rowTop + INFLUENCE_ROW_HEIGHT;
                rowIndex++;
                if (rowBottom <= listTop || rowTop >= listBottom) {
                    continue;
                }
                int quarters = effects.quarters(spec.stat());
                boolean hovered = mouseInViewport
                        && inside(designMouseX, designMouseY, rowLeft, rowTop, effectiveRowRight, rowBottom);
                if (hovered) {
                    drawHoverPlate(modern, rowLeft, rowTop, effectiveRowRight, rowBottom,
                            COLOR_ROW_HOVER, COLOR_ACCENT_SOFT);
                }

                int signColor = ArtefactPresentation.color(spec.stat(), quarters);
                ResourceLocation icon = STAT_ICONS.get(spec.stat());
                drawTintedStatIcon(graphics, icon, innerLeft, rowTop + 3, 13,
                        hovered ? brighten(signColor) : signColor);

                String value = formatInfluenceValue(spec.stat(), quarters);
                int valueW = font.width(value);
                int labelX = innerLeft + 19;
                int maxLabelW = Math.max(24, effectiveInnerRight - valueW - labelX - 6);
                String label = ellipsize(font, Component.translatable(spec.stat().titleKey()).getString(), maxLabelW);

                drawText(graphics, font, label, labelX, rowTop + 5, hovered ? COLOR_TEXT_HOVER : COLOR_TEXT);
                drawText(graphics, font, value, effectiveInnerRight - valueW, rowTop + 5, signColor);

                if (hovered) {
                    int clampedTop = Math.max(listTop, rowTop);
                    int clampedBottom = Math.min(listBottom, rowBottom);
                    hoveredStat = new HoveredStat(
                            buildInfluenceCard(spec, quarters, value, icon, signColor),
                            new int[]{rowLeft, clampedTop, effectiveRowRight, clampedBottom});
                }
            }

            for (UniqueEffect unique : activeUniques) {
                int rowTop = listTop + rowIndex * INFLUENCE_ROW_PITCH - influenceScroll;
                int rowBottom = rowTop + INFLUENCE_ROW_HEIGHT;
                rowIndex++;
                if (rowBottom <= listTop || rowTop >= listBottom) {
                    continue;
                }
                boolean hovered = mouseInViewport
                        && inside(designMouseX, designMouseY, rowLeft, rowTop, effectiveRowRight, rowBottom);
                drawHoverPlate(modern, rowLeft, rowTop, effectiveRowRight, rowBottom,
                        hovered ? COLOR_UNIQUE_HOVER : COLOR_UNIQUE_FILL,
                        hovered ? COLOR_ACCENT : 0x5CFFAF32);

                drawTintedStatIcon(graphics, ICON_UNIQUE_TRAIT, innerLeft, rowTop + 3, 13,
                        hovered ? FieldInventoryTheme.ACCENT_BRIGHT : COLOR_ACCENT);

                int labelX = innerLeft + 19;
                int maxLabelW = Math.max(24, effectiveInnerRight - labelX - 4);
                String label = ellipsize(font, Component.translatable(unique.titleKey()).getString(), maxLabelW);
                drawText(graphics, font, label, labelX, rowTop + 5, hovered ? 0xFFFFDDA0 : COLOR_ACCENT);

                if (hovered) {
                    int clampedTop = Math.max(listTop, rowTop);
                    int clampedBottom = Math.min(listBottom, rowBottom);
                    hoveredStat = new HoveredStat(
                            buildUniqueCard(unique),
                            new int[]{rowLeft, clampedTop, effectiveRowRight, clampedBottom});
                }
            }
        } finally {
            graphics.flush();
            graphics.disableScissor();
        }

        if (hasScroll) {
            int trackX = panelRight - 7;
            int thumbHeight = Math.max(18, Math.round(viewportHeight * (viewportHeight / (float) contentHeight)));
            int thumbTop = listTop + Math.round((viewportHeight - thumbHeight) * (influenceScroll / (float) lastMaxScroll));
            modern.setColor(0x4C08090B);
            modern.fillRoundRect(trackX, listTop, trackX + 2.5F, listBottom, 1.2F);
            modern.setColor(COLOR_ACCENT);
            modern.fillRoundRect(trackX, thumbTop, trackX + 2.5F, thumbTop + thumbHeight, 1.2F);
        }
    }

    private static GlassHoverCard.Content buildProtectionCard(ProtectionVisuals type,
                                                              float suitFraction,
                                                              int artefactQuarters,
                                                              float totalRatio) {
        String subtitle = (type == ProtectionVisuals.BULLET || type == ProtectionVisuals.RUPTURE)
                ? tr("g1.inventory.physical_protection")
                : tr("g1.inventory.anomaly_effects");
        String descKey = protectionDescKey(type);
        List<GlassHoverCard.Row> rows = new ArrayList<>();
        rows.add(GlassHoverCard.Row.of(
                tr("g1.inventory.stats_row_suit"),
                Math.round(suitFraction * 100.0F) + "%",
                COLOR_TEXT, GlassHoverCard.Tone.NEUTRAL));

        if (!isContaminationChannel(type)) {
            if (artefactQuarters != 0) {
                Stat stat = protectionArtefactStat(type);
                rows.add(GlassHoverCard.Row.of(
                        tr("g1.inventory.stats_row_artefacts"),
                        ArtefactPresentation.signed(artefactQuarters),
                        ArtefactPresentation.color(stat, artefactQuarters),
                        ArtefactPresentation.tone(stat, artefactQuarters)));
            }
            rows.add(GlassHoverCard.Row.of(
                    tr("g1.inventory.stats_row_total"),
                    Math.round(totalRatio * 100.0F) + "%",
                    COLOR_ACCENT, GlassHoverCard.Tone.ACCENT));
        } else {
            int level = ArmorStats.protectionLevel(totalRatio);
            String levelValue = level == 0
                    ? tr("g1.inventory.stats_level_none")
                    : tr("g1.inventory.stats_level_tier", romanTier(level), String.valueOf(level));
            rows.add(GlassHoverCard.Row.of(
                    tr("g1.inventory.stats_row_level"),
                    levelValue,
                    level > 0 ? COLOR_ACCENT : COLOR_MUTED,
                    level > 0 ? GlassHoverCard.Tone.ACCENT : GlassHoverCard.Tone.NEUTRAL));
            if (level < 3) {
                rows.add(GlassHoverCard.Row.of(
                        tr("g1.inventory.stats_row_next_level"),
                        ((level + 1) * 30) + "%",
                        COLOR_TEXT, GlassHoverCard.Tone.NEUTRAL));
            }
        }

        GlassHoverCard.BadgeIcon badge = new GlassHoverCard.BadgeIcon(
                type.icon, PROTECTION_ICON_SOURCE_SIZE, 0xFFFFFFFF);
        return GlassHoverCard.ofStat(badge, type.label(), subtitle, GlassHoverCard.Tone.NEUTRAL,
                tr(descKey), rows);
    }

    private static GlassHoverCard.Content buildInfluenceCard(InfluenceSpec spec, int quarters,
                                                             String formattedValue,
                                                             ResourceLocation icon, int signColor) {
        GlassHoverCard.Tone tone = ArtefactPresentation.tone(spec.stat(), quarters);
        List<GlassHoverCard.Row> rows = List.of(GlassHoverCard.Row.of(
                tr("g1.inventory.stats_row_effect"), formattedValue, signColor, tone));
        GlassHoverCard.BadgeIcon badge = icon == null ? null
                : new GlassHoverCard.BadgeIcon(icon, ICON_SOURCE_SIZE, signColor);
        return GlassHoverCard.ofStat(badge,
                Component.translatable(spec.stat().titleKey()).getString(),
                tr("g1.inventory.artefact_influence"),
                tone, tr(spec.descKey()), rows);
    }

    private static GlassHoverCard.Content buildUniqueCard(UniqueEffect unique) {
        GlassHoverCard.BadgeIcon badge = new GlassHoverCard.BadgeIcon(
                ICON_UNIQUE_TRAIT, ICON_SOURCE_SIZE, COLOR_ACCENT);
        return GlassHoverCard.ofStat(badge,
                Component.translatable(unique.titleKey()).getString(),
                tr("g1.inventory.stats_unique_subtitle"),
                GlassHoverCard.Tone.ACCENT,
                Component.translatable(unique.descriptionKey()).getString(),
                List.of());
    }

    /**
     * Bulletproofing and rupture protection add onto the suit fraction under
     * the shared 95% ceiling; anomaly protection multiplies after the suit.
     * Display-only, matching the combat event; never applied twice.
     */
    private static float combinedProtection(float armorFraction, int quarters, boolean additive, float physicalCap) {
        if (additive) {
            float cap = Math.min(ArmorStats.MAX_PROTECTION, Math.max(0.0F, physicalCap));
            return Math.max(0.0F, Math.min(cap, armorFraction + quarters / 400.0F));
        }
        float total = 1.0F - (1.0F - armorFraction) * Math.max(0.20F, Math.min(1.80F, 1.0F - quarters / 400.0F));
        return Math.max(0.0F, Math.min(ArmorStats.MAX_PROTECTION, total));
    }

    private static int artefactProtectionQuarters(ProtectionVisuals type, ArtefactProperties.Effects effects) {
        return switch (type) {
            case BULLET -> effects.quarters(Stat.BULLET_PROTECTION);
            case RUPTURE -> effects.quarters(Stat.RUPTURE_PROTECTION);
            case ANOMALY -> effects.quarters(Stat.ANOMALY_PROTECTION);
            case BIO, THERMAL, RADIATION, PSI -> 0;
        };
    }

    private static Stat protectionArtefactStat(ProtectionVisuals type) {
        return switch (type) {
            case BULLET -> Stat.BULLET_PROTECTION;
            case RUPTURE -> Stat.RUPTURE_PROTECTION;
            case ANOMALY -> Stat.ANOMALY_PROTECTION;
            default -> Stat.ANOMALY_PROTECTION;
        };
    }

    private static boolean isContaminationChannel(ProtectionVisuals type) {
        return type == ProtectionVisuals.BIO || type == ProtectionVisuals.THERMAL
                || type == ProtectionVisuals.RADIATION || type == ProtectionVisuals.PSI;
    }

    private static String protectionDescKey(ProtectionVisuals type) {
        return switch (type) {
            case BULLET -> "g1.protection.bullet.desc";
            case RUPTURE -> "g1.protection.rupture.desc";
            case BIO -> "g1.protection.bio.desc";
            case ANOMALY -> "g1.protection.anomaly.desc";
            case THERMAL -> "g1.protection.thermal.desc";
            case RADIATION -> "g1.protection.radiation.desc";
            case PSI -> "g1.protection.psi.desc";
        };
    }

    private static String formatInfluenceValue(Stat stat, int quarters) {
        if (stat == Stat.REGEN) {
            return tr("g1.artefact.per_second", ArtefactPresentation.regenPercent(quarters));
        }
        if (stat == Stat.INFECTION_CLEARANCE) {
            return tr("g1.artefact.per_second", ArtefactPresentation.signedUnits(quarters));
        }
        return ArtefactPresentation.signed(quarters);
    }

    private static String romanTier(int level) {
        return switch (Math.max(1, Math.min(4, level))) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> "IV";
        };
    }

    private static void drawHoverPlate(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                                       int fill, int border) {
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, fill, 3.5F);
        modern.setColor(border);
        modern.setStrokeWidth(0.65F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 3.5F);
    }

    private static void drawTintedStatIcon(GuiGraphics graphics, ResourceLocation texture,
                                           int x, int y, int size, int argb) {
        if (texture == null || size <= 0) {
            return;
        }
        float alpha = ((argb >>> 24) & 0xFF) / 255.0F;
        float red = ((argb >>> 16) & 0xFF) / 255.0F;
        float green = ((argb >>> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        SmoothGuiTextures.drawTinted(graphics, texture, red, green, blue, alpha, () ->
                graphics.blit(texture, x, y, size, size,
                        0.0F, 0.0F, ICON_SOURCE_SIZE, ICON_SOURCE_SIZE, ICON_SOURCE_SIZE, ICON_SOURCE_SIZE));
    }

    private static int brighten(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, ((argb >>> 16) & 0xFF) + 28);
        int g = Math.min(255, ((argb >>> 8) & 0xFF) + 28);
        int b = Math.min(255, (argb & 0xFF) + 28);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, false);
    }

    private static void drawScaledText(GuiGraphics graphics, Font font, String text,
                                       float x, float y, float scale, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.drawString(font, Component.literal(text), 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawScaledRight(GuiGraphics graphics, Font font, String text,
                                        float right, float y, float scale, int color) {
        float width = font.width(text) * scale;
        drawScaledText(graphics, font, text, right - width, y, scale, color);
    }

    private static void drawScaledCentered(GuiGraphics graphics, Font font, String text,
                                           float centerX, float y, float scale, int color) {
        float width = font.width(text) * scale;
        drawScaledText(graphics, font, text, centerX - width * 0.5F, y, scale, color);
    }

    private static void drawScaledRightEllipsized(GuiGraphics graphics, Font font, String text,
                                                  float right, float y, int maxWidth, float scale, int color) {
        String fitted = ellipsize(font, text, Math.round(maxWidth / scale));
        drawScaledRight(graphics, font, fitted, right, y, scale, color);
    }

    private static String ellipsize(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || font.width(text) <= maxWidth) {
            return text == null ? "" : text;
        }
        String ellipsis = "…";
        int ellipsisW = font.width(ellipsis);
        if (maxWidth <= ellipsisW) {
            return ellipsis;
        }
        String trimmed = font.plainSubstrByWidth(text, maxWidth - ellipsisW).stripTrailing();
        return trimmed + ellipsis;
    }
}
