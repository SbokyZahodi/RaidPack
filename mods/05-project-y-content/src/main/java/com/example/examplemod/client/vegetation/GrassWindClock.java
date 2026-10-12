package com.example.examplemod.client.vegetation;

/** A frame clock independent of the age of a saved world and the server tick rate. */
final class GrassWindClock {
    private long previous;
    private boolean started, wasPaused;
    private double elapsed;
    float current() { return (float) elapsed; }

    float seconds(long now, boolean paused) {
        if (started && !paused && !wasPaused) elapsed += Math.max(0, now - previous) * 1.0e-9;
        previous = now;
        started = true;
        wasPaused = paused;
        return (float) elapsed;
    }
}
