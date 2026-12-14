package com.raidpack.extraction;

import com.raidpack.discovery.StashLootRules;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Finite stash identities within one raid, including the previous single-cache save format. */
public final class RaidStashState {
    public static final String LEGACY_ID = "legacy";

    private RaidStashState() { }

    public static ListTag caches(CompoundTag state) {
        if (!state.contains("Caches", Tag.TAG_LIST)) {
            ListTag caches = new ListTag();
            if (state.getBoolean("HasCache")) {
                CompoundTag cache = new CompoundTag();
                cache.putString("Id", LEGACY_ID);
                for (String key : new String[]{"Cache", "AreaX", "AreaZ", "Revealed", "Found"}) {
                    if (state.contains(key)) cache.put(key, state.get(key).copy());
                }
                cache.putInt("Level", 1);
                caches.add(cache);
            }
            state.put("Caches", caches);
        }
        return state.getList("Caches", Tag.TAG_COMPOUND);
    }

    public static CompoundTag find(CompoundTag state, String id) {
        String resolved = id.isBlank() ? LEGACY_ID : id;
        ListTag caches = caches(state);
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            if (cache.getString("Id").equals(resolved)) return cache;
        }
        return new CompoundTag();
    }

    public static boolean reserved(CompoundTag state, long position) {
        ListTag caches = caches(state);
        for (int i = 0; i < caches.size(); i++) {
            if (caches.getCompound(i).getLong("Cache") == position) return true;
        }
        return false;
    }

    public static CompoundTag forSource(CompoundTag state, String sourceId) {
        if (sourceId.isBlank()) return new CompoundTag();
        String boundId = state.getCompound("SourceBindings").getString(sourceId);
        if (!boundId.isBlank()) return find(state, boundId);
        ListTag caches = caches(state);
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            if (cache.getString("SourceId").equals(sourceId)) return cache;
        }
        return new CompoundTag();
    }

    public static void bindSource(CompoundTag state, String sourceId, String cacheId) {
        if (sourceId.isBlank()) return;
        CompoundTag bindings = state.getCompound("SourceBindings");
        // A body that received a duplicate clue must not acquire a new reward on reload.
        if (!bindings.contains(sourceId)) bindings.putString(sourceId, cacheId);
        state.put("SourceBindings", bindings);
    }

    public static boolean canAdd(CompoundTag state) {
        // Completed caches still count: opening one must never replenish the reward budget.
        return caches(state).size() < StashLootRules.MAX_STASHES;
    }

    /** How a fresh clue obtains its stash. */
    public enum Claim { BODY, NEW, SHARED }

    /**
     * A clue from a body that already owns a stash reuses it, a clue within the
     * raid budget earns its own stash, and only an exhausted budget shares an
     * unsearched one. A stash must never collect several fresh clues.
     */
    public static Claim claim(CompoundTag state, String sourceId) {
        if (!forSource(state, sourceId).isEmpty()) return Claim.BODY;
        return canAdd(state) ? Claim.NEW : Claim.SHARED;
    }

    public static int hints(CompoundTag cache) {
        return cache.getInt("Hints");
    }

    public static void addHint(CompoundTag cache) {
        cache.putInt("Hints", hints(cache) + 1);
    }

    /** The unsearched stash with the fewest clues, so shared clues spread out instead of stacking. */
    public static CompoundTag leastHinted(CompoundTag state) {
        ListTag caches = caches(state);
        CompoundTag best = new CompoundTag();
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            if (cache.getBoolean("Found") || cache.getBoolean("Trap")) continue;
            if (best.isEmpty() || hints(cache) < hints(best)) best = cache;
        }
        return best;
    }
}
