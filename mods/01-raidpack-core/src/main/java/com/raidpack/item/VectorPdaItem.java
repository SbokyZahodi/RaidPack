package com.raidpack.item;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenVectorPdaPacket;
import com.raidpack.pda.QuestLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/** Recovered mercenary PDA carrying the customer's correspondence with the squad leader. */
public final class VectorPdaItem extends Item {
    public static final String LOCATION_TAG = "location_id";

    public VectorPdaItem(Properties properties) {
        super(properties);
    }

    public static ItemStack create(String locationId) {
        ItemStack stack = new ItemStack(ExampleMod.VECTOR_PDA.get());
        stack.getOrCreateTag().putString(LOCATION_TAG, sanitizeLocation(locationId));
        return stack;
    }

    public static String locationId(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return sanitizeLocation(tag == null ? "" : tag.getString(LOCATION_TAG));
    }

    public static String sanitizeLocation(String raw) {
        if (raw == null) return QuestLocation.AGROPROM.id();
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder clean = new StringBuilder(Math.min(lower.length(), 48));
        for (int i = 0; i < lower.length() && clean.length() < 48; i++) {
            char ch = lower.charAt(i);
            if (ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9' || ch == '_') {
                clean.append(ch);
            }
        }
        return clean.length() == 0 ? QuestLocation.AGROPROM.id() : clean.toString();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            ModNetworking.sendToPlayer(serverPlayer, new OpenVectorPdaPacket(locationId(stack)));
            return InteractionResultHolder.consume(stack);
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("item.raidpack.vector_pda.desc").withStyle(ChatFormatting.GRAY));
    }
}
