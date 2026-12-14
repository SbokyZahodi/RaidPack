package com.raidpack.client;

import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

final class ArtefactPresentation {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    private ArtefactPresentation() {}

    static GlassHoverCard.ArtefactGrade grade(ItemStack stack) {
        if (stack.getItem() instanceof ArtefactItem artefact) {
            int brightness = ArtefactProperties.normalizeBrightness(ArtefactItem.brightness(stack));
            return new GlassHoverCard.ArtefactGrade(artefact.profile().tier(), brightness);
        }
        if (stack.getItem() instanceof ArtefactContainerItem container) {
            return new GlassHoverCard.ArtefactGrade(container.tier(), -1);
        }
        return null;
    }

    static void addRows(ItemStack stack, List<GlassHoverCard.Row> rows) {
        if (stack.getItem() instanceof ArtefactItem artefact) {
            var category = artefact.category();
            if (category != null) {
                rows.add(row("category", Component.translatable(
                        "artefact.raidpack.category." + category.name().toLowerCase(Locale.ROOT)).getString()));
            }
            var profile = artefact.profile();
            var effects = profile.at(ArtefactItem.brightness(stack));
            // Every stat in catalogue order (core first), styled by usefulness alone.
            for (Stat stat : profile.values().keySet()) {
                if (effects.quarters(stat) != 0) addEffect(stat, effects, rows);
            }
            if (profile.uniqueEffect() != null) {
                addUnique(profile.uniqueEffect(), rows);
            }
        } else if (stack.getItem() instanceof ArtefactContainerItem) {
            rows.add(GlassHoverCard.Row.of(
                    Component.translatable("artefact.raidpack.container.death").getString(),
                    Component.translatable("artefact.raidpack.container.keeps_on_death").getString(),
                    GlassHoverCard.POSITIVE_COLOR, GlassHoverCard.Tone.POSITIVE));
            long occupied = ArtefactContainerItem.contents(stack).stream().filter(item -> !item.isEmpty()).count();
            rows.add(row("chambers", occupied + "/" + ArtefactProperties.CAPACITY));
            ArtefactProperties.Effects effects = ArtefactContainerItem.effects(stack);
            for (Stat stat : ArtefactProperties.Stat.values()) {
                if (effects.quarters(stat) != 0) addEffect(stat, effects, rows);
            }
            for (UniqueEffect unique : effects.uniques()) {
                addUnique(unique, rows);
            }
        }
    }

    private static void addEffect(Stat stat, ArtefactProperties.Effects effects, List<GlassHoverCard.Row> rows) {
        int quarters = effects.quarters(stat);
        rows.add(GlassHoverCard.Row.of(Component.translatable(stat.titleKey()).getString(),
                displayValue(stat, quarters), color(stat, quarters), tone(stat, quarters)));
    }

    private static void addUnique(UniqueEffect unique, List<GlassHoverCard.Row> rows) {
        rows.add(GlassHoverCard.Row.of(
                Component.translatable(unique.titleKey()).getString(),
                Component.translatable(unique.descriptionKey()).getString(),
                GlassHoverCard.AMBER, GlassHoverCard.Tone.ACCENT));
    }

    private static String displayValue(Stat stat, int quarters) {
        if (stat == Stat.REGEN) {
            return tr("g1.artefact.per_second", regenPercent(quarters));
        }
        if (stat == Stat.INFECTION_CLEARANCE) {
            return tr("g1.artefact.per_second", signedUnits(quarters));
        }
        return signed(quarters);
    }

    static String regenPercent(int quarters) {
        int tenths = Math.round(Math.abs(quarters) * 10 / 80.0F);
        String sign = quarters < 0 ? "−" : quarters > 0 ? "+" : "";
        int whole = tenths / 10;
        int fraction = tenths % 10;
        if (fraction == 0) return sign + whole + "%";
        return sign + whole + (commaSeparator() ? "," : ".") + fraction + "%";
    }

    static GlassHoverCard.Tone tone(Stat stat, int quarters) {
        if (quarters == 0) return GlassHoverCard.Tone.NEUTRAL;
        return stat.beneficial(quarters) ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEGATIVE;
    }

    static int color(Stat stat, int quarters) {
        if (quarters == 0) return FieldInventoryTheme.MUTED;
        return stat.beneficial(quarters) ? GlassHoverCard.POSITIVE_COLOR : GlassHoverCard.NEGATIVE_COLOR;
    }

    static String signed(int quarters) {
        return signedUnits(quarters) + "%";
    }

    static String signedUnits(int quarters) {
        int value = Math.abs(quarters);
        String sign = quarters < 0 ? "−" : quarters > 0 ? "+" : "";
        String fraction = switch (value % 4) {
            case 1 -> "25";
            case 2 -> "5";
            case 3 -> "75";
            default -> "";
        };
        return sign + (value / 4) + (fraction.isEmpty() ? "" : (commaSeparator() ? "," : ".") + fraction);
    }

    private static boolean commaSeparator() {
        return Minecraft.getInstance().getLanguageManager().getSelected().startsWith("ru");
    }

    private static GlassHoverCard.Row row(String key, String value) {
        return new GlassHoverCard.Row(Component.translatable("artefact.raidpack." + key).getString(), value,
                FieldInventoryTheme.TEXT);
    }
}
