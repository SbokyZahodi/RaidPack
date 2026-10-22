package com.example.examplemod.detector;

/** Offline distance and sound scheduling checks; no game or world is started. */
public final class ArtefactDetectorSignalTest {
    public static void main(String[] args) {
        require(ArtefactDetectorSignal.intervalTicks(0) == 4, "Close target needs a fast signal");
        require(ArtefactDetectorSignal.intervalTicks(16 * 16) == 22, "Former range edge is now midway");
        require(ArtefactDetectorSignal.intervalTicks(32 * 32) == 40, "32-block range edge needs a slow signal");
        for (double invalid : new double[]{-1, 1024.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            require(ArtefactDetectorSignal.intervalTicks(invalid) == 0, "Invalid/out-of-range target must be silent");
        }
        int previous = 0;
        for (double distance = 0; distance <= 32; distance += 0.125) {
            int interval = ArtefactDetectorSignal.intervalTicks(distance * distance);
            require(interval >= previous && interval >= 4 && interval <= 40,
                    "Walking away must never accelerate beeps");
            previous = interval;
        }
        require(!ArtefactDetectorSignal.shouldBeep(100, null, 0), "No target means no beep");
        require(ArtefactDetectorSignal.shouldBeep(100, null, 40), "New target signals immediately");
        require(!ArtefactDetectorSignal.shouldBeep(104, 100L, 40), "No duplicate beep on the next scan");
        require(!ArtefactDetectorSignal.shouldBeep(136, 100L, 40), "Far target respects cooldown");
        require(ArtefactDetectorSignal.shouldBeep(140, 100L, 40), "Far target beeps when due");
        require(ArtefactDetectorSignal.shouldBeep(104, 100L, 4), "Approaching speeds up the next beep");
        require(!ArtefactDetectorSignal.shouldBeep(104, 104L, 4), "Several devices cannot repeat the same tick");
        require(ArtefactDetectorSignal.shouldBeep(0, 100L, 4), "Clock changes cannot silence the device forever");
        require(ArtefactDetectorSignal.lampBlinking(1000L, 1000L), "The lamp lights at the moment of the beep");
        require(ArtefactDetectorSignal.lampBlinking(1000L, 1240L), "The blink window covers the full flash");
        require(!ArtefactDetectorSignal.lampBlinking(1000L, 1241L), "Between beeps the lens is dark again");
        require(!ArtefactDetectorSignal.lampBlinking(null, 1000L), "A device without flashes stays dark");
        System.out.println("Artefact detector distance, range, cadence, cooldown and lamp blink checks passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
