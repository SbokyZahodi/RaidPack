package com.example.examplemod.ai.awareness;

/** Offline reports for spread squads, nearby faction allies and isolated squads. */
public final class SquadAlertRulesTest {
    public static void main(String[] args) {
        for (double noiseRadius : new double[]{64, 80}) {
            check(SquadAlertRules.receives(true, 120 * 120, 0, noiseRadius),
                    "spread squad members receive an attack report beyond cry range");
            check(SquadAlertRules.receives(true, 100 * 100, 32, noiseRadius),
                    "a squad report reaches a member on another floor or slope");
            check(!SquadAlertRules.receives(false, 120 * 120, 0, noiseRadius),
                    "another squad of the same faction does not receive the distant report");
            check(SquadAlertRules.receives(false, 40 * 40, 0, noiseRadius),
                    "nearby faction allies can still hear the wounded");
            check(!SquadAlertRules.receives(false, 50 * 50, 30, noiseRadius),
                    "unrelated listeners keep the ordinary vertical hearing limit");
            check(SquadAlertRules.receives(true, 192 * 192, 48, noiseRadius),
                    "the squad report includes its range boundary");
            check(!SquadAlertRules.receives(true, 193 * 193, 0, noiseRadius),
                    "reports cannot alert a squad across the entire map");
            check(!SquadAlertRules.receives(true, 100 * 100, -49, noiseRadius),
                    "squad reports retain a vertical limit in both directions");
        }
        check(!SquadAlertRules.receives(false, 60 * 60 + 60 * 60, 0, 64),
                "a cry is not heard merely because the listener is inside the query box's corner");
        System.out.println("Squad alerts: spread, vertical separation and unrelated listeners passed (no game started).");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
