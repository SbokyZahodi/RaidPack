package com.example.examplemod.client;

import java.nio.file.Path;

/** Offline regression check for the map-only copy filter. */
public final class ProjectYMapSnapshotTest {
    private static int checks;

    private ProjectYMapSnapshotTest() {
    }

    public static void main(String[] args) {
        expect(true, "level.dat");
        expect(true, "project_y_zones.json");
        expect(true, "project_y_raid_life.json");
        expect(true, "region/r.0.0.mca");
        expect(true, "DIM-1/region/r.0.0.mca");
        expect(true, "DIM1/poi/r.0.0.mca");
        expect(true, "data/raids.dat");
        expect(false, "playerdata/player.dat");
        expect(false, "advancements/player.json");
        expect(true, "entities/r.0.0.mca");
        expect(false, "session.lock");
        expect(false, "data/project_y_regions.dat");
        expect(false, "DIM1/entities/r.0.0.mca");
        System.out.println("Map snapshot filter: " + checks + " checks passed.");
    }

    private static void expect(boolean expected, String relative) {
        checks++;
        boolean actual = ProjectYMapSnapshot.isSnapshotFile(Path.of(relative));
        if (actual != expected) {
            throw new AssertionError(relative + " expected=" + expected + " actual=" + actual);
        }
    }
}
