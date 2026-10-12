package com.example.examplemod.pda;

import java.util.List;

/** Offline regression checks for territory holds and district spacing. */
public final class TerritoryCheckRulesTest {
    public static void main(String[] args) {
        var first = new TerritoryCheckRules.Point(-5500, 64, 2500, false, 0);
        var second = new TerritoryCheckRules.Point(-5450, 64, 2500, false, 0);
        var third = new TerritoryCheckRules.Point(-5500, 64, 2550, false, 0);
        List<TerritoryCheckRules.Point> points = List.of(first, second, third);
        TerritoryCheckRules.Progress progress = null;
        for (int tick = 0; tick < TerritoryCheckRules.HOLD_TICKS - 1; tick++) {
            progress = TerritoryCheckRules.tick(points, first.x(), first.y(), first.z());
            points = progress.points();
        }
        require(progress.checked() == 0 && progress.pointTicks() == 199, "full ten-second hold required");
        progress = TerritoryCheckRules.tick(points, first.x(), first.y(), first.z());
        require(progress.checked() == 1 && progress.pointTicks() == 0, "completion clears hold timer");
        require(progress.pendingPoints().equals(List.of(second, third)), "checked point leaves pending targets");
        progress = TerritoryCheckRules.tick(progress.points(), first.x(), first.y(), first.z());
        require(progress.checked() == 1 && progress.pointTicks() == 0, "staying cannot restart a checked point");

        // Verify out of order: totals include checked entries later in the list.
        points = List.of(first, second, new TerritoryCheckRules.Point(third.x(), third.y(), third.z(), true, 200));
        points = List.of(new TerritoryCheckRules.Point(first.x(), first.y(), first.z(), false, 199),
                points.get(1), points.get(2));
        progress = TerritoryCheckRules.tick(points, first.x(), first.y(), first.z());
        require(progress.checked() == 2 && progress.pendingPoints().equals(List.of(second)), "out-of-order count");
        require(progress.points().get(2).ticks() == 0, "old checked timer cleared");
        progress = TerritoryCheckRules.tick(progress.points(), second.x(), second.y(), second.z());
        require(progress.pointTicks() == 1, "next point starts its own timer");
        progress = TerritoryCheckRules.tick(progress.points(), second.x() + 7, second.y(), second.z());
        require(progress.pointTicks() == 0 && progress.points().get(1).ticks() == 0, "leaving resets hold");
        progress = TerritoryCheckRules.tick(progress.points(), second.x(), second.y() + 7, second.z());
        require(progress.wrongHeight() && progress.pointTicks() == 0, "height mismatch cannot count");
        for (int tick = 0; tick < TerritoryCheckRules.HOLD_TICKS; tick++) {
            progress = TerritoryCheckRules.tick(progress.points(), second.x(), second.y(), second.z());
        }
        require(progress.checked() == 3 && progress.pendingPoints().isEmpty()
                && progress.pointTicks() == 0, "all objectives removed after final hold");
        progress = TerritoryCheckRules.tick(List.of(new TerritoryCheckRules.Point(0, 64, 0, false, 199)), 0, 64, 0);
        require(progress.checked() == 1 && progress.pendingPoints().isEmpty(), "legacy single-point objective");
        progress = TerritoryCheckRules.tick(List.of(), 0, 64, 0);
        require(progress.checked() == 0 && progress.pointTicks() == 0, "no issued objectives");

        require(TerritoryCheckRules.fitsArea(first.x() + 96, first.z(), first.x(), first.z(), List.of(first)),
                "district edge allowed");
        require(!TerritoryCheckRules.fitsArea(first.x() + 97, first.z(), first.x(), first.z(), List.of(first)),
                "distant districts rejected");
        require(!TerritoryCheckRules.fitsArea(first.x() + 80, first.z() + 80, first.x(), first.z(), List.of(first)),
                "district is circular");
        require(!TerritoryCheckRules.fitsArea(first.x() + 31, first.z(), first.x(), first.z(), List.of(first)),
                "near-duplicate points rejected");
        require(TerritoryCheckRules.fitsArea(first.x() + 32, first.z(), first.x(), first.z(), List.of(first)),
                "minimum spacing allowed");
        require(!TerritoryCheckRules.fitsArea(second.x() + 10, second.z(), first.x(), first.z(), List.of(first, second)),
                "spacing checked against every selected point");
        System.out.println("TerritoryCheckRulesTest passed");
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
