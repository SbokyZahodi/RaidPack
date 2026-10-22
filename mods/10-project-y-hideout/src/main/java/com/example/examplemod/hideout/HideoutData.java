package com.example.examplemod.hideout;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.UUID;

/** World-local character ledger: purchases and unclaimed orders survive death and logout. */
public final class HideoutData extends SavedData {
    private CompoundTag root = new CompoundTag();
    public static HideoutData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                HideoutData::load, HideoutData::new, "project_y_hideout");
    }
    static HideoutData load(CompoundTag tag) {
        HideoutData result = new HideoutData();
        result.root = tag.copy();
        return result;
    }
    public CompoundTag player(UUID id) {
        String key = id.toString();
        CompoundTag players = root.getCompound("Players");
        if (!root.contains("Players")) root.put("Players", players);
        if (!players.contains(key)) {
            players.put(key, new CompoundTag());
            setDirty();
        }
        return players.getCompound(key);
    }
    public CompoundTag world() { return root; }
    @Override public CompoundTag save(CompoundTag tag) {
        tag.merge(root);
        return tag;
    }
}
