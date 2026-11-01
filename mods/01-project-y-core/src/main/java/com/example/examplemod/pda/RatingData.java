package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;

/** Persistent character rating and one-time migration, independent of player/world lifecycle. */
public final class RatingData {
    private static final String KEY = "project_y_rating";
    private static final String LEGACY_KEY = "project_y_pda_reputation";
    private static final String RAID_START_KEY = "project_y_rating_raid_start";
    /** Prototype contact ids, used only when the five named contacts are absent. */
    private static final List<String> LEGACY_IDS = List.of("sych", "lada", "mark", "tuman", "grom");

    private RatingData() {
    }

    public static int get(CompoundTag data) {
        if (data.contains(KEY, Tag.TAG_INT)) {
            int value = RatingProgression.clamp(data.getInt(KEY));
            data.putInt(KEY, value);
            return value;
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
        int migrated = RatingProgression.fromLegacy(values);
        data.putInt(KEY, migrated);
        return migrated;
    }

    public static int change(CompoundTag data, int delta) {
        int next = RatingProgression.changed(get(data), delta);
        data.putInt(KEY, next);
        return next;
    }

    public static void copy(CompoundTag source, CompoundTag target) {
        target.putInt(KEY, get(source));
        if (hasRaid(source)) target.putInt(RAID_START_KEY, raidStart(source));
        else endRaid(target);
    }

    public static void beginRaid(CompoundTag data) {
        data.putInt(RAID_START_KEY, get(data));
    }

    public static boolean hasRaid(CompoundTag data) {
        return data.contains(RAID_START_KEY, Tag.TAG_INT);
    }

    public static int raidStart(CompoundTag data) {
        return hasRaid(data) ? RatingProgression.clamp(data.getInt(RAID_START_KEY)) : get(data);
    }

    public static void endRaid(CompoundTag data) {
        data.remove(RAID_START_KEY);
    }
}
