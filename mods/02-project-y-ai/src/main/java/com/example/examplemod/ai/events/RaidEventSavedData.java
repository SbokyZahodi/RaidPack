package com.example.examplemod.ai.events;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** World-wide cooldown survives returning to base, a new raid, and server restart. */
public final class RaidEventSavedData extends SavedData {
    private long nextAllowed;
    public static RaidEventSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(RaidEventSavedData::load,
                RaidEventSavedData::new, "project_y_rare_events");
    }
    private static RaidEventSavedData load(CompoundTag tag) {
        var data = new RaidEventSavedData();
        data.nextAllowed = Math.max(0, tag.getLong("NextAllowed"));
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) { tag.putLong("NextAllowed", nextAllowed); return tag; }
    public long nextAllowed() { return nextAllowed; }
    public void started(long now) { nextAllowed = now + RaidEventRules.COOLDOWN; setDirty(); }
}
