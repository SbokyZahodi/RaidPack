package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.List;

/** Offline checks for the map targets sent while quests await extraction. */
public final class QuestMapTargetsTest {
    public static void main(String[] args) {
        var target = new ProjectYQuestDirector.TaskPoint(25, 64, -30);
        for (ProjectYPdaCatalog.Type type : ProjectYPdaCatalog.Type.values()) {
            if (ContractRules.isContract(type)) {
                require(ProjectYQuestDirector.snapshotPoints(new CompoundTag(), type).isEmpty(),
                        "Cumulative contracts never have a spawned target");
                continue;
            }
            CompoundTag state = targetState();
            state.putInt("project_y_quest_required", 3);
            state.putInt("project_y_quest_progress", 2);
            require(ProjectYQuestDirector.snapshotPoints(state, type).equals(List.of(target)),
                    type + ": unfinished objective keeps its marker");
            for (int progress : new int[]{3, 4}) {
                state.putInt("project_y_quest_progress", progress);
                require(ProjectYQuestDirector.snapshotPoints(state, type).isEmpty(),
                        type + ": completed objective has no marker or area");
                require(state.getInt("project_y_quest_progress") == progress
                                && state.getInt("project_y_quest_target_x") == target.x(),
                        type + ": map filtering preserves quest state for extraction");
            }
        }

        CompoundTag unissued = targetState();
        require(ProjectYQuestDirector.snapshotPoints(unissued, ProjectYPdaCatalog.Type.MUTANT_HUNT)
                        .equals(List.of(target)),
                "a hunt keeps its marker before the required kill count is assigned");
        require(ProjectYQuestDirector.snapshotPoints(new CompoundTag(), ProjectYPdaCatalog.Type.STASH_RAID)
                        .isEmpty(), "a quest without a target has no marker");

        CompoundTag territory = targetState();
        territory.putInt("project_y_quest_required", 3);
        territory.putInt("project_y_quest_progress", 1);
        ListTag points = new ListTag();
        for (int index = 0; index < 3; index++) {
            CompoundTag point = new CompoundTag();
            point.putInt("x", index * 40);
            point.putInt("y", 64);
            point.putInt("z", 10);
            point.putBoolean("checked", index == 1);
            points.add(point);
        }
        territory.put("project_y_quest_points", points);
        require(ProjectYQuestDirector.snapshotPoints(territory, ProjectYPdaCatalog.Type.TERRITORY_CHECK)
                        .equals(List.of(new ProjectYQuestDirector.TaskPoint(0, 64, 10),
                                new ProjectYQuestDirector.TaskPoint(80, 64, 10))),
                "territory checks remove only the visited point, including out-of-order visits");
        territory.putInt("project_y_quest_progress", 3);
        require(ProjectYQuestDirector.snapshotPoints(territory, ProjectYPdaCatalog.Type.TERRITORY_CHECK)
                        .isEmpty(), "the final territory check clears all map targets");
        System.out.println("Quest map targets: pending and completed objectives passed (no game started).");
    }

    private static CompoundTag targetState() {
        CompoundTag state = new CompoundTag();
        state.putInt("project_y_quest_target_x", 25);
        state.putInt("project_y_quest_target_y", 64);
        state.putInt("project_y_quest_target_z", -30);
        return state;
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
