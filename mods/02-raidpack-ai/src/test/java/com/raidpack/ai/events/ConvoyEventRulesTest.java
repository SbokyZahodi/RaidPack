package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

/** Standalone checks of the convoy route, movement and radio wording. No game. */
public final class ConvoyEventRulesTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void close(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 1e-6, message + " (expected " + expected + ", got " + actual + ")");
    }

    public static void main(String[] args) {
        ConvoyEventRules.Box box = new ConvoyEventRules.Box(0, 1000, 0, 600);
        List<ConvoyEventRules.Spot> players = List.of(new ConvoyEventRules.Spot(500, 300));
        for (int seed = 0; seed < 64; seed++) {
            ConvoyEventRules.Route route = ConvoyEventRules.route(box, new Random(seed), players);
            check(route != null, "a wide raid box always yields a route");
            check(route.from().opposite() == route.to(), "the squad crosses to the opposite edge");
            check(route.from().adjective().equals(route.startAdjective()), "start wording follows the departure edge");
            check(route.to().direction().equals(route.targetDirection()), "target wording follows the destination edge");
            check(route.start().distance(new ConvoyEventRules.Point(500, 300))
                            >= ConvoyEventRules.START_PLAYER_DISTANCE,
                    "the start stays clear of every player");
            for (ConvoyEventRules.Point point : route.points())
                check(box.contains(point.x(), point.z()), "every waypoint stays inside the boundary");
            switch (route.from()) {
                case NORTH -> {
                    close(route.start().z(), box.minZ() + ConvoyEventRules.EDGE_INSET, "north start inset");
                    close(route.end().z(), box.maxZ() - ConvoyEventRules.EDGE_INSET, "south end inset");
                }
                case SOUTH -> {
                    close(route.start().z(), box.maxZ() - ConvoyEventRules.EDGE_INSET, "south start inset");
                    close(route.end().z(), box.minZ() + ConvoyEventRules.EDGE_INSET, "north end inset");
                }
                case WEST -> {
                    close(route.start().x(), box.minX() + ConvoyEventRules.EDGE_INSET, "west start inset");
                    close(route.end().x(), box.maxX() - ConvoyEventRules.EDGE_INSET, "east end inset");
                }
                case EAST -> {
                    close(route.start().x(), box.maxX() - ConvoyEventRules.EDGE_INSET, "east start inset");
                    close(route.end().x(), box.minX() + ConvoyEventRules.EDGE_INSET, "west end inset");
                }
            }
            for (int i = 1; i < route.points().size() - 1; i++)
                check(route.points().get(i - 1).distance(route.points().get(i))
                                > ConvoyEventRules.POINT_SPACING - ConvoyEventRules.SIDE_JITTER - 1,
                        "intermediate waypoints keep roughly the intended spacing");
            check(route.rests().size() >= ConvoyEventRules.REST_MIN_STOPS
                            && route.rests().size() <= ConvoyEventRules.REST_MAX_STOPS,
                    "two or three rest stops are scheduled");
            for (int rest : route.rests().values())
                check(rest >= ConvoyEventRules.REST_MIN_TICKS && rest <= ConvoyEventRules.REST_MAX_TICKS,
                        "rest stops last fifteen to twenty-five seconds");
        }

        check(ConvoyEventRules.route(new ConvoyEventRules.Box(0, 100, 0, 100), new Random(1),
                List.of(new ConvoyEventRules.Spot(50, 50))) == null,
                "no route starts inside the player clearance");
        check(ConvoyEventRules.route(new ConvoyEventRules.Box(0, 60, 0, 600), new Random(1), List.of()) == null,
                "too narrow a boundary yields no route");

        var straight = new ConvoyEventRules.Route(
                List.of(new ConvoyEventRules.Point(0, 0), new ConvoyEventRules.Point(48, 0),
                        new ConvoyEventRules.Point(100, 0)),
                ConvoyEventRules.Side.WEST, ConvoyEventRules.Side.EAST, Map.of());
        var march = new ConvoyEventRules.March(straight);
        march.advance(20);
        close(march.x(), 1.8, "one second moves the column at 1.8 blocks per second");
        close(march.z(), 0, "virtual movement follows the first leg");
        check(!march.resting() && !march.arrived(), "the squad is still walking");
        march.advance(20, true);
        close(march.x(), 1.8, "a blowout pauses virtual movement");
        check(march.targetIndex() == 1, "a blowout does not consume waypoints");

        var restRoute = new ConvoyEventRules.Route(
                List.of(new ConvoyEventRules.Point(0, 0), new ConvoyEventRules.Point(10, 0),
                        new ConvoyEventRules.Point(20, 0)),
                ConvoyEventRules.Side.WEST, ConvoyEventRules.Side.EAST, Map.of(1, 300));
        var resting = new ConvoyEventRules.March(restRoute);
        resting.advance(200);
        close(resting.x(), 10, "the column stops on the rest waypoint");
        check(resting.resting(), "the rest timer starts after reaching the waypoint");
        resting.advance(20);
        close(resting.x(), 10, "no movement during a rest");
        resting.advance(1000);
        check(resting.arrived(), "the column reaches the far edge after resting");

        var end = new ConvoyEventRules.Route(
                List.of(new ConvoyEventRules.Point(0, 0), new ConvoyEventRules.Point(10, 0)),
                ConvoyEventRules.Side.WEST, ConvoyEventRules.Side.EAST, Map.of());
        var arriving = new ConvoyEventRules.March(end);
        arriving.advance(200);
        check(arriving.arrived() && arriving.x() == 10, "arrival is detected at the final point");

        var skipping = new ConvoyEventRules.March(new ConvoyEventRules.Route(
                List.of(new ConvoyEventRules.Point(0, 0), new ConvoyEventRules.Point(48, 0),
                        new ConvoyEventRules.Point(96, 0)),
                ConvoyEventRules.Side.WEST, ConvoyEventRules.Side.EAST, Map.of()));
        check(skipping.targetIndex() == 1, "the first leg is the active waypoint");
        skipping.skip();
        check(skipping.targetIndex() == 2 && skipping.targetPoint().x() == 96,
                "a stuck carrier skips to the next waypoint");

        var followed = new ConvoyEventRules.March(straight);
        followed.follow(47, 0, 20);
        check(followed.targetIndex() == 2, "a living carrier advances the waypoint on arrival");
        followed.follow(90, 0, 20);
        check(followed.x() == 90, "the virtual position mirrors the carrier on every tick");

        check(ConvoyEventRules.SQUAD_SIZE == 5 && ConvoyEventRules.carrierRank() == SquadRank.VETERAN,
                "the carrier is a veteran in a five-man squad");
        check(ConvoyEventRules.escortRanks(1).equals(List.of(SquadRank.SKILLED, SquadRank.SKILLED,
                        SquadRank.VETERAN, SquadRank.VETERAN)),
                "tier one escort keeps two experienced and two veterans");
        check(ConvoyEventRules.escortRanks(2).equals(List.of(SquadRank.VETERAN, SquadRank.VETERAN,
                        SquadRank.VETERAN, SquadRank.MASTER)),
                "tier two escort keeps two veterans and adds a master");

        check(ConvoyEventRules.startRadio(ConvoyEventRules.Side.WEST, ConvoyEventRules.Side.EAST).equals(
                        "Сталкер, у западной кромки прошла пятёрка наёмников. "
                                + "Один тащит контейнер — такой груз просто так не носят. Держат курс на восток."),
                "start radio uses the departure edge and the target direction");
        check(ConvoyEventRules.lostRadio(ConvoyEventRules.Side.SOUTH).equals(
                        "Всё, дошли наёмники до южной кромки. Ушли с контейнером."),
                "loss radio names the reached edge");
        check(ConvoyEventRules.Side.NORTH.opposite() == ConvoyEventRules.Side.SOUTH
                        && ConvoyEventRules.Side.EAST.opposite() == ConvoyEventRules.Side.WEST,
                "edge pairs are opposite");

        // Safe zone avoidance on real Agroprom coordinates (raid_boundary + safe_zone + margin).
        ConvoyEventRules.Box agroprom = new ConvoyEventRules.Box(-5637, -4727, 2036, 2873);
        double margin = ConvoyEventRules.SAFE_ZONE_MARGIN;
        Predicate<ConvoyEventRules.Point> agropromSafe = p ->
                p.x() >= -5419 - margin && p.x() <= -5303 + 1 + margin
                        && p.z() >= 2653 - margin && p.z() <= 2768 + 1 + margin;
        for (int seed = 0; seed < 200; seed++) {
            ConvoyEventRules.Route route = ConvoyEventRules.route(agroprom, new Random(seed), List.of(), agropromSafe);
            check(route != null, "agroprom always yields a route avoiding the safe zone (seed " + seed + ")");
            check(ConvoyEventRules.routeClear(route.points(), agropromSafe),
                    "every route waypoint and segment stays clear of the safe zone buffer");
            var safeMarch = new ConvoyEventRules.March(route);
            for (int step = 0; step < 600 && !safeMarch.arrived(); step++) {
                check(!agropromSafe.test(new ConvoyEventRules.Point(safeMarch.x(), safeMarch.z())),
                        "virtual march never enters the safe zone");
                safeMarch.advance(20);
            }
        }

        // Segment clearance detects a narrow forbidden strip strictly between two waypoints.
        check(!ConvoyEventRules.segmentClear(
                        new ConvoyEventRules.Point(0, 0), new ConvoyEventRules.Point(48, 0),
                        p -> p.x() >= 20 && p.x() <= 28 && Math.abs(p.z()) <= 5),
                "segmentClear catches a blocked zone lying strictly between waypoints");

        // Diagonal fallback succeeds when every straight corridor across an axis is blocked.
        ConvoyEventRules.Box diagBox = new ConvoyEventRules.Box(0, 400, 0, 400);
        Predicate<ConvoyEventRules.Point> staggeredBlocks = p ->
                (p.x() <= 210 && p.z() <= 170)
                        || (p.x() >= 190 && p.z() >= 230)
                        || (p.x() >= 190 && p.z() <= 210 && p.x() <= 210 && p.z() >= 190);
        check(ConvoyEventRules.route(box, new Random(7), List.of(), p -> true) == null,
                "a fully blocked raid box yields no route");
        ConvoyEventRules.Route diagRoute = ConvoyEventRules.route(diagBox, new Random(42), List.of(), staggeredBlocks);
        check(diagRoute != null && ConvoyEventRules.routeClear(diagRoute.points(), staggeredBlocks),
                "route still succeeds and stays clear around staggered blockers");

        System.out.println("Convoy event rules: " + checks + " checks passed (no game started).");
    }
}
