package com.raidpack.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;

/** Persistent character rating and one-time migration, independent of player/world lifecycle. */
public final class RatingData {
    private static final String OLD_KEY = "project_y_rating";
    private static final String KEY = "project_y_rating_half_points";
    private static final String LEGACY_KEY = "project_y_pda_reputation";
    private static final String OLD_RAID_START_KEY = "project_y_rating_raid_start";
    private static final String RAID_START_KEY = "project_y_rating_raid_start_v2";
    /** Prototype contact ids, used only when the five named contacts are absent. */
    private static final List<String> LEGACY_IDS = List.of("sych", "lada", "mark", "tuman", "grom");

    private RatingData() {
    }

    public static int get(CompoundTag data) {
        return halfPoints(data) / 2;
    }

    private static int halfPoints(CompoundTag data) {
        if (data.contains(KEY, Tag.TAG_INT)) {
            return clampHalfPoints(data.getInt(KEY));
        }
        if (data.contains(OLD_KEY, Tag.TAG_INT)) {
            int migrated = RatingProgression.migrate(data.getInt(OLD_KEY)) * 2;
            data.putInt(KEY, migrated);
            return migrated;
        }
        CompoundTag legacy = data.getCompound(LEGACY_KEY);
        // Old saves store one reputation per named contact; the current
        // faction ids never appear there, so migration always reads the five
        // historical contact slots.
        List<String> legacyContacts = ProjectYPdaCatalog.legacyTraderIds();
        int[] values = new int[legacyContacts.size()];
        for (int index = 0; index < values.length; index++) {
            String id = legacyContacts.get(index);
            values[index] = legacy.contains(id, Tag.TAG_INT)
                    ? legacy.getInt(id) : legacy.getInt(LEGACY_IDS.get(index));
        }
        int migrated = RatingProgression.migrate(RatingProgression.fromLegacy(values)) * 2;
        data.putInt(KEY, migrated);
        return migrated;
    }

    public static int change(CompoundTag data, int delta) {
        int next = clampHalfPoints(halfPoints(data) + 2L * delta);
        data.putInt(KEY, next);
        return next / 2;
    }

    static int awardHalfPoints(CompoundTag data, long amount, int tier) {
        int before = halfPoints(data);
        long available = Math.max(0, RatingProgression.awardCap(tier) * 2 - before);
        int after = before + (int) Math.min(available, Math.max(0, amount));
        data.putInt(KEY, after);
        return after / 2;
    }

    private static int clampHalfPoints(long amount) {
        return (int) Math.max(0L, Math.min(amount, RatingProgression.MAX_RATING * 2L));
    }

    public static void copy(CompoundTag source, CompoundTag target) {
        target.putInt(KEY, halfPoints(source));
        if (hasRaid(source)) target.putInt(RAID_START_KEY, raidStart(source));
        else endRaid(target);
    }

    public static void beginRaid(CompoundTag data) {
        data.putInt(RAID_START_KEY, get(data));
    }

    public static boolean hasRaid(CompoundTag data) {
        return data.contains(RAID_START_KEY, Tag.TAG_INT) || data.contains(OLD_RAID_START_KEY, Tag.TAG_INT);
    }

    public static int raidStart(CompoundTag data) {
        if (data.contains(RAID_START_KEY, Tag.TAG_INT)) {
            return RatingProgression.clamp(data.getInt(RAID_START_KEY));
        }
        return data.contains(OLD_RAID_START_KEY, Tag.TAG_INT)
                ? RatingProgression.migrate(data.getInt(OLD_RAID_START_KEY)) : get(data);
    }

    /** Discard any rating gained above the raid baseline when a raid fails. */
    public static int forfeitRaidGain(CompoundTag data) {
        if (!hasRaid(data)) {
            return get(data);
        }
        int startHalf = raidStart(data) * 2;
        int current = halfPoints(data);
        if (current > startHalf) {
            data.putInt(KEY, startHalf);
            return startHalf / 2;
        }
        return current / 2;
    }

    public static void endRaid(CompoundTag data) {
        data.remove(RAID_START_KEY);
        data.remove(OLD_RAID_START_KEY);
    }
}
