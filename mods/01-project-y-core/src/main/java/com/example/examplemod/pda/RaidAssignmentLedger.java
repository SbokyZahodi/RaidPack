package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Claims only raid work, retaining contracts and its progress through death and recovery. */
final class RaidAssignmentLedger {
    static final String FLAG = "project_y_raid_assignment";
    record Entry(String id, CompoundTag data, ProjectYPdaCatalog.Type type) { }
    record Settlement(List<Entry> entries, int completed, int rating) { }

    private RaidAssignmentLedger() { }

    /** Preserve old accepted work as a queue, issuing at most four distinct types in one raid. */
    static List<String> selectLegacy(CompoundTag states, QuestLocation location) {
        List<String> selected = new ArrayList<>();
        var types = new java.util.HashSet<ProjectYPdaCatalog.Type>();
        for (String id : new java.util.TreeSet<>(states.getAllKeys())) {
            var meta = ProjectYQuestDirector.metaFromState(states.getCompound(id), id);
            if (meta == null || ContractRules.isContract(meta.type()) || meta.location() != location) continue;
            if (selected.size() == RaidAssignmentRules.COUNT) break;
            if (types.add(meta.type())) selected.add(id);
        }
        return List.copyOf(selected);
    }

    static Settlement claim(CompoundTag states, boolean extracted, Predicate<Entry> ready) {
        List<Entry> entries = new ArrayList<>();
        int completed = 0;
        for (String id : new java.util.TreeSet<>(states.getAllKeys())) {
            CompoundTag data = states.getCompound(id);
            if (!data.getBoolean(FLAG)) continue;
            var type = ProjectYPdaCatalog.typeOf(data.getString("project_y_quest_offer_type"));
            if (type == null || ContractRules.isContract(type)) continue;
            Entry entry = new Entry(id, data, type);
            entries.add(entry);
            if ((extracted || !RaidAssignmentRules.delivery(type)) && ready.test(entry)) completed++;
        }
        // Claim after all checks, so an exception in a check cannot partially consume the batch.
        for (Entry entry : entries) states.remove(entry.id());
        return new Settlement(List.copyOf(entries), completed,
                RaidAssignmentRules.ratingDelta(completed, entries.size()));
    }
}
