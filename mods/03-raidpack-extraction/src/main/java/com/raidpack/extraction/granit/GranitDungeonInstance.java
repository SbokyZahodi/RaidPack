package com.raidpack.extraction.granit;

import com.raidpack.ExampleMod;
import com.raidpack.content.structures.GranitBulkheadBlock;
import com.raidpack.content.structures.VaultSounds;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.RaidTransitionPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lifecycle manager for the 30-minute Granit underground raid instance.
 *
 * <p>Entering through the Agroprom 7x5 {@link GranitBulkheadBlock} consumes one
 * blood-stained white pass ({@link ExampleMod#GRANIT_DUNGEON_PASS}), freezes the
 * surface Agroprom raid timer, starts an independent 30-minute instance timer,
 * and fades the player into the Level I airlock. Exiting through the airlock
 * bulkhead at any time returns the player to upper Granit and resumes the exact
 * remaining Agroprom raid timer.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GranitDungeonInstance {
    public static final String KEY_IN_DUNGEON = "project_y_granit_in_dungeon";
    public static final String KEY_DUNGEON_DEADLINE = "project_y_granit_deadline";
    public static final String KEY_PAUSED_RAID_REMAINING = "project_y_granit_paused_raid_ticks";
    public static final String KEY_ENTER_GAME_TIME = "project_y_granit_enter_tick";
    public static final String KEY_TOTAL_DUNGEON_TICKS = "project_y_granit_total_ticks";

    private static final long FADE_ACK_TIMEOUT_TICKS = 100L;
    private static final long ARRIVE_HOLD_TICKS = 45L;

    public static final String BULKHEAD_TRANSITION_CUE = "granit_bulkhead_transition";

    private static final Map<UUID, PendingTransition> PENDING = new ConcurrentHashMap<>();

    private static final class PendingTransition {
        final boolean entering;
        final boolean consumePass;
        final BlockPos soundPos;
        final long fadeAckDeadline;
        volatile boolean teleported;
        volatile long revealTick;

        PendingTransition(boolean entering, boolean consumePass, BlockPos soundPos, long fadeAckDeadline) {
            this.entering = entering;
            this.consumePass = consumePass;
            this.soundPos = soundPos;
            this.fadeAckDeadline = fadeAckDeadline;
        }
    }

    static {
        GranitBulkheadBlock.setUseHandler(GranitDungeonInstance::onBulkheadInteract);
    }

    private GranitDungeonInstance() { }

    /** Ensures bulkhead interaction handler registration runs at mod startup. */
    public static void bootstrap() {
        GranitBulkheadBlock.setUseHandler(GranitDungeonInstance::onBulkheadInteract);
    }

    public static boolean isInDungeon(Player player) {
        return player != null && player.getPersistentData().getBoolean(KEY_IN_DUNGEON);
    }

    public static boolean isTransitioning(Player player) {
        return player != null && PENDING.containsKey(player.getUUID());
    }

    public static long remainingTicks(ServerPlayer player) {
        if (!isInDungeon(player)) return 0L;
        long deadline = player.getPersistentData().getLong(KEY_DUNGEON_DEADLINE);
        return Math.max(0L, deadline - player.serverLevel().getGameTime());
    }

    public static void clearState(CompoundTag data) {
        if (data == null) return;
        data.remove(KEY_IN_DUNGEON);
        data.remove(KEY_DUNGEON_DEADLINE);
        data.remove(KEY_PAUSED_RAID_REMAINING);
        data.remove(KEY_ENTER_GAME_TIME);
    }

    public static void clearForPlayer(ServerPlayer player) {
        if (player == null) return;
        boolean wasTransitioning = PENDING.remove(player.getUUID()) != null;
        if (wasTransitioning) {
            ModNetworking.sendToPlayer(player, RaidTransitionPacket.cancel());
        }
        boolean wasInside = isInDungeon(player);
        clearState(player.getPersistentData());
        if (wasInside && !anyOtherPlayerInDungeon(player)) {
            GranitDungeonDirector.cleanup(player.serverLevel());
        }
    }

    private static InteractionResult onBulkheadInteract(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (PENDING.containsKey(player.getUUID())) {
            return InteractionResult.CONSUME;
        }
        if (GranitDungeonLayout.isAgropromEntryBulkhead(pos)) {
            return tryBeginEntry(level, pos, player, !player.getAbilities().instabuild);
        }
        if (GranitDungeonLayout.isDungeonExitBulkhead(pos)) {
            return tryBeginExit(level, pos, player);
        }
        return InteractionResult.PASS;
    }

    /** Entry via bulkhead (requires active Agroprom raid unless in Creative). */
    public static InteractionResult tryBeginEntry(ServerLevel level, BlockPos soundPos,
                                                  ServerPlayer player, boolean consumePass) {
        return tryBeginEntry(level, soundPos, player, consumePass, true);
    }

    /** Entry via bulkhead or admin/test command. */
    public static InteractionResult tryBeginEntry(ServerLevel level, BlockPos soundPos,
                                                  ServerPlayer player, boolean consumePass,
                                                  boolean requireAgropromRaid) {
        if (isInDungeon(player) || PENDING.containsKey(player.getUUID())) {
            return InteractionResult.CONSUME;
        }
        boolean inAgropromRaid = AgropromRaid.isActive(player)
                && "agroprom".equals(AgropromRaid.location(player).id());
        if (requireAgropromRaid && !inAgropromRaid && !player.getAbilities().instabuild) {
            level.playSound(null, soundPos, VaultSounds.REFUSE.get(), SoundSource.BLOCKS, 0.55F, 0.92F);
            player.displayClientMessage(Component.translatable("raid.raidpack.granit.requires_agroprom_raid"), true);
            return InteractionResult.CONSUME;
        }
        // Check pass presence upfront without consuming yet; actual spend happens atomically
        // in performTeleport so a death or disconnect during fade-out never burns a rare pass.
        if (consumePass && !consumeDungeonPass(player, false)) {
            level.playSound(null, soundPos, VaultSounds.REFUSE.get(), SoundSource.BLOCKS, 0.55F, 0.92F);
            player.displayClientMessage(Component.translatable("raid.raidpack.granit.pass_required",
                    Component.translatable("item.raidpack.granit_dungeon_pass")), true);
            return InteractionResult.CONSUME;
        }

        // Nearby players hear a 3D positional airlock opening; the entering player gets the seamless stereo hatch cycle.
        level.playSound(player, soundPos, VaultSounds.GRANIT_BULKHEAD_OPEN_WORLD.get(), SoundSource.BLOCKS, 0.95F, 1.0F);
        PENDING.put(player.getUUID(), new PendingTransition(
                true, consumePass, soundPos, level.getGameTime() + FADE_ACK_TIMEOUT_TICKS));
        ModNetworking.sendToPlayer(player, RaidTransitionPacket.fadeOut(BULKHEAD_TRANSITION_CUE));
        return InteractionResult.CONSUME;
    }

    /** Voluntary exit back to upper Granit on Agroprom, available at any moment. */
    public static InteractionResult tryBeginExit(ServerLevel level, BlockPos soundPos, ServerPlayer player) {
        if (!isInDungeon(player) || PENDING.containsKey(player.getUUID())) {
            return InteractionResult.CONSUME;
        }
        level.playSound(player, soundPos, VaultSounds.GRANIT_BULKHEAD_OPEN_WORLD.get(), SoundSource.BLOCKS, 0.95F, 1.0F);
        PENDING.put(player.getUUID(), new PendingTransition(
                false, false, soundPos, level.getGameTime() + FADE_ACK_TIMEOUT_TICKS));
        ModNetworking.sendToPlayer(player, RaidTransitionPacket.fadeOut(BULKHEAD_TRANSITION_CUE));
        return InteractionResult.CONSUME;
    }

    /** Called by {@link AgropromRaid#onClientFadeComplete(ServerPlayer)}; returns true if handled. */
    public static boolean onClientFadeComplete(ServerPlayer player) {
        PendingTransition pending = PENDING.get(player.getUUID());
        if (pending == null || pending.teleported) {
            return false;
        }
        pending.teleported = true;
        performTeleport(player, pending);
        return true;
    }

    /** Advances pending fade transitions; returns true while player is mid-transition. */
    public static boolean handlePendingTransition(ServerPlayer player) {
        PendingTransition pending = PENDING.get(player.getUUID());
        if (pending == null) {
            return false;
        }
        long now = player.serverLevel().getGameTime();
        if (!pending.teleported) {
            if (now < pending.fadeAckDeadline) {
                return true;
            }
            pending.teleported = true;
            performTeleport(player, pending);
            return true;
        }
        if (now < pending.revealTick) {
            return true;
        }
        PENDING.remove(player.getUUID());
        AgropromRaid.refreshHud(player);
        if (pending.entering) {
            ModNetworking.sendToPlayer(player, RaidTransitionPacket.arrived(
                    "pda.raidpack.raid.granit.name", "pda.raidpack.raid.granit.subtitle", "", false));
        } else {
            ModNetworking.sendToPlayer(player, RaidTransitionPacket.arrivedSilent());
        }
        return true;
    }

    private static void performTeleport(ServerPlayer player, PendingTransition pending) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        CompoundTag data = player.getPersistentData();
        player.closeContainer();
        player.stopRiding();

        if (pending.entering) {
            if (pending.consumePass && !consumeDungeonPass(player, true)) {
                PENDING.remove(player.getUUID());
                BlockPos soundAt = pending.soundPos != null ? pending.soundPos : player.blockPosition();
                level.playSound(null, soundAt, VaultSounds.REFUSE.get(), SoundSource.BLOCKS, 0.55F, 0.92F);
                player.displayClientMessage(Component.translatable("raid.raidpack.granit.pass_required",
                        Component.translatable("item.raidpack.granit_dungeon_pass")), true);
                ModNetworking.sendToPlayer(player, RaidTransitionPacket.cancel());
                return;
            }
            if (AgropromRaid.isActive(player)) {
                long agropromDeadline = data.getLong("project_y_raid_deadline");
                long pausedRemaining = GranitDungeonLayout.computePausedRemaining(agropromDeadline, now);
                data.putLong(KEY_PAUSED_RAID_REMAINING, pausedRemaining);
            }
            if (!anyOtherPlayerInDungeon(player)) {
                GranitDungeonDirector.startFreshRun(level);
            }
            GranitDungeonLayout.Anchor dst = GranitDungeonLayout.DUNGEON_ENTRY_ANCHOR;
            player.teleportTo(level, dst.x(), dst.y(), dst.z(), dst.yaw(), 0.0F);
            player.setDeltaMovement(0.0D, 0.0D, 0.0D);
            player.fallDistance = 0.0F;
            pending.revealTick = now + ARRIVE_HOLD_TICKS;
            data.putBoolean(KEY_IN_DUNGEON, true);
            data.putLong(KEY_ENTER_GAME_TIME, now);
            data.putLong(KEY_DUNGEON_DEADLINE, pending.revealTick + GranitDungeonLayout.DUNGEON_DURATION_TICKS);
            AgropromRaid.refreshHud(player);
        } else {
            long pausedRemaining = data.getLong(KEY_PAUSED_RAID_REMAINING);
            long enterTick = data.getLong(KEY_ENTER_GAME_TIME);
            long dungeonSpent = enterTick > 0L ? Math.max(0L, now - enterTick) : 0L;
            if (dungeonSpent > 0L) {
                data.putLong(KEY_TOTAL_DUNGEON_TICKS,
                        Math.max(0L, data.getLong(KEY_TOTAL_DUNGEON_TICKS)) + dungeonSpent);
            }
            clearState(data);
            if (AgropromRaid.isActive(player) && pausedRemaining > 0L) {
                data.putLong("project_y_raid_deadline",
                        GranitDungeonLayout.computeResumedDeadline(now + ARRIVE_HOLD_TICKS, pausedRemaining));
                if (dungeonSpent > 0L) {
                    com.raidpack.ai.events.RaidEventDirector.shiftTimersAfterPause(player, dungeonSpent + ARRIVE_HOLD_TICKS);
                }
            }
            GranitDungeonLayout.Anchor dst = GranitDungeonLayout.AGROPROM_RETURN_ANCHOR;
            player.teleportTo(level, dst.x(), dst.y(), dst.z(), dst.yaw(), 0.0F);
            player.setDeltaMovement(0.0D, 0.0D, 0.0D);
            player.fallDistance = 0.0F;
            if (!anyOtherPlayerInDungeon(player)) {
                GranitDungeonDirector.cleanup(level);
            }
            pending.revealTick = now + ARRIVE_HOLD_TICKS;
            AgropromRaid.refreshHud(player);
        }
    }

    private static boolean anyOtherPlayerInDungeon(ServerPlayer self) {
        if (self == null) return false;
        for (ServerPlayer other : self.serverLevel().players()) {
            if (other != self && isInDungeon(other)) {
                return true;
            }
        }
        return false;
    }

    private static boolean consumeDungeonPass(ServerPlayer player, boolean spend) {
        Item passItem = ExampleMod.GRANIT_DUNGEON_PASS.get();
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.is(passItem)) {
            if (spend) held.shrink(1);
            return true;
        }
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = backpack.getItem(slot);
            if (stack.is(passItem)) {
                if (spend) {
                    stack.shrink(1);
                    backpack.setChanged();
                }
                return true;
            }
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(passItem)) {
                if (spend) {
                    stack.shrink(1);
                    player.getInventory().setChanged();
                }
                return true;
            }
        }
        ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
        if (offhand.is(passItem)) {
            if (spend) offhand.shrink(1);
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        PENDING.clear();
    }
}
