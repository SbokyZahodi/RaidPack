package com.example.examplemod.ai.events;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** World-wide cooldown survives returning to base, a new raid, and server restart. */
public final class RaidEventSavedData extends SavedData {
    private long nextAllowed;
    private long combatNextAllowed;
    public static RaidEventSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(RaidEventSavedData::load,
                RaidEventSavedData::new, "project_y_rare_events");
    }
    private static RaidEventSavedData load(CompoundTag tag) {
        var data = new RaidEventSavedData();
        data.nextAllowed = Math.max(0, tag.getLong("NextAllowed"));
        data.combatNextAllowed = Math.max(0, tag.getLong("CombatNextAllowed"));
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        tag.putLong("NextAllowed", nextAllowed);
        tag.putLong("CombatNextAllowed", combatNextAllowed);
        return tag;
    }
    public long nextAllowed(RaidEventRules.Channel channel) {
        return channel == RaidEventRules.Channel.COMBAT ? combatNextAllowed
                : channel == RaidEventRules.Channel.CONTACT ? nextAllowed : 0;
    }
    public void started(RaidEventRules.Channel channel, long now) {
        if (channel == RaidEventRules.Channel.COMBAT) combatNextAllowed = now + RaidEventRules.COMBAT_MIN;
        else if (channel == RaidEventRules.Channel.CONTACT) nextAllowed = now + RaidEventRules.COOLDOWN;
        setDirty();
    }
    public void completed(RaidEventRules.Channel channel, long nextCheck) {
        if (channel != RaidEventRules.Channel.COMBAT) return;
        combatNextAllowed = nextCheck;
        setDirty();
    }
}
