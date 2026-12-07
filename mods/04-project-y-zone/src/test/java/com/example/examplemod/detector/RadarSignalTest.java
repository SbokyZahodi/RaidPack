package com.example.examplemod.detector;

public final class RadarSignalTest {
    public static void main(String[] args) {
        require(RadarSignal.intervalTicks(0) == 6, "Zero distance must use fast cadence");
        require(RadarSignal.intervalTicks(48 * 48) == 36, "Max range must use slow cadence");
        require(RadarSignal.intervalTicks(49 * 49) == 0, "Out of range must be silent");
        require(!RadarSignal.isRareTier(0) && !RadarSignal.isRareTier(1), "Common/Uncommon must not pass rare filter");
        require(RadarSignal.isRareTier(2) && RadarSignal.isRareTier(3), "Rare/Epic must pass rare filter");
        System.out.println("RadarSignalTest passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
