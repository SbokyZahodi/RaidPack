package com.raidpack.hideout;

import com.raidpack.content.RadioCassetteContent;
import com.raidpack.hideout.compat.ZcraftHideoutCompat;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ModNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * Authoritative state for the autonomous shelter radio station.
 *
 * <p>The broadcast runs continuously on the Overworld game clock via
 * {@link RadioSchedule}, independent of whether the owner is nearby, away in a
 * raid, or visiting a faction hub. Right click skips to the next scheduled
 * track (or turns the receiver on to rejoin the live broadcast); sneak right
 * click switches the receiver off without freezing the station clock.
 */
public final class HideoutRadio {
    /** Translation keys for track titles shown on the action bar, indexed by track id 0..9. */
    public static final List<String> TRACK_TITLES = List.of(
            "g2.radio.track.kino_cigarette_pack",
            "g2.radio.track.lumen_three_paths",
            "g2.radio.track.moral_code_first_snow",
            "g2.radio.track.mikhail_krug_vladimir_central",
            "g2.radio.track.pyatiletka_shira_abakan",
            "g2.radio.track.alliance_at_dawn",
            "g2.radio.track.kino_blood_group",
            "g2.radio.track.firelake_time_to_live",
            "g2.radio.track.dispetcher_2000_bucks",
            "g2.radio.track.vodkasalo_choice");

    static final String PLAYING = "RadioPlaying";
    static final String SEED = "RadioSeed";
    static final String CLOCK_OFFSET = "RadioClockOffset";
    static final String UNLOCKED_MASK = "RadioUnlockedMask";

    // Legacy NBT keys removed upon migration.
    private static final String LEGACY_TRACK = "RadioTrack";
    private static final String LEGACY_START = "RadioTrackStart";
    private static final String LEGACY_PAUSED = "RadioPaused";
    private static final String LEGACY_EPOCH = "RadioEpoch";
    private static final long FALLBACK_SEED = 0x524144494F323032L;

    private HideoutRadio() { }

    /** A newly bought station tunes in immediately at the start of its first cycle. */
    public static void purchase(ServerPlayer player) {
        var state = HideoutService.state(player);
        long now = overworldTime(player);
        state.putBoolean(PLAYING, true);
        state.putLong(SEED, initialSeed(player.getUUID(), now));
        state.putLong(CLOCK_OFFSET, -now);
        if (!state.contains(UNLOCKED_MASK)) {
            state.putInt(UNLOCKED_MASK, RadioSchedule.DEFAULT_UNLOCKED_MASK);
        }
        clearLegacy(state);
        markDirty(player);
        sync(player, HideoutRadioPacket.ACTION_POWER_ON);
    }

    public static int unlockedMask(CompoundTag state) {
        if (state == null || !state.contains(UNLOCKED_MASK)) {
            return RadioSchedule.DEFAULT_UNLOCKED_MASK;
        }
        return RadioSchedule.sanitizeMask(state.getInt(UNLOCKED_MASK) | RadioSchedule.DEFAULT_UNLOCKED_MASK);
    }

    public static int unlockedCount(CompoundTag state) {
        return Integer.bitCount(unlockedMask(state));
    }

    /** Replicates the station state on login, dimension change, or respawn. */
    public static void sync(ServerPlayer player) {
        sync(player, HideoutRadioPacket.ACTION_SYNC);
    }

    /**
     * The remembered station switch survives a relog: an explicit off stays off,
     * an explicit on resumes. A station saved before the switch existed starts
     * switched on and records that state.
     */
    static boolean enabledOnResume(CompoundTag state) {
        if (!state.contains(PLAYING)) state.putBoolean(PLAYING, true);
        return state.getBoolean(PLAYING);
    }

    /**
     * Ensures a persisted station has deterministic broadcast clock fields,
     * migrating legacy track/start/pause state without losing ownership or
     * the remembered power switch.
     */
    static boolean ensureInitialized(CompoundTag state, UUID ownerId, long now) {
        boolean changed = false;
        if (!state.contains(PLAYING)) {
            state.putBoolean(PLAYING, true);
            changed = true;
        }
        if (!state.contains(SEED) || state.getLong(SEED) == 0L) {
            state.putLong(SEED, initialSeed(ownerId, 0L));
            changed = true;
        }
        if (!state.contains(CLOCK_OFFSET)) {
            long legacyStart = state.contains(LEGACY_START) ? state.getLong(LEGACY_START) : now;
            state.putLong(CLOCK_OFFSET, -Math.min(now, Math.max(0L, legacyStart)));
            changed = true;
        }
        if (clearLegacy(state)) {
            changed = true;
        }
        return changed;
    }

    /** Evaluates the current broadcast sample for a saved station state at {@code now}. */
    static RadioSchedule.BroadcastSample currentSample(CompoundTag state, long now) {
        long seed = state.getLong(SEED);
        long broadcastTick = Math.max(0L, now + state.getLong(CLOCK_OFFSET));
        return RadioSchedule.sample(seed, broadcastTick, unlockedMask(state));
    }

    /**
     * Advances {@code RadioClockOffset} so the broadcast lands cleanly at the
     * start of the next scheduled track, returning that track's sample.
     */
    static RadioSchedule.BroadcastSample advanceTrack(CompoundTag state, long now) {
        long seed = state.getLong(SEED);
        long offset = state.getLong(CLOCK_OFFSET);
        int mask = unlockedMask(state);
        long broadcastTick = Math.max(0L, now + offset);
        long newOffset = offset + RadioSchedule.skipAdvanceTicks(seed, broadcastTick, mask);
        state.putLong(CLOCK_OFFSET, newOffset);
        return RadioSchedule.sample(seed, Math.max(0L, now + newOffset), mask);
    }

    /**
     * Right click loads a held music cassette or skips to the next
     * track (or switches the receiver on); sneak right click switches it off.
     */
    public static void use(ServerPlayer player, BlockPos pos, boolean shift) {
        if (!HideoutService.access(player, "radio", pos)) return;
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return;
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);

        ItemStack held = player.getMainHandItem();
        if (!shift && RadioCassetteContent.isCassette(held)) {
            insertCassette(player, state, held, now);
            return;
        }

        if (shift) {
            toggleFromWorld(player, pos);
            return;
        }

        if (!state.getBoolean(PLAYING)) {
            // Turning the receiver back on joins the live broadcast wherever
            // the station clock has reached meanwhile.
            state.putBoolean(PLAYING, true);
            markDirty(player);
            sync(player, HideoutRadioPacket.ACTION_POWER_ON);
            RadioSchedule.BroadcastSample sample = currentSample(state, now);
            Component msg = sample.phase() == RadioSchedule.Phase.TRACK
                    ? Component.translatable("g2.radio.now_playing",
                            Component.translatable(TRACK_TITLES.get(sample.track())))
                    : Component.translatable("g2.radio.playing");
            player.displayClientMessage(msg, true);
            return;
        }

        RadioSchedule.BroadcastSample next = advanceTrack(state, now);
        markDirty(player);
        sync(player, HideoutRadioPacket.ACTION_SKIP);
        player.displayClientMessage(
                Component.translatable("g2.radio.now_playing",
                        Component.translatable(TRACK_TITLES.get(next.track()))),
                true);
    }

    /** Quick Shift+RMB world toggle: powers the radio off or back on with an action-bar status. */
    public static void toggleFromWorld(ServerPlayer player, BlockPos pos) {
        if (!HideoutService.access(player, "radio", pos)) return;
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return;
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        if (state.getBoolean(PLAYING)) {
            state.putBoolean(PLAYING, false);
            markDirty(player);
            sync(player, HideoutRadioPacket.ACTION_POWER_OFF);
            player.displayClientMessage(Component.translatable("g2.radio.off"), true);
        } else {
            state.putBoolean(PLAYING, true);
            markDirty(player);
            sync(player, HideoutRadioPacket.ACTION_POWER_ON);
            RadioSchedule.BroadcastSample sample = currentSample(state, now);
            Component msg = sample.phase() == RadioSchedule.Phase.TRACK
                    ? Component.translatable("g2.radio.now_playing",
                            Component.translatable(TRACK_TITLES.get(sample.track())))
                    : Component.translatable("g2.radio.playing");
            player.displayClientMessage(msg, true);
        }
    }

    /** UI action: toggles receiver power from the radio station screen. */
    public static String togglePower(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return "g2.hideout.upgrade_unavailable";
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        boolean next = !state.getBoolean(PLAYING);
        state.putBoolean(PLAYING, next);
        markDirty(player);
        sync(player, next ? HideoutRadioPacket.ACTION_POWER_ON : HideoutRadioPacket.ACTION_POWER_OFF);
        return "";
    }

    /** UI action: skips to the next scheduled track (or powers on if off). */
    public static String skipTrack(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return "g2.hideout.upgrade_unavailable";
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        if (!state.getBoolean(PLAYING)) {
            state.putBoolean(PLAYING, true);
            markDirty(player);
            sync(player, HideoutRadioPacket.ACTION_POWER_ON);
            return "";
        }
        advanceTrack(state, now);
        markDirty(player);
        sync(player, HideoutRadioPacket.ACTION_SKIP);
        return "";
    }

    /**
     * Advances {@code RadioClockOffset} so the broadcast lands cleanly at the
     * start of {@code targetTrack} when unlocked, returning that track's sample
     * or {@code null} if the track is invalid or still locked.
     */
    static RadioSchedule.BroadcastSample selectTrack(CompoundTag state, long now, int targetTrack) {
        if (targetTrack < 0 || targetTrack >= RadioSchedule.TRACK_COUNT) return null;
        int mask = unlockedMask(state);
        if ((mask & (1 << targetTrack)) == 0) return null;
        long seed = state.getLong(SEED);
        long offset = state.getLong(CLOCK_OFFSET);
        long broadcastTick = Math.max(0L, now + offset);
        long delta = RadioSchedule.advanceToTrackTicks(seed, broadcastTick, mask, targetTrack);
        long newOffset = offset + delta;
        state.putLong(CLOCK_OFFSET, newOffset);
        state.putBoolean(PLAYING, true);
        return RadioSchedule.sample(seed, Math.max(0L, now + newOffset), mask);
    }

    /** UI action: tunes the receiver directly to an unlocked track from the playlist. */
    public static String selectTrack(ServerPlayer player, String argument) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return "g2.hideout.upgrade_unavailable";
        int track;
        try {
            track = Integer.parseInt(argument == null ? "" : argument.trim());
        } catch (NumberFormatException ignored) {
            return "g2.hideout.upgrade_unavailable";
        }
        if (track < 0 || track >= RadioSchedule.TRACK_COUNT) return "g2.hideout.upgrade_unavailable";
        if ((unlockedMask(state) & (1 << track)) == 0) return "g2.radio.track_locked";
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        selectTrack(state, now, track);
        markDirty(player);
        sync(player, HideoutRadioPacket.ACTION_SKIP);
        return "";
    }

    /** Bitmask of unowned collectible cassettes currently carried in the player's backpack. */
    public static int bagLoadableCassettesMask(ServerPlayer player) {
        var state = HideoutService.state(player);
        int mask = unlockedMask(state);
        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        int uniqueNewMask = 0;
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (i == activeSlot) continue;
            ItemStack stack = backpack.getItem(i);
            if (!RadioCassetteContent.isCassette(stack)) continue;
            int track = RadioCassetteContent.trackIndex(stack);
            if (track >= 0 && track < RadioSchedule.TRACK_COUNT && (mask & (1 << track)) == 0) {
                uniqueNewMask |= (1 << track);
            }
        }
        return uniqueNewMask;
    }

    /** Counts how many unowned collectible cassettes are currently carried in the player's backpack. */
    public static int countLoadableCassettes(ServerPlayer player) {
        return Integer.bitCount(bagLoadableCassettesMask(player));
    }

    /** UI action: loads one unowned music cassette from the backpack into the radio deck. */
    public static String loadCassetteFromBackpack(ServerPlayer player) {
        return loadCassetteFromBackpack(player, "");
    }

    /** UI action: loads an unowned music cassette (optionally targeting a specific track index). */
    public static String loadCassetteFromBackpack(ServerPlayer player, String argument) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0) return "g2.hideout.upgrade_unavailable";
        int preferredTrack = -1;
        if (argument != null && !argument.isBlank()) {
            try {
                preferredTrack = Integer.parseInt(argument.trim());
            } catch (NumberFormatException ignored) {
                preferredTrack = -1;
            }
        }
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        int currentMask = unlockedMask(state);
        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (i == activeSlot) continue;
            ItemStack stack = backpack.getItem(i);
            if (!RadioCassetteContent.isCassette(stack)) continue;
            int track = RadioCassetteContent.trackIndex(stack);
            if (track < 0 || track >= RadioSchedule.TRACK_COUNT) continue;
            if ((currentMask & (1 << track)) != 0) continue;
            if (preferredTrack >= 0 && track != preferredTrack) continue;
            if (!player.getAbilities().instabuild) {
                backpack.removeItem(i, 1);
            }
            int nextMask = RadioSchedule.sanitizeMask(currentMask | (1 << track));
            state.putInt(UNLOCKED_MASK, nextMask);
            state.putBoolean(PLAYING, true);
            long seed = state.getLong(SEED);
            long offset = state.getLong(CLOCK_OFFSET);
            long broadcastTick = Math.max(0L, now + offset);
            long delta = RadioSchedule.advanceToTrackTicks(seed, broadcastTick, nextMask, track);
            state.putLong(CLOCK_OFFSET, offset + delta);
            markDirty(player);
            backpack.setChanged();
            player.inventoryMenu.broadcastChanges();
            sync(player, HideoutRadioPacket.ACTION_SKIP);
            return "";
        }
        return "g2.radio.no_new_cassettes";
    }

    /** Returns the index of the currently broadcasting track (0..9), or -1 if off/interlude. */
    public static int currentTrackIndex(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0 || !state.getBoolean(PLAYING)) return -1;
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        RadioSchedule.BroadcastSample sample = currentSample(state, now);
        if (sample.phase() != RadioSchedule.Phase.TRACK) return -1;
        int idx = sample.track();
        return idx >= 0 && idx < TRACK_TITLES.size() ? idx : -1;
    }

    /** Returns the localization key of the currently broadcasting track, or empty if off/interlude. */
    public static String currentTrackKey(ServerPlayer player) {
        int idx = currentTrackIndex(player);
        return idx >= 0 ? TRACK_TITLES.get(idx) : "";
    }

    /** True while the receiver is powered on and currently in the static interlude between tracks. */
    public static boolean isInInterlude(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (HideoutProgression.level(state, "radio") <= 0 || !state.getBoolean(PLAYING)) return false;
        long now = overworldTime(player);
        ensureInitialized(state, player.getUUID(), now);
        return currentSample(state, now).phase() == RadioSchedule.Phase.INTERLUDE;
    }

    private static void insertCassette(ServerPlayer player, CompoundTag state, ItemStack held, long now) {
        int track = RadioCassetteContent.trackIndex(held);
        if (track < 0 || track >= RadioSchedule.TRACK_COUNT) return;
        int currentMask = unlockedMask(state);
        if ((currentMask & (1 << track)) != 0) {
            player.displayClientMessage(Component.translatable("g2.radio.cassette_already_owned"), true);
            return;
        }
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        int nextMask = RadioSchedule.sanitizeMask(currentMask | (1 << track));
        state.putInt(UNLOCKED_MASK, nextMask);
        state.putBoolean(PLAYING, true);
        long seed = state.getLong(SEED);
        long offset = state.getLong(CLOCK_OFFSET);
        long broadcastTick = Math.max(0L, now + offset);
        long delta = RadioSchedule.advanceToTrackTicks(seed, broadcastTick, nextMask, track);
        state.putLong(CLOCK_OFFSET, offset + delta);
        markDirty(player);
        player.inventoryMenu.broadcastChanges();
        sync(player, HideoutRadioPacket.ACTION_SKIP);
        player.displayClientMessage(
                Component.translatable("g2.radio.cassette_added",
                        Component.translatable(TRACK_TITLES.get(track))),
                true);
    }

    private static void sync(ServerPlayer player, byte action) {
        var state = HideoutService.state(player);
        long now = overworldTime(player);
        int level = HideoutProgression.level(state, "radio");
        boolean owned = level > 0;
        if (owned && ensureInitialized(state, player.getUUID(), now)) {
            markDirty(player);
        }
        boolean playing = owned && state.getBoolean(PLAYING);
        int mask = unlockedMask(state);
        long seed = owned ? state.getLong(SEED) : 0L;
        long offset = owned ? state.getLong(CLOCK_OFFSET) : 0L;
        ModNetworking.sendToPlayer(player, new HideoutRadioPacket(
                owned, playing, level, mask, seed, offset, now, receiver(), action));
    }

    private static long overworldTime(ServerPlayer player) {
        var server = player.getServer();
        return server != null ? server.overworld().getGameTime() : player.serverLevel().getGameTime();
    }

    private static void markDirty(ServerPlayer player) {
        HideoutData.get(player.serverLevel()).setDirty();
    }

    private static long initialSeed(UUID ownerId, long salt) {
        long mixed = ownerId.getMostSignificantBits() ^ Long.rotateLeft(ownerId.getLeastSignificantBits(), 17) ^ salt;
        return mixed == 0L ? FALLBACK_SEED : mixed;
    }

    private static boolean clearLegacy(CompoundTag state) {
        boolean removed = false;
        for (String key : List.of(LEGACY_TRACK, LEGACY_START, LEGACY_PAUSED, LEGACY_EPOCH)) {
            if (state.contains(key)) {
                state.remove(key);
                removed = true;
            }
        }
        return removed;
    }

    /** The old radio on the station table; ZCraft exposes it through collision proxies. */
    static BlockPos receiver() {
        return HideoutLayout.equipment("radio").stream()
                .filter(part -> part.block().equals("sfz_laoshishouyinji"))
                .findFirst().orElseThrow().pos();
    }
}
