package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

/** Offline checks for feedback bounds, falloff continuity and contact audibility contracts. */
public final class AnomalyPresentationTest {
    public static void main(String[] args) {
        for (double radius : new double[]{0, 1.5, 4, 20}) {
            float previous = 1;
            for (double distance = 0; distance < 40; distance += 0.01) {
                float value = AnomalyPresentation.proximity(distance, radius);
                require(Float.isFinite(value) && value >= 0 && value <= 1, "Invalid feedback strength");
                require(value <= previous + 1e-6, "Feedback grows with distance");
                require(previous - value < 0.004, "Abrupt feedback boundary");
                previous = value;
            }
            require(AnomalyPresentation.proximity(Math.max(1.5, radius) + 8, radius) == 0,
                    "Distant discharge shakes camera");
        }
        require(AnomalyPresentation.proximity(Double.NaN, 1.5) == 0, "Invalid distance leaks into camera");
        for (AnomalyType type : AnomalyType.values()) {
            boolean emissive = type == AnomalyType.ELECTRA || type == AnomalyType.KISSEL;
            require(AnomalyPresentation.nightBrightness(type, 1) == 1, "Daylight appearance changed");
            require(AnomalyPresentation.nightBrightness(type, 0) == (emissive ? 1 : 0.18F),
                    "Wrong night brightness: " + type);
            float previousBrightness = AnomalyPresentation.nightBrightness(type, 0);
            for (int i = 1; i <= 1000; i++) {
                float brightness = AnomalyPresentation.nightBrightness(type, i / 1000.0F);
                require(brightness >= previousBrightness && brightness - previousBrightness < 0.002F,
                        "Abrupt daylight transition: " + type);
                if (emissive) require(brightness == 1, "Emissive exception dimmed: " + type);
                previousBrightness = brightness;
            }
            var p = AnomalyPresentation.profile(type);
            require(p.lifetime() > 0 && p.lifetime() <= type.cooldownTicks(), "Visual outlives cooldown");
            require(p.decay() > 0 && p.decay() <= 1 && Math.abs(p.fov()) <= 4, "Unbounded camera reaction");
            require(!type.hitSoundId().equals(type.ambientSoundId()), "Impact reuses ambient: " + type);
        }
        System.out.println("Anomaly presentation: bounded feedback, continuous distance falloff, distinct impact events passed.");
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
