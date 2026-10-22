package com.example.examplemod.pda;

import java.util.List;

/** Offline regression checks for instant territory visits and wide district spacing. */
public final class TerritoryCheckRulesTest {
    public static void main(String[] args) {
        // Points are inside one district and far apart from each other.
        var first = new TerritoryCheckRules.Point(-5500, 64, 2500, false);
        var second = new TerritoryCheckRules.Point(-5360, 64, 2500, false);
        var third = new TerritoryCheckRules.Point(-5500, 64, 2630, false);
        List<TerritoryCheckRules.Point> points = List.of(first, second, third);

        // A single visit is enough: there is no hold timer any more.
        TerritoryCheckRules.Progress progress = TerritoryCheckRules.visit(points,
                first.x(), first.y(), first.z());
        require(progress.checked() == 1, "one visit verifies the point immediately");
        require(progress.points().get(0).checked(), "the visited point is stored as checked");
        require(progress.pendingPoints().equals(List.of(second, third)),
                "a checked point leaves the pending targets");
        require(!progress.wrongHeight(), "a matching marker is not reported as a height mismatch");

        // Standing still cannot add anything: a visited point is final.
        TerritoryCheckRules.Progress again = TerritoryCheckRules.visit(progress.points(),
                first.x(), first.y(), first.z());
        require(again.checked() == 1 && again.points().get(0).checked(),
                "staying in a checked point changes nothing");

        progress = TerritoryCheckRules.visit(again.points(), second.x(), second.y(), second.z());
        require(progress.checked() == 2 && progress.pendingPoints().equals(List.of(third)),
                "the next visited point checks immediately as well");

        // Walking past the marker at the wrong height must not count.
        TerritoryCheckRules.Progress below = TerritoryCheckRules.visit(progress.points(),
                third.x(), third.y() + 20, third.z());
        require(below.checked() == 2 && below.wrongHeight(),
                "a marker overhead is reported as a height mismatch and stays pending");
        TerritoryCheckRules.Progress away = TerritoryCheckRules.visit(progress.points(),
                third.x() + TerritoryCheckRules.TARGET_RADIUS + 1, third.y(), third.z());
        require(away.checked() == 2 && !away.wrongHeight() && !away.points().get(2).checked(),
                "outside the marker radius nothing is checked or hinted");

        progress = TerritoryCheckRules.visit(below.points(), third.x(), third.y(), third.z());
        require(progress.checked() == 3 && progress.pendingPoints().isEmpty(),
                "the final visited point completes the objective");

        // Out-of-order visits: already checked entries still count, nothing restarts.
        var reordered = List.of(first, second,
                new TerritoryCheckRules.Point(third.x(), third.y(), third.z(), true));
        TerritoryCheckRules.Progress counted = TerritoryCheckRules.visit(reordered,
                first.x(), first.y(), first.z());
        require(counted.checked() == 2 && counted.pendingPoints().equals(List.of(second)),
                "old checked entries are counted out of order");

        // Legacy single-point objective and an empty list.
        TerritoryCheckRules.Progress legacy = TerritoryCheckRules.visit(
                List.of(new TerritoryCheckRules.Point(0, 64, 0, false)), 0, 64, 0);
        require(legacy.checked() == 1 && legacy.pendingPoints().isEmpty(),
                "a legacy single-point objective verifies on visit");
        TerritoryCheckRules.Progress empty = TerritoryCheckRules.visit(List.of(), 0, 64, 0);
        require(empty.checked() == 0 && !empty.wrongHeight(), "no issued objectives");
        require(empty.points().isEmpty(), "no issued objectives produce no points");

        // District must be a run across the area, not a cluster and not the whole map.
        require(TerritoryCheckRules.AREA_RADIUS >= 144,
                "district radius must be wide enough to spread points: " + TerritoryCheckRules.AREA_RADIUS);
        require(TerritoryCheckRules.AREA_RADIUS <= 192,
                "district radius must stay a run-sized district, not the whole map: "
                        + TerritoryCheckRules.AREA_RADIUS);
        require(TerritoryCheckRules.MIN_POINT_DISTANCE >= 72,
                "points must be far apart: " + TerritoryCheckRules.MIN_POINT_DISTANCE);
        require(TerritoryCheckRules.MIN_POINT_DISTANCE <= TerritoryCheckRules.AREA_RADIUS,
                "minimum spacing must fit inside the district");
        require(TerritoryCheckRules.POINT_COUNT >= 3, "a district still has several points");

        int radius = TerritoryCheckRules.AREA_RADIUS;
        int spacing = TerritoryCheckRules.MIN_POINT_DISTANCE;
        require(TerritoryCheckRules.fitsArea(first.x() + radius, first.z(),
                        first.x(), first.z(), List.of(first)),
                "district edge allowed");
        require(!TerritoryCheckRules.fitsArea(first.x() + radius + 1, first.z(),
                        first.x(), first.z(), List.of(first)),
                "distant points rejected");
        require(!TerritoryCheckRules.fitsArea(first.x() + radius, first.z() + radius,
                        first.x(), first.z(), List.of(first)),
                "district is circular, not a square");
        require(TerritoryCheckRules.fitsArea(first.x() + spacing, first.z(),
                        first.x(), first.z(), List.of(first)),
                "minimum spacing allowed");
        require(!TerritoryCheckRules.fitsArea(first.x() + spacing - 1, first.z(),
                        first.x(), first.z(), List.of(first)),
                "near-duplicate points rejected");
        require(!TerritoryCheckRules.fitsArea(second.x() + 10, second.z(),
                        first.x(), first.z(), List.of(first, second)),
                "spacing is checked against every selected point");
        System.out.println("TerritoryCheckRulesTest passed");
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
