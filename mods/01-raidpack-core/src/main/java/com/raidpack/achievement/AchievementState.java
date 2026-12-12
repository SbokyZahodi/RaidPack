package com.raidpack.achievement;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure per-character achievement progress, extraction streak and transient
 * active-raid flags. Free of Minecraft world/server state for offline testing.
 */
public final class AchievementState {
    public static final String ROOT_KEY = "project_y_achievements";
    private static final String ENTRIES_KEY = "Entries";
    private static final String STREAK_KEY = "ExtractionStreak";
    private static final String RAID_KEY = "ActiveRaid";
    private static final String KEY_PROGRESS = "Progress";
    private static final String KEY_TIER = "Tier";
    private static final String KEY_UNLOCKED_AT = "UnlockedAt";
    private static final String FLAG_BLOWOUT = "BlowoutStruck";
    private static final String FLAG_AIRDROP = "AirdropLooted";
    private static final String FLAG_TIP_STASH = "TipStashOpened";

    public record Entry(int progress, int unlockedTier, long unlockedAtMillis) {
        public static final Entry EMPTY = new Entry(0, 0, 0L);

        public Entry {
            progress = Math.max(0, progress);
            unlockedTier = Math.max(0, unlockedTier);
            unlockedAtMillis = Math.max(0L, unlockedAtMillis);
        }

        public boolean unlocked() { return unlockedTier > 0; }
    }

    public record Unlock(String id, int tier) {}

    public record ExtractionCheck(
            boolean criticalHealth,
            boolean activeInfection,
            boolean extractedMaxBrightnessArtefact,
            boolean extractedEpicArtefact,
            int completedAssignments,
            int remainingAssignments,
            long extractedLootValue) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private int extractionStreak;
    private boolean blowoutStruck;
    private boolean airdropLooted;
    private boolean tipStashOpened;

    public AchievementState() {}

    public Entry entry(String id) {
        return entries.getOrDefault(id, Entry.EMPTY);
    }

    public Map<String, Entry> entries() {
        return Map.copyOf(entries);
    }

    public int extractionStreak() { return extractionStreak; }
    public boolean blowoutStruck() { return blowoutStruck; }
    public boolean airdropLooted() { return airdropLooted; }
    public boolean tipStashOpened() { return tipStashOpened; }

    public int unlockedCount() {
        int count = 0;
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            if (entry(def.id()).unlocked()) count++;
        }
        return count;
    }

    public long newestUnlockedAt() {
        long newest = 0L;
        for (Entry entry : entries.values()) {
            if (entry.unlockedAtMillis() > newest) newest = entry.unlockedAtMillis();
        }
        return newest;
    }

    public int unseenSince(long seenAtMillis) {
        int count = 0;
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            Entry e = entry(def.id());
            if (e.unlocked() && e.unlockedAtMillis() > seenAtMillis) count++;
        }
        return count;
    }

    public void beginRaid() {
        blowoutStruck = false;
        airdropLooted = false;
        tipStashOpened = false;
    }

    public void clearActiveRaidFlags() {
        blowoutStruck = false;
        airdropLooted = false;
        tipStashOpened = false;
    }

    public void markBlowoutStruck() { blowoutStruck = true; }
    public void markAirdropLooted() { airdropLooted = true; }
    public void markTipStashOpened() { tipStashOpened = true; }

    /** Death or failed raid breaks the consecutive extraction streak. */
    public void resetStreak() {
        extractionStreak = 0;
        AchievementCatalog.Definition streakDef = AchievementCatalog.find(AchievementCatalog.LUCKY_STREAK);
        if (streakDef != null && !entry(streakDef.id()).unlocked()) {
            entries.put(streakDef.id(), Entry.EMPTY);
        }
        clearActiveRaidFlags();
    }

    /** Directly unlocks one single-step achievement (or advances tiered to next tier). */
    public List<Unlock> unlock(String id, long nowMillis) {
        AchievementCatalog.Definition def = AchievementCatalog.find(id);
        if (def == null) return List.of();
        Entry current = entry(id);
        if (current.unlockedTier() >= def.maxTier()) return List.of();
        int nextTier = current.unlockedTier() + 1;
        int targetProgress = Math.max(current.progress(), def.thresholdForTier(nextTier));
        entries.put(id, new Entry(targetProgress, nextTier, nowMillis));
        return List.of(new Unlock(id, nextTier));
    }

    /** Adds progress toward a cumulative achievement and unlocks any newly reached tiers. */
    public List<Unlock> addProgress(String id, int delta, long nowMillis) {
        if (delta <= 0) return List.of();
        AchievementCatalog.Definition def = AchievementCatalog.find(id);
        if (def == null) return List.of();
        Entry current = entry(id);
        int nextProgress = (int) Math.min(Integer.MAX_VALUE, (long) current.progress() + delta);
        return setProgressInternal(def, current, nextProgress, nowMillis);
    }

    /** Sets progress (monotonically once unlocked) and unlocks newly reached tiers. */
    public List<Unlock> setProgress(String id, int progress, long nowMillis) {
        AchievementCatalog.Definition def = AchievementCatalog.find(id);
        if (def == null) return List.of();
        Entry current = entry(id);
        int clamped = Math.max(0, progress);
        if (current.unlocked()) {
            clamped = Math.max(current.progress(), clamped);
        }
        return setProgressInternal(def, current, clamped, nowMillis);
    }

    private List<Unlock> setProgressInternal(AchievementCatalog.Definition def, Entry current,
                                             int nextProgress, long nowMillis) {
        int newTier = Math.max(current.unlockedTier(), def.tierForProgress(nextProgress));
        if (newTier > current.unlockedTier()) {
            List<Unlock> unlocks = new ArrayList<>(newTier - current.unlockedTier());
            for (int tier = current.unlockedTier() + 1; tier <= newTier; tier++) {
                unlocks.add(new Unlock(def.id(), tier));
            }
            entries.put(def.id(), new Entry(nextProgress, newTier, nowMillis));
            return List.copyOf(unlocks);
        }
        if (nextProgress != current.progress()) {
            entries.put(def.id(), new Entry(nextProgress, current.unlockedTier(), current.unlockedAtMillis()));
        }
        return List.of();
    }

    /** Evaluates every extraction-gated achievement in one pass and clears raid flags. */
    public List<Unlock> settleExtraction(ExtractionCheck check, long nowMillis) {
        List<Unlock> unlocked = new ArrayList<>();
        unlocked.addAll(unlock(AchievementCatalog.FIRST_EXTRACTION, nowMillis));

        extractionStreak = Math.min(1_000_000, extractionStreak + 1);
        unlocked.addAll(setProgress(AchievementCatalog.LUCKY_STREAK, extractionStreak, nowMillis));
        unlocked.addAll(addProgress(AchievementCatalog.WONT_DIE_HERE, 1, nowMillis));

        if (blowoutStruck) {
            unlocked.addAll(unlock(AchievementCatalog.BLOWOUT_SURVIVOR, nowMillis));
        }
        if (check != null) {
            if (check.criticalHealth() && check.activeInfection()) {
                unlocked.addAll(unlock(AchievementCatalog.ON_A_PRAYER, nowMillis));
            }
            if (check.extractedMaxBrightnessArtefact()) {
                unlocked.addAll(unlock(AchievementCatalog.MY_EYES, nowMillis));
            }
            if (check.extractedEpicArtefact()) {
                unlocked.addAll(unlock(AchievementCatalog.LEGENDARY_FIND, nowMillis));
            }
            if (check.completedAssignments() >= 4 && check.remainingAssignments() == 0) {
                unlocked.addAll(unlock(AchievementCatalog.CLEAN_WORK, nowMillis));
            }
            if (check.extractedLootValue() >= AchievementCatalog.BIG_SCORE_THRESHOLD) {
                unlocked.addAll(unlock(AchievementCatalog.BIG_SCORE, nowMillis));
            }
        }
        if (airdropLooted) {
            unlocked.addAll(unlock(AchievementCatalog.IS_THAT_FOR_ME, nowMillis));
        }
        if (tipStashOpened) {
            unlocked.addAll(unlock(AchievementCatalog.BY_A_TIP, nowMillis));
        }
        clearActiveRaidFlags();
        return List.copyOf(unlocked);
    }

    public void resetAll() {
        entries.clear();
        extractionStreak = 0;
        clearActiveRaidFlags();
    }

    public CompoundTag save() {
        CompoundTag root = new CompoundTag();
        CompoundTag mapTag = new CompoundTag();
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            Entry e = entries.get(def.id());
            if (e == null || (e.progress() == 0 && e.unlockedTier() == 0)) continue;
            CompoundTag item = new CompoundTag();
            item.putInt(KEY_PROGRESS, e.progress());
            item.putInt(KEY_TIER, e.unlockedTier());
            item.putLong(KEY_UNLOCKED_AT, e.unlockedAtMillis());
            mapTag.put(def.id(), item);
        }
        root.put(ENTRIES_KEY, mapTag);
        root.putInt(STREAK_KEY, extractionStreak);
        if (blowoutStruck || airdropLooted || tipStashOpened) {
            CompoundTag raid = new CompoundTag();
            raid.putBoolean(FLAG_BLOWOUT, blowoutStruck);
            raid.putBoolean(FLAG_AIRDROP, airdropLooted);
            raid.putBoolean(FLAG_TIP_STASH, tipStashOpened);
            root.put(RAID_KEY, raid);
        }
        return root;
    }

    public static AchievementState load(CompoundTag root) {
        AchievementState state = new AchievementState();
        if (root == null || root.isEmpty()) return state;
        state.extractionStreak = Math.max(0, root.getInt(STREAK_KEY));
        if (root.contains(ENTRIES_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag mapTag = root.getCompound(ENTRIES_KEY);
            for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
                if (!mapTag.contains(def.id(), Tag.TAG_COMPOUND)) continue;
                CompoundTag item = mapTag.getCompound(def.id());
                int progress = Math.max(0, item.getInt(KEY_PROGRESS));
                int tier = Math.max(0, Math.min(def.maxTier(), item.getInt(KEY_TIER)));
                long unlockedAt = Math.max(0L, item.getLong(KEY_UNLOCKED_AT));
                state.entries.put(def.id(), new Entry(progress, tier, unlockedAt));
            }
        }
        if (root.contains(RAID_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag raid = root.getCompound(RAID_KEY);
            state.blowoutStruck = raid.getBoolean(FLAG_BLOWOUT);
            state.airdropLooted = raid.getBoolean(FLAG_AIRDROP);
            state.tipStashOpened = raid.getBoolean(FLAG_TIP_STASH);
        }
        return state;
    }

    public static void copy(CompoundTag source, CompoundTag target) {
        if (source != null && target != null && source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            target.put(ROOT_KEY, source.getCompound(ROOT_KEY).copy());
        }
    }
}
