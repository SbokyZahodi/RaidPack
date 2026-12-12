package com.raidpack.client.hudshader;

import net.minecraft.client.multiplayer.ClientLevel;

/** Client presentation bridge for hazard modules using server-synchronized field geometry. */
public final class HudContaminationExposure {
    private static final Snapshot EMPTY = new Snapshot(null, false, false, false, false);
    private static volatile Snapshot snapshot = EMPTY;

    private HudContaminationExposure() { }

    public static void publish(ClientLevel level, boolean bio, boolean thermal, boolean radiation) {
        publish(level, bio, thermal, radiation, false);
    }

    public static void publish(ClientLevel level, boolean bio, boolean thermal, boolean radiation, boolean psi) {
        snapshot = level == null ? EMPTY : new Snapshot(level, bio, thermal, radiation, psi);
    }

    static Snapshot forLevel(ClientLevel level) {
        Snapshot current = snapshot;
        return level != null && current.level() == level ? current : EMPTY;
    }

    static void reset() {
        snapshot = EMPTY;
    }

    record Snapshot(ClientLevel level, boolean bio, boolean thermal, boolean radiation, boolean psi) { }
}
