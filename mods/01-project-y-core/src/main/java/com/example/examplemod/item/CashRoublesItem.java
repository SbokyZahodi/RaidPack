package com.example.examplemod.item;

import com.example.examplemod.ExampleMod;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Наличные рубли, выпадающие с NPC. Внутри рейда это обычный предмет,
 * который нужно вынести; после успешной эвакуации номинал конвертируется
 * в баланс {@code ProjectYCurrency} (конвертация живёт в extraction-модуле).
 *
 * <p>Номинал хранится в NBT, поэтому в один слот сливаются только пачки
 * с одинаковым номиналом, а сумма не ограничена размером стака.</p>
 */
public final class CashRoublesItem extends Item {
    public static final String KEY_VALUE = "Roubles";

    public CashRoublesItem(Properties properties) {
        super(properties);
    }

    /** Одна пачка наличных с заданным номиналом в рублях. */
    public static ItemStack create(int value) {
        ItemStack stack = new ItemStack(ExampleMod.CASH_ROUBLES.get());
        stack.getOrCreateTag().putInt(KEY_VALUE, Math.max(0, value));
        return stack;
    }

    /** Номинал пачки; стек без NBT (креатив) считается нулевым. */
    public static int getValue(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(KEY_VALUE) ? Math.max(0, tag.getInt(KEY_VALUE)) : 0;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("item.examplemod.cash_roubles.value",
                getValue(stack)).withStyle(ChatFormatting.GRAY));
    }
}
