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
            if (Float.isFinite(data.getWeight()) && data.getWeight() > 0) {
                rows.add(GlassHoverCard.row("ui.examplemod.hover.weight",
                        number(data.getWeight()), GlassTheme.TEXT));
            }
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
                    .forEach(entry -> addModifierRows(entry.getValue(), rows));
        });
    }

    private static void addModifierRows(JsonProperty<?> property, List<GlassHoverCard.Row> rows) {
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
                if (value.isEmpty()) {
                    value = key.endsWith(".increase") ? "↑"
                            : key.endsWith(".decrease") ? "↓" : text.substring(0, 1);
                }
                rows.add(new GlassHoverCard.Row(text.substring(1).strip(), value, GlassTheme.TEXT));
            } else {
                rows.add(GlassHoverCard.row("ui.examplemod.hover.attachment_effect",
                        text, GlassTheme.TEXT));
            }
        }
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
