package com.example.examplemod.client;

import com.example.examplemod.content.artefact.ArtefactContainerItem;
import com.example.examplemod.content.artefact.ArtefactItem;
import com.example.examplemod.content.artefact.ArtefactProperties;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

final class ArtefactPresentation {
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
                        "artefact.examplemod.category." + category.name().toLowerCase(Locale.ROOT)).getString()));
            }
            var profile = artefact.profile();
            var effects = profile.at(ArtefactItem.brightness(stack));
            // Every stat of the spread, in enum order; a stat clamped to zero is not noise worth a row.
            for (Stat stat : profile.values().keySet()) {
                if (effects.quarters(stat) != 0) addEffect(stat, effects, rows);
            }
        } else if (stack.getItem() instanceof ArtefactContainerItem) {
            long occupied = ArtefactContainerItem.contents(stack).stream().filter(item -> !item.isEmpty()).count();
            rows.add(row("chambers", occupied + "/" + ArtefactProperties.CAPACITY));
        }
    }

    private static void addEffect(Stat stat, ArtefactProperties.Effects effects, List<GlassHoverCard.Row> rows) {
        int quarters = effects.quarters(stat);
        rows.add(GlassHoverCard.Row.of(Component.translatable(stat.titleKey()).getString(), signed(quarters),
                color(stat, quarters), tone(stat, quarters)));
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
        int value = Math.abs(quarters);
        String sign = quarters < 0 ? "−" : quarters > 0 ? "+" : "";
        String fraction = switch (value % 4) {
            case 1 -> "25";
            case 2 -> "5";
            case 3 -> "75";
            default -> "";
        };
        boolean comma = Minecraft.getInstance().getLanguageManager().getSelected().startsWith("ru");
        return sign + (value / 4) + (fraction.isEmpty() ? "" : (comma ? "," : ".") + fraction) + "%";
    }

    private static GlassHoverCard.Row row(String key, String value) {
        return new GlassHoverCard.Row(Component.translatable("artefact.examplemod." + key).getString(), value,
                FieldInventoryTheme.TEXT);
    }
}
