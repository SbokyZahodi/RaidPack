package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

/** Offline geometry regression checks. Run with _dev/tools/test-anomaly-effects.ps1. */
public final class AnomalyMotionTest {
    public static void main(String[] args) {
        for (AnomalyType type : AnomalyType.values()) {
            int lanes = type == AnomalyType.LIGHTER ? 9 : type == AnomalyType.KISSEL ? 7 : 28;
            for (int lane = 0; lane < lanes; lane++) {
                for (int i = 0; i <= 40; i++) {
                    for (double time : new double[]{0, 137.25, 23999.99}) {
                        double u = i / 40.0;
                        var p = AnomalyMotion.point(type, u, time, lane);
                        var wrapped = AnomalyMotion.point(type, u, time + 24000, lane);
                        require(Double.isFinite(p.x() + p.y() + p.z()), "Non-finite " + type);
                        require(Math.hypot(p.x(), p.z()) <= 1.001 && p.y() >= 0 && p.y() <= 1,
                                "Outside field " + type);
                        require(distance(p, wrapped) < 1e-8, "Time wrap jump " + type);
                        var next = AnomalyMotion.point(type, u, time + 0.001, lane);
                        require(distance(p, next) < 0.001, "Discontinuous animation " + type);
                    }
                }
            }
        }
        for (int lane = 0; lane < 18; lane++) {
            double cycle = AnomalyMotion.cycle(137.25, lane);
            require(cycle >= 0 && cycle < 1, "Fragment age outside normalized lifetime");
            require(Math.abs(cycle - AnomalyMotion.cycle(24137.25, lane)) < 1e-10,
                    "Fragment time wrap jump");
        }
        var bottom = AnomalyMotion.point(AnomalyType.CAROUSEL, 0, 0, 0);
        var top = AnomalyMotion.point(AnomalyType.CAROUSEL, 1, 0, 0);
        require(top.y() > bottom.y() && Math.hypot(top.x(), top.z()) > Math.hypot(bottom.x(), bottom.z()),
                "Carousel vortex must widen upward");
        System.out.println("Anomaly motion: bounds, continuity, time wrap and carousel shape passed.");
    }

    private static double distance(AnomalyMotion.Point a, AnomalyMotion.Point b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
