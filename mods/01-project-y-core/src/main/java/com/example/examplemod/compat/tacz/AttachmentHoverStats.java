package com.example.examplemod.compat.tacz;

import com.example.examplemod.client.GlassHoverCard;
import com.example.examplemod.client.GlassTheme;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.modifier.JsonProperty;
import com.tacz.guns.resource.pojo.data.attachment.Modifier;
import com.tacz.guns.resource.pojo.data.gun.InaccuracyType;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/** Reads the active TaCZ pack data without invoking its vanilla tooltip renderer. */
public final class AttachmentHoverStats {
    private AttachmentHoverStats() {
    }

    public static String descriptionOf(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return "";
        }
        return TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack))
                .map(index -> index.getTooltipKey())
                .filter(key -> !key.isBlank() && I18n.exists(key))
                .map(key -> plain(Component.translatable(key)))
                .orElse("");
    }

    public static String headerMeta(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return "";
        }
        return TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack))
                .map(index -> index.getData())
                .filter(data -> data != null && Float.isFinite(data.getWeight()) && data.getWeight() > 0)
                .map(data -> Component.translatable("ui.examplemod.hover.weight").getString()
                        + " " + number(data.getWeight()))
                .orElse("");
    }

    public static void addRows(ItemStack stack, List<GlassHoverCard.Row> rows) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return;
        }
        TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack)).ifPresent(index -> {
            var data = index.getData();
            if (data == null) {
                return;
            }
            boolean hasBaseWeight = Float.isFinite(data.getWeight()) && data.getWeight() > 0;
            if (attachment.getType(stack) == AttachmentType.SCOPE && index.getZoom() != null) {
                StringBuilder zoom = new StringBuilder();
                for (float value : index.getZoom()) {
                    if (!Float.isFinite(value) || value <= 0) {
                        continue;
                    }
                    if (!zoom.isEmpty()) {
                        zoom.append(" / ");
                    }
                    zoom.append(number(value)).append('×');
                }
                if (!zoom.isEmpty()) {
                    rows.add(GlassHoverCard.row("ui.examplemod.hover.zoom",
                            zoom.toString(), GlassTheme.TEXT));
                }
            }
            if (data.getExtendedMagLevel() > 0) {
                // Capacity depends on the gun; the attachment only specifies its level.
                rows.add(GlassHoverCard.row("ui.examplemod.hover.magazine_level",
                        Integer.toString(data.getExtendedMagLevel()), GlassTheme.TEXT));
            }
            data.getModifier().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> addModifierRows(entry.getValue(), hasBaseWeight, rows));
        });
    }

    private static void addModifierRows(JsonProperty<?> property, boolean skipWeight, List<GlassHoverCard.Row> rows) {
        String weightLabel = Component.translatable("ui.examplemod.hover.weight").getString();
        for (Component component : property.getComponents()) {
            String text = plain(component).strip();
            if (text.isBlank()) {
                continue;
            }
            String key = component.getContents() instanceof TranslatableContents translation
                    ? translation.getKey() : "";
            String value = relativeChange(modifierOf(property.getValue(), key));
            boolean signed = text.startsWith("+") || text.startsWith("-") || text.startsWith("−");
            if (signed) {
                String label = key.contains("aim_inaccuracy")
                        ? Component.translatable("ui.examplemod.hover.aim_inaccuracy").getString()
                        : text.substring(1).strip();
                if (skipWeight && (key.contains(".weight.") || label.equalsIgnoreCase(weightLabel))) {
                    continue;
                }
                if (value.isEmpty()) {
                    value = key.endsWith(".increase") ? "↑"
                            : key.endsWith(".decrease") ? "↓" : text.substring(0, 1);
                }
                GlassHoverCard.Tone tone = modifierTone(key, text, value);
                rows.add(GlassHoverCard.Row.of(label, value, colorForTone(tone), tone));
            } else {
                GlassHoverCard.Tone tone = key.contains("silence")
                        ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEUTRAL;
                rows.add(GlassHoverCard.Row.of(
                        Component.translatable("ui.examplemod.hover.attachment_effect").getString(),
                        text, colorForTone(tone), tone));
            }
        }
    }

    static GlassHoverCard.Tone modifierTone(String key, String rawText, String value) {
        String lower = key == null ? "" : key.toLowerCase(java.util.Locale.ROOT);
        boolean hasNumericPlus = value != null && value.startsWith("+");
        boolean hasNumericMinus = value != null && (value.startsWith("-") || value.startsWith("−"));
        boolean increased;
        boolean decreased;
        if (hasNumericPlus || hasNumericMinus) {
            increased = hasNumericPlus;
            decreased = hasNumericMinus;
        } else {
            increased = lower.endsWith(".increase") || "↑".equals(value) || rawText.startsWith("+");
            decreased = lower.endsWith(".decrease") || "↓".equals(value)
                    || rawText.startsWith("-") || rawText.startsWith("−");
        }
        if (!increased && !decreased) {
            return GlassHoverCard.Tone.NEUTRAL;
        }
        // Penalties when higher: ADS time, spread/inaccuracy, recoil (pitch/yaw), weight, sound distance.
        if (lower.contains("aim_time") || lower.contains("ads_time") || lower.contains(".ads.")
                || lower.contains("inaccuracy") || lower.contains(".pitch.") || lower.contains(".yaw.")
                || lower.contains("recoil") || lower.contains("weight") || lower.contains("sound_distance")) {
            return decreased ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEGATIVE;
        }
        if (lower.contains("effective_range") || lower.contains("damage") || lower.contains("ads_speed")
                || lower.contains("aim_speed") || lower.contains("movement_speed") || lower.contains("reload_speed")
                || lower.contains("ammo_speed") || lower.contains("armor_ignore") || lower.contains("rpm")
                || lower.contains("fire_rate") || lower.contains("pierce") || lower.contains("head_shot")
                || lower.contains("headshot") || lower.contains("silence") || lower.contains("ignite")) {
            return increased ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEGATIVE;
        }
        return GlassHoverCard.Tone.NEUTRAL;
    }

    private static int colorForTone(GlassHoverCard.Tone tone) {
        return switch (tone) {
            case POSITIVE -> GlassHoverCard.POSITIVE_COLOR;
            case NEGATIVE -> GlassHoverCard.NEGATIVE_COLOR;
            case ACCENT -> GlassTheme.ACCENT;
            case NEUTRAL -> GlassTheme.TEXT;
        };
    }

    private static Modifier modifierOf(Object value, String key) {
        if (value instanceof Modifier modifier) {
            return modifier;
        }
        if (value instanceof Pair<?, ?> pair) {
            Object axis = key.contains(".pitch.") ? pair.left()
                    : key.contains(".yaw.") ? pair.right() : null;
            return axis instanceof Modifier modifier ? modifier : null;
        }
        if (value instanceof Map<?, ?> map) {
            InaccuracyType type = key.contains(".aim_inaccuracy.") ? InaccuracyType.AIM
                    : key.contains(".sneak_inaccuracy.") ? InaccuracyType.SNEAK
                    : key.contains(".lie_inaccuracy.") ? InaccuracyType.LIE
                    : key.contains(".inaccuracy.") ? InaccuracyType.STAND : null;
            Object entry = type == null ? null : map.get(type);
            return entry instanceof Modifier modifier ? modifier : null;
        }
        return null;
    }

    /** A percentage is gun-independent only for modifiers with no absolute term or function. */
    static String relativeChange(Modifier modifier) {
        if (modifier == null || modifier.getAddend() != 0
                || (modifier.getFunction() != null && !modifier.getFunction().isBlank())) {
            return "";
        }
        double factor = Math.max(0, 1 + modifier.getPercent()) * Math.max(0, modifier.getMultiplier());
        double change = (factor - 1) * 100;
        if (!Double.isFinite(change) || Math.abs(change) < 0.005) {
            return "";
        }
        return (change > 0 ? "+" : "−") + number(Math.abs(change)) + "%";
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    private static String plain(Component component) {
        String text = ChatFormatting.stripFormatting(component.getString());
        return text == null ? "" : text;
    }
}
