package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Persistent reputation with each grouping contact.
 *
 * <p>Every faction keeps its own counter in {@code 0..10 000}. Unlike the
 * character rating there are no ranks, no rewards and no penalties yet: this
 * state is groundwork for future faction benefits, so it must stay
 * server-authoritative and survive player cloning. Pure NBT access keeps the
 * offline checks free of a running game.</p>
 */
public final class FactionReputationData {
    public static final String KEY = "project_y_faction_reputation";
    public static final int MAX_REPUTATION = 10_000;

    private FactionReputationData() {
    }

    public static int clamp(long value) {
        return (int) Math.max(0L, Math.min(MAX_REPUTATION, value));
    }

    /** Current reputation of one faction; unknown factions read as zero. */
    public static int get(CompoundTag data, int factionIndex) {
        return get(data, ProjectYPdaCatalog.factionId(factionIndex));
    }

    public static int get(CompoundTag data, String factionId) {
        if (data == null || factionId == null || factionId.isBlank()) {
            return 0;
        }
        CompoundTag stored = data.getCompound(KEY);
        return stored.contains(factionId, Tag.TAG_INT)
                ? clamp(stored.getInt(factionId)) : 0;
    }

    /** All factions in catalog order, for one sync snapshot. */
    public static int[] all(CompoundTag data) {
        int[] values = new int[ProjectYPdaCatalog.FACTIONS.size()];
        for (int index = 0; index < values.length; index++) {
            values[index] = get(data, index);
        }
        return values;
    }

    /**
     * Applies a reputation change and returns the delta actually earned after
     * the {@code 0..10 000} clamp, so reports can show real numbers at the cap.
     */
    public static int add(CompoundTag data, int factionIndex, int delta) {
        String factionId = ProjectYPdaCatalog.factionId(factionIndex);
        if (data == null || factionId.isBlank()) {
            return 0;
        }
        int before = get(data, factionId);
        int after = clamp((long) before + delta);
        if (after == before) {
            return 0;
        }
        CompoundTag stored = data.getCompound(KEY).copy();
        stored.putInt(factionId, after);
        data.put(KEY, stored);
        return after - before;
    }

    /** Sets an exact value (administrative/testing hook); returns the stored value. */
    public static int set(CompoundTag data, int factionIndex, int value) {
        String factionId = ProjectYPdaCatalog.factionId(factionIndex);
        if (data == null || factionId.isBlank()) {
            return 0;
        }
        int stored = clamp(value);
        CompoundTag reputations = data.getCompound(KEY).copy();
        reputations.putInt(factionId, stored);
        data.put(KEY, reputations);
        return stored;
    }

    public static void copy(CompoundTag source, CompoundTag target) {
        if (source == null || target == null) {
            return;
        }
        if (source.contains(KEY, Tag.TAG_COMPOUND)) {
            target.put(KEY, source.getCompound(KEY).copy());
        }
    }
}
