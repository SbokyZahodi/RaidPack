package com.raidpack.ai.events;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** Portable scientific field scanner (AS-4M) used by the scientist arch-anomaly event. */
public final class AnomalyScannerItem extends Item {
    public static final String KEY_SESSION = "project_y_scanner_session";
    public static final String KEY_MODE = "project_y_scanner_mode";
    public static final String KEY_PROGRESS = "project_y_scanner_progress";
    public static final String KEY_DONE = "project_y_scanner_done";
    public static final String KEY_STATE = "project_y_scanner_state";
    public static final String MODE_LOST = "lost";
    public static final String MODE_FIELD_SCAN = "field_scan";
    public static final int STATE_IDLE = 0;
    public static final int STATE_SCANNING = 1;
    public static final int STATE_DONE = 2;
    public static final int STATE_INTERFERENCE = 3;

    public AnomalyScannerItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
    }

    public static ItemStack createLost(UUID sessionId) {
        ItemStack stack = new ItemStack(AnomalousEventContent.SCANNER.get());
        CompoundTag tag = stack.getOrCreateTag();
        tag.putUUID(KEY_SESSION, sessionId);
        tag.putString(KEY_MODE, MODE_LOST);
        tag.putInt(KEY_PROGRESS, 100);
        tag.putBoolean(KEY_DONE, true);
        tag.putInt(KEY_STATE, STATE_DONE);
        tag.putString("project_y_quest_item", "scientist_scan");
        return stack;
    }

    public static ItemStack createFieldScanner(UUID sessionId) {
        ItemStack stack = new ItemStack(AnomalousEventContent.SCANNER.get());
        CompoundTag tag = stack.getOrCreateTag();
        tag.putUUID(KEY_SESSION, sessionId);
        tag.putString(KEY_MODE, MODE_FIELD_SCAN);
        tag.putInt(KEY_PROGRESS, 0);
        tag.putBoolean(KEY_DONE, false);
        tag.putInt(KEY_STATE, STATE_IDLE);
        tag.putString("project_y_quest_item", "scientist_scan");
        return stack;
    }

    public static UUID sessionOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return null;
        CompoundTag tag = stack.getTag();
        return tag != null && tag.hasUUID(KEY_SESSION) ? tag.getUUID(KEY_SESSION) : null;
    }

    public static String modeOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return "";
        return stack.getTag().getString(KEY_MODE);
    }

    public static int progressOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return 0;
        return Math.max(0, Math.min(100, stack.getTag().getInt(KEY_PROGRESS)));
    }

    public static boolean isDone(ItemStack stack) {
        return !stack.isEmpty() && stack.hasTag() && stack.getTag().getBoolean(KEY_DONE);
    }

    public static int stateOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return STATE_IDLE;
        if (isDone(stack)) return STATE_DONE;
        return stack.getTag().getInt(KEY_STATE);
    }

    public static void setState(ItemStack stack, int state) {
        if (stack.isEmpty()) return;
        CompoundTag tag = stack.getOrCreateTag();
        if (tag.getInt(KEY_STATE) != state) {
            tag.putInt(KEY_STATE, state);
        }
    }

    public static void setProgress(ItemStack stack, int progress) {
        if (stack.isEmpty()) return;
        int clamped = Math.max(0, Math.min(100, progress));
        CompoundTag tag = stack.getOrCreateTag();
        if (tag.getInt(KEY_PROGRESS) != clamped) {
            tag.putInt(KEY_PROGRESS, clamped);
        }
        if (clamped >= 100) {
            if (!tag.getBoolean(KEY_DONE)) {
                tag.putBoolean(KEY_DONE, true);
            }
            if (tag.getInt(KEY_STATE) != STATE_DONE) {
                tag.putInt(KEY_STATE, STATE_DONE);
            }
        }
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return InteractionResultHolder.pass(player.getItemInHand(hand));
    }
}
