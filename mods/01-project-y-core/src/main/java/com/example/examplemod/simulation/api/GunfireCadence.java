package com.example.examplemod.simulation.api;

/** Virtual audio timing only; never controls damage, ammunition or physical NPC firing. */
public record GunfireCadence(int shotInterval, int minShots, int maxShots, int minPause, int maxPause) {
    public static final GunfireCadence SILENT = new GunfireCadence(1, 0, 0, 1, 1);

    public GunfireCadence {
        if (shotInterval < 1 || minShots < 0 || maxShots < minShots || maxShots > 12
                || minPause < shotInterval || maxPause < minPause)
            throw new IllegalArgumentException("Invalid gunfire cadence");
    }

    public static GunfireCadence automatic(int rpm) {
        int interval = interval(rpm);
        return new GunfireCadence(interval, 3, 6, Math.max(interval, 10), Math.max(interval, 32));
    }

    public static GunfireCadence single(int rpm) {
        int interval = interval(rpm);
        return new GunfireCadence(interval, 1, 1, Math.max(interval, 6), Math.max(interval, 18));
    }

    private static int interval(int rpm) {
        return (int) Math.ceil(1200.0 / Math.max(30, Math.min(1200, rpm)));
    }
}
