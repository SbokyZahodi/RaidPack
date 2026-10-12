package com.example.examplemod.simulation.persistence;

import com.example.examplemod.simulation.runtime.SimulationRuntime;
import com.google.gson.Gson;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Diagnostic checkpoint and crash tombstone. V1 deliberately terminates interrupted raids. */
public final class RaidSimulationSavedData extends SavedData {
    private static final Gson JSON = new Gson();
    private CompoundTag contents = new CompoundTag();
    private boolean supported = true;
    public static RaidSimulationSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                RaidSimulationSavedData::load, RaidSimulationSavedData::new, "project_y_raid_simulation");
    }
    public static RaidSimulationSavedData load(CompoundTag tag) {
        RaidSimulationSavedData data = new RaidSimulationSavedData();
        data.contents = tag.copy();
        data.supported = tag.getInt("schemaVersion") == 1;
        return data;
    }
    public boolean supported() { return supported; }
    public void checkpoint(SimulationRuntime runtime, String profileHash) {
        if (!supported) throw new IllegalStateException("Unsupported simulation save version; original retained");
        contents.putInt("schemaVersion", 1);
        contents.putUUID("sessionId", runtime.session());
        contents.putBoolean("finished", runtime.finished());
        contents.putLong("tick", runtime.tickCount());
        contents.putString("profileHash", profileHash);
        contents.putString("groups", JSON.toJson(runtime.views()));
        contents.putString("bindings", JSON.toJson(runtime.bindings()));
        contents.putString("encounters", JSON.toJson(runtime.encounters()));
        contents.putString("bodies", JSON.toJson(runtime.bodies()));
        setDirty();
    }
    public void terminateInterrupted() {
        if (supported && !contents.isEmpty() && !contents.getBoolean("finished")) {
            contents.putBoolean("finished", true);
            contents.putString("reason", "server_restart");
            setDirty();
        }
    }
    @Override public CompoundTag save(CompoundTag tag) { return contents.copy(); }
}
