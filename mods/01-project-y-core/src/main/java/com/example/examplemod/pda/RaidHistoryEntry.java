package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One archived raid: when it settled, how long the player was in the field and
 * the immutable report that was shown at the moment of settlement.
 *
 * <p>The record owns its bounded NBT form, which is used both for the player's
 * save data and for the archive sync packet — one codec, no drift between what
 * is stored and what the PDA renders.</p>
 */
public record RaidHistoryEntry(long settledAtMillis, int durationTicks, RaidSummary summary, long lootValue) {
    /** Six in-game hours is far beyond any raid deadline; longer values are noise. */
    public static final int MAX_DURATION_TICKS = 6 * 60 * 60 * 20;
    public static final int MAX_TASKS = 32;
    public static final int MAX_ITEMS = 8;

    public RaidHistoryEntry(long settledAtMillis, int durationTicks, RaidSummary summary) {
        this(settledAtMillis, durationTicks, summary, 0L);
    }

    public long totalMoney() {
        return summary.totalMoney() + lootValue;
    }

    public RaidHistoryEntry {
        lootValue = Math.max(0L, lootValue);
        settledAtMillis = Math.max(0L, settledAtMillis);
        durationTicks = Math.max(0, Math.min(MAX_DURATION_TICKS, durationTicks));
        if (summary == null) {
            throw new IllegalArgumentException("Raid history entry needs a summary");
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("When", settledAtMillis);
        tag.putInt("Ticks", durationTicks);
        tag.putString("Outcome", summary.outcome().name());
        tag.putString("Reason", summary.reason() == null ? "" : summary.reason());
        tag.putInt("Quest", Math.max(0, summary.questMoney()));
        tag.putInt("Cash", Math.max(0, summary.cashMoney()));
        tag.putLong("LootValue", lootValue);
        tag.putInt("Remaining", Math.max(0, summary.remainingTasks()));
        tag.putInt("RatingBefore", summary.ratingBefore());
        tag.putInt("RatingAfter", summary.ratingAfter());
        tag.putString("Location", summary.locationId() == null ? "" : summary.locationId());
        ListTag tasks = new ListTag();
        for (RaidSummary.Task task : summary.tasks()) {
            if (tasks.size() >= MAX_TASKS) {
                break;
            }
            tasks.add(saveTask(task));
        }
        tag.put("Tasks", tasks);
        return tag;
    }

    private static CompoundTag saveTask(RaidSummary.Task task) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Title", task.titleKey());
        tag.putString("Faction", task.factionId() == null ? "" : task.factionId());
        tag.putInt("Reputation", task.reputationDelta());
        tag.putInt("Rating", task.ratingDelta());
        tag.putInt("Money", task.moneyDelta());
        ListTag items = new ListTag();
        for (RaidSummary.Item item : task.items()) {
            if (items.size() >= MAX_ITEMS) {
                break;
            }
            CompoundTag saved = new CompoundTag();
            saved.putString("Id", item.catalogId());
            saved.putInt("Count", Math.max(0, item.count()));
            items.add(saved);
        }
        tag.put("Items", items);
        return tag;
    }

    /** Tolerant reader: an unusable report is dropped instead of breaking the archive. */
    public static RaidHistoryEntry load(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        String outcomeId = tag.getString("Outcome");
        RaidSummary.Outcome outcome = parseOutcome(outcomeId);
        List<RaidSummary.Task> tasks = new ArrayList<>();
        ListTag savedTasks = tag.getList("Tasks", Tag.TAG_COMPOUND);
        for (int index = 0; index < savedTasks.size() && tasks.size() < MAX_TASKS; index++) {
            RaidSummary.Task task = loadTask(savedTasks.getCompound(index));
            if (task != null) {
                tasks.add(task);
            }
        }
        RaidSummary summary = new RaidSummary(outcome, tag.getString("Reason"),
                Math.max(0, tag.getInt("Quest")), Math.max(0, tag.getInt("Cash")),
                Math.max(0, tag.getInt("Remaining")), tasks,
                tag.getInt("RatingBefore"), tag.getInt("RatingAfter"),
                tag.getString("Location"));
        return new RaidHistoryEntry(tag.getLong("When"), tag.getInt("Ticks"), summary, tag.getLong("LootValue"));
    }

    private static RaidSummary.Task loadTask(CompoundTag tag) {
        String title = tag.getString("Title");
        if (title.isBlank()) {
            return null;
        }
        List<RaidSummary.Item> items = new ArrayList<>();
        ListTag savedItems = tag.getList("Items", Tag.TAG_COMPOUND);
        for (int index = 0; index < savedItems.size() && items.size() < MAX_ITEMS; index++) {
            CompoundTag saved = savedItems.getCompound(index);
            String id = saved.getString("Id");
            int count = Math.max(0, saved.getInt("Count"));
            if (!id.isBlank() && count > 0) {
                items.add(new RaidSummary.Item(id, count));
            }
        }
        return new RaidSummary.Task(title, tag.getString("Faction"), tag.getInt("Reputation"),
                tag.getInt("Rating"), tag.getInt("Money"), items);
    }

    private static RaidSummary.Outcome parseOutcome(String id) {
        for (RaidSummary.Outcome outcome : RaidSummary.Outcome.values()) {
            if (outcome.name().equalsIgnoreCase(id)) {
                return outcome;
            }
        }
        return RaidSummary.Outcome.ABORTED;
    }

    /** Stable lower-case id used by lang keys and UI branches. */
    public String outcomeId() {
        return summary.outcome().name().toLowerCase(Locale.ROOT);
    }
}
