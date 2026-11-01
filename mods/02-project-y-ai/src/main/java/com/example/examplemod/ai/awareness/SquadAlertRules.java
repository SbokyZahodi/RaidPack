package com.example.examplemod.ai.awareness;

/** A squad's combat report travels farther than an unaided cry from a nearby ally. */
public final class SquadAlertRules {
    public static final double SQUAD_RADIUS = 192;
    public static final double SQUAD_VERTICAL_RADIUS = 48;
    public static final double NOISE_VERTICAL_RADIUS = 24;

    private SquadAlertRules() {}

    public static boolean receives(boolean sameSquad, double distanceSqr, double verticalDistance,
                                   double noiseRadius) {
        double radius = sameSquad ? Math.max(SQUAD_RADIUS, noiseRadius) : noiseRadius;
        double vertical = sameSquad ? SQUAD_VERTICAL_RADIUS : NOISE_VERTICAL_RADIUS;
        return distanceSqr <= radius * radius && Math.abs(verticalDistance) <= vertical;
    }
}
