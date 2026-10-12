package com.example.examplemod.weather;

import com.example.examplemod.atmosphere.ZoneWeather;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Durable Zone atmosphere clock, stored on the overworld. The director rolls
 * weather states ahead of time; short interruptible phases never persist as
 * surprises across restarts because the deadline is stored next to the state.
 */
public final class ZoneWeatherSavedData extends SavedData {
    public static final String STORAGE_NAME = "project_y_weather";

    private ZoneWeather state = ZoneWeather.CLEAR;
    private long phaseEndGameTime;
    private boolean parked;

    private ZoneWeatherSavedData() {
    }

    public static ZoneWeatherSavedData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
                ZoneWeatherSavedData::load, ZoneWeatherSavedData::new, STORAGE_NAME);
    }

    public static ZoneWeatherSavedData load(CompoundTag tag) {
        ZoneWeatherSavedData data = new ZoneWeatherSavedData();
        data.state = ZoneWeather.fromId(tag.getString("state"));
        data.phaseEndGameTime = Math.max(0L, tag.getLong("phaseEnd"));
        data.parked = tag.getBoolean("parked");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putString("state", state.id());
        tag.putLong("phaseEnd", phaseEndGameTime);
        tag.putBoolean("parked", parked);
        return tag;
    }

    public ZoneWeather state() {
        return state;
    }

    public long phaseEndGameTime() {
        return phaseEndGameTime;
    }

    public boolean parked() {
        return parked;
    }

    public void enter(ZoneWeather next, long phaseEndGameTime) {
        this.state = next;
        this.phaseEndGameTime = phaseEndGameTime;
        this.parked = false;
        setDirty();
    }

    public void setParked(boolean parked) {
        this.parked = parked;
        setDirty();
    }
}
