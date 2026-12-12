package com.raidpack.anomalies;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * In-world authoring tool for single anomalies.
 *
 * <p>The selected anomaly type is stored per item stack ({@code AnomalyId})
 * and changes only through the picker menu ({@code AnomalyWandScreen},
 * Shift+LeftClick). Block clicks are handled by {@link AnomalyWandEvents}:
 * right-click places a fixed 3x2x3 single on the clicked ground block,
 * shift+right-click removes the nearest field.</p>
 */
public final class AnomalyWandItem extends Item {
    public static final String TAG_ANOMALY_ID = "AnomalyId";

    public AnomalyWandItem() {
        super(new Item.Properties().stacksTo(1));
    }

    /** Currently selected type stored in the stack; defaults to electra. */
    public static AnomalyType getType(ItemStack stack) {
        if (stack.hasTag() && stack.getTag().contains(TAG_ANOMALY_ID)) {
            AnomalyType type = AnomalyType.fromId(stack.getTag().getString(TAG_ANOMALY_ID));
            if (type != null) {
                return type;
            }
        }
        return AnomalyType.ELECTRA;
    }

    public static void setType(ItemStack stack, AnomalyType type) {
        stack.getOrCreateTag().putString(TAG_ANOMALY_ID, type.id());
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(describe(stack).withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("g6.anomaly.wand_tip_place")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("g6.anomaly.wand_tip_remove")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("g6.anomaly.wand_tip_choose")
                .withStyle(ChatFormatting.GRAY));
    }

    public static MutableComponent describe(ItemStack stack) {
        AnomalyType type = getType(stack);
        return Component.translatable("g6.anomaly.wand_describe",
                type.titleComponent(), trim(type.damage()));
    }

    private static String trim(float value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }
}
