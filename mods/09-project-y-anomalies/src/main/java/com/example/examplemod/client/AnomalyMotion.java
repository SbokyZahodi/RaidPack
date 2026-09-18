package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

/** Continuous flow paths in normalized field coordinates; no game runtime required. */
public final class AnomalyMotion {
    public record Point(double x, double y, double z) { }

    private AnomalyMotion() { }

    public static double cycle(double time, int lane) {
        double phase = time / 120.0 + lane * 0.61803398875;
        return phase - Math.floor(phase);
    }

    public static Point point(AnomalyType type, double u, double time, int lane) {
        double phase = lane * 2.3999632297;
        // Integer cycles per 24000 ticks keep the renderer time wrap continuous.
        double t = time * Math.PI / 120;
        double angle = phase + u * Math.PI * 3 - t;
        double radius;
        double y;
        switch (type) {
            case CAROUSEL -> {
                // A low, warm dust vortex: the outer stream opens upward while
                // the inner stream stays close to the ground as a readable eye.
                double turbulence = Math.sin(phase * 1.7 + u * 11.0 - t * 2.5);
                radius = 0.12 + 0.67 * u + 0.045 * turbulence;
                y = 0.035 + u * 0.62 + 0.018 * Math.sin(phase + u * 9.0 - t * 2.0);
                angle = phase + u * Math.PI * 4.5 + t * 2.0
                        + 0.16 * Math.sin(phase + u * 6.0 + t);
            }
            case FUNNEL -> {
                radius = 0.12 + 0.73 * u + 0.035 * Math.sin(phase + u * 15 + t);
                y = 0.05 + u * 0.9;
                angle = phase + u * Math.PI * 5 + t * 2;
            }
            case BLACKHOLE -> {
                radius = 0.3 + 0.58 * u;
                angle = phase + u * Math.PI * 4 - t * 2;
                y = 0.45 + Math.sin(angle) * radius * 0.24;
            }
            case KISSEL -> {
                radius = 0.15 + lane * 0.1 + 0.035 * Math.sin(angle * 3 + t);
                y = 0.015 + 0.009 * Math.sin(angle * 4 - t * 2);
                angle = phase + u * Math.PI * 2 + t * 0.5;
            }
            case TRAMPOLINE -> {
                radius = 0.18 + u * 0.7 + 0.035 * Math.sin(t * 2 + lane);
                y = 0.06 + 0.12 * Math.pow(Math.sin(u * Math.PI), 2);
            }
            case LIGHTER -> {
                radius = Math.sqrt((lane + 0.5) / 9.0) * 0.7;
                double height = 0.5 + 0.22 * Math.sin(t * 3 + phase);
                return new Point(Math.cos(phase) * radius + Math.sin(t * 4 + phase + u * 5) * u * 0.12,
                        u * height, Math.sin(phase) * radius + Math.cos(t * 3 + phase + u * 4) * u * 0.12);
            }
            default -> { radius = 0; y = 0; }
        }
        return new Point(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
    }
}
