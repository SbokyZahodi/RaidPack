package com.example.examplemod.simulation;

import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.NpcAdapter;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import com.example.examplemod.simulation.runtime.BehaviorRegistry;
import com.example.examplemod.simulation.runtime.PatrolLedger;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/**
 * Standalone patrol checks. Deliberately does not load any Minecraft class: the
 * runtime is driven through a fake adapter and virtual ticks, so the whole tour
 * can be observed without a server.
 */
public final class PatrolOrdersTest {
    private static int checks;
    /** Far enough away that an unobserved squad is never materialized. */
    private static final Position FAR = new Position(5000, 64, 0);
    private static final double STEP = .2;
    private static final List<Position> SLOTS = List.of(new Position(0, 0, 0), new Position(2, 0, 2));
    private static final UUID GROUP_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final String PATROL = "project_y:patrol";
    private static final String ROAM = "project_y:roam";

    private static final class Fake implements NpcAdapter {
        final Map<UUID, Snapshot> entities = new LinkedHashMap<>();
        java.util.function.Predicate<Position> segmentOk = target -> true;
        java.util.function.Predicate<Position> restrictedGround = target -> false;
        @Override public Denial check(GroupView group, Position observer) { return Denial.NONE; }
        @Override public UUID stage(Identity identity, String template, MemberView member, Position slot) {
            UUID id = UUID.randomUUID();
            entities.put(id, new Snapshot(id, slot, member.health(), member.payload()));
            return id;
        }
        @Override public void activate(UUID id) {}
        @Override public void remove(UUID id) { entities.remove(id); }
        @Override public Optional<Snapshot> snapshot(UUID id) { return Optional.ofNullable(entities.get(id)); }
        @Override public void move(UUID id, Position target) {
            Snapshot snapshot = entities.get(id);
            if (snapshot != null) entities.put(id, new Snapshot(id, target, snapshot.health(), snapshot.payload()));
        }
        @Override public boolean segmentPassable(Position from, Position to) { return segmentOk.test(to); }
        @Override public boolean restricted(Position target) { return restrictedGround.test(target); }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static GroupSpec squad(String name, String behavior, Position spawn, List<Position> stops,
                                   long holdTicks, double blocksPerTick) {
        return new GroupSpec(name, "project_y_raid", behavior, blocksPerTick, holdTicks, spawn, SLOTS, stops);
    }

    private static SimulationRuntime runtime(long seed, Fake fake, GroupSpec... groups) {
        return new SimulationRuntime(new SimulationProfile(2, 16, 4, 192, 288, 0, List.of(groups)),
                fake, new BehaviorRegistry(), new Random(seed));
    }

    /** Square ring of eight authored stops around the origin. */
    private static List<Position> ring(double half, double y) {
        return List.of(new Position(-half, y, -half), new Position(half, y, -half),
                new Position(half, y, half), new Position(-half, y, half),
                new Position(0, y, -half), new Position(half, y, 0),
                new Position(0, y, half), new Position(-half, y, 0));
    }

    private static GroupView view(Position position, long tick) {
        return new GroupView(GROUP_ID, "squad", "project_y_raid", Presence.VIRTUAL, 1, PATROL, 0,
                position, List.of(), List.of(), Denial.NONE, tick, Faction.BANDIT);
    }

    /** One virtual movement step, mirroring the runtime's straight-line walk. */
    private static Position advance(Position from, Position target, double step) {
        return from.distance(target) <= step ? target : from.toward(target, step);
    }

    /** Every intention the runtime accepts must sit inside one authored stop's survey radius. */
    private static void assertAuthored(BehaviorRegistry.Intent intent, GroupSpec spec, String where) {
        check(intent != null, where + ": behaviour returned no intention");
        check(intent.target() != null, where + ": intention has no destination");
        check(intent.waypoint() >= 0 && intent.waypoint() < spec.pois().size(),
                where + ": waypoint outside the authored stops: " + intent.waypoint());
        Position anchor = spec.pois().get(intent.waypoint());
        check(intent.target().y() == anchor.y(), where + ": destination leaves the anchor height");
        check(anchor.distance(intent.target()) <= BehaviorRegistry.SURVEY_RADIUS + 1e-6,
                where + ": destination is " + anchor.distance(intent.target()) + " blocks from its anchor");
    }

    /** The authored stop a position stands on, or -1. */
    private static int stopAt(List<Position> stops, Position position, double tolerance) {
        for (int index = 0; index < stops.size(); index++) if (position.distance(stops.get(index)) <= tolerance) return index;
        return -1;
    }

    /** (1) A tour covers the authored location instead of parking at a single point. */
    private static void tourCoversLocation() {
        Fake fake = new Fake();
        List<Position> stops = ring(500, 64);
        Position spawn = new Position(0, 64, 0);
        SimulationRuntime sim = runtime(11, fake, squad("tour", PATROL, spawn, stops, 200, STEP));
        check(sim.prepare(FAR), "tour profile prepares");
        Set<Integer> visited = new LinkedHashSet<>();
        double away = 0;
        for (int tick = 0; tick < 20000; tick++) {
            sim.tick(FAR);
            Position at = sim.views().get(0).position();
            away = Math.max(away, at.distance(spawn));
            int stop = stopAt(stops, at, 4);
            if (stop >= 0) visited.add(stop);
        }
        check(sim.views().get(0).presence() == Presence.VIRTUAL, "an unobserved tour stays virtual");
        check(visited.size() >= 3, "tour visits at least three different stops: " + visited);
        check(away > 400, "tour leaves the spawn area, farthest " + (int) away + " blocks");
        check(sim.views().get(0).position().distance(spawn) <= 1024.0,
                "tour stays inside the authored location envelope");
    }

    /** (2) Arrival is a dwell, not a waypoint flip, and the route resumes afterwards. */
    private static void dwellWindowHoldsTheStop() {
        Fake fake = new Fake();
        List<Position> stops = List.of(new Position(0, 64, 0), new Position(0, 64, 400));
        SimulationRuntime sim = runtime(7, fake,
                squad("dwell", PATROL, new Position(0, 64, -80), stops, 600, STEP));
        check(sim.prepare(FAR), "dwell profile prepares");
        long arrival = -1;
        for (int tick = 0; tick < 1200 && arrival < 0; tick++) {
            sim.tick(FAR);
            if (sim.views().get(0).position().distance(stops.get(0)) <= 1) arrival = tick;
        }
        check(arrival >= 0, "patrol reaches its first stop");
        for (int tick = 0; tick < 200; tick++) {
            sim.tick(FAR);
            check(sim.views().get(0).position().distance(stops.get(0)) <= 2,
                    "dwell keeps the squad at the stop, moved "
                            + sim.views().get(0).position().distance(stops.get(0)) + " blocks");
        }
        double left = 0;
        for (int tick = 0; tick < 2500; tick++) {
            sim.tick(FAR);
            left = Math.max(left, sim.views().get(0).position().distance(stops.get(0)));
        }
        check(left > 5, "patrol resumes the route after the dwell, reached " + left + " blocks");

        // A tiny authored hold is clamped up to the two-hundred-tick floor instead of
        // leaving immediately, so short holds still read as a stop in game.
        Fake clampFake = new Fake();
        SimulationRuntime clamp = runtime(9, clampFake, squad("short", PATROL,
                new Position(0, 64, -40), List.of(new Position(0, 64, 0)), 40, STEP));
        check(clamp.prepare(FAR), "short-hold profile prepares");
        long shortArrival = -1;
        for (int tick = 0; tick < 500 && shortArrival < 0; tick++) {
            clamp.tick(FAR);
            if (clamp.views().get(0).position().distance(new Position(0, 64, 0)) <= 1) shortArrival = tick;
        }
        check(shortArrival >= 0, "short-hold patrol reaches its stop");
        for (int tick = 0; tick < 140; tick++) {
            clamp.tick(FAR);
            check(clamp.views().get(0).position().distance(new Position(0, 64, 0)) <= 2,
                    "authored hold below the floor still dwells at least the floor window");
        }
    }

    /** (3) A blocked edge to the nearest stop is skipped instead of pinning the squad. */
    private static void blockedEdgeSkips() {
        Fake fake = new Fake();
        Position nearest = new Position(60, 64, 0);
        List<Position> stops = List.of(nearest, new Position(-140, 64, 0), new Position(0, 64, 160));
        fake.segmentOk = target -> target.distance(nearest) > 14;
        SimulationRuntime sim = runtime(23, fake,
                squad("skip", PATROL, new Position(0, 64, 0), stops, 400, STEP));
        check(sim.prepare(FAR), "blocked-edge profile prepares");
        boolean switched = false;
        for (int tick = 0; tick < 600; tick++) {
            sim.tick(FAR);
            if (sim.views().get(0).waypoint() != 0) switched = true;
        }
        check(switched, "blocked nearest stop is skipped within six hundred ticks");
        check(sim.views().get(0).waypoint() != 0, "squad keeps a passable stop as its waypoint");
        Position at = sim.views().get(0).position();
        check(at.distance(new Position(0, 64, 0)) > 20,
                "squad walks away from the blocked edge, moved " + at.distance(new Position(0, 64, 0)));
        check(sim.views().get(0).denial() == Denial.NONE, "skip clears the blocked-route denial");
        for (int tick = 0; tick < 200; tick++) sim.tick(FAR);
        check(sim.views().get(0).position().distance(at) > 5, "squad keeps moving after skipping the edge");
    }

    /** (4) Two squads with identical anchors never occupy the same stop at the same time. */
    private static void squadsShareStops() {
        Fake fake = new Fake();
        List<Position> anchors = ring(300, 64);
        GroupSpec first = squad("first", PATROL, new Position(200, 64, 200), anchors, 400, STEP);
        GroupSpec second = squad("second", PATROL, new Position(-200, 64, -200), anchors, 400, STEP);
        SimulationRuntime sim = runtime(31, fake, first, second);
        check(sim.prepare(FAR), "two-squad profile prepares");
        Set<Integer> firstStops = new LinkedHashSet<>(), secondStops = new LinkedHashSet<>();
        Position lastFirst = sim.views().get(0).position(), lastSecond = sim.views().get(1).position();
        for (int tick = 0; tick < 5000; tick++) {
            sim.tick(FAR);
            List<GroupView> views = sim.views();
            Position firstAt = views.get(0).position(), secondAt = views.get(1).position();
            // "Standing" means the ledger let both squads serve the same stop; a squad
            // merely walking past a stop is not a collision.
            boolean firstResting = firstAt.distance(lastFirst) < .05;
            boolean secondResting = secondAt.distance(lastSecond) < .05;
            for (int stop = 0; stop < anchors.size(); stop++) {
                boolean takenFirst = firstAt.distance(anchors.get(stop)) <= 5;
                boolean takenSecond = secondAt.distance(anchors.get(stop)) <= 5;
                if (firstResting && secondResting) {
                    check(!(takenFirst && takenSecond),
                            "two squads never stand on the same stop " + stop + " on tick " + tick
                                    + " first=" + firstAt + " wp=" + views.get(0).waypoint()
                                    + " d=" + firstAt.distance(anchors.get(stop))
                                    + " second=" + secondAt + " wp=" + views.get(1).waypoint()
                                    + " d=" + secondAt.distance(anchors.get(stop)));
                }
                if (takenFirst) firstStops.add(stop);
                if (takenSecond) secondStops.add(stop);
            }
            lastFirst = firstAt;
            lastSecond = secondAt;
        }
        check(firstStops.size() >= 2, "first squad patrols several stops: " + firstStops);
        check(secondStops.size() >= 2, "second squad patrols several stops: " + secondStops);
    }

    /** (4b) The occupancy ledger behind the skip rule. */
    private static void ledgerTracksOccupancy() {
        PatrolLedger ledger = new PatrolLedger();
        Position stop = new Position(10, 64, 10), other = new Position(-10, 64, -10);
        check(ledger.trackedPositions() == 0, "a fresh ledger tracks no stops");
        check(ledger.claim("first", stop, 1000, 1200), "the first squad leases a stop");
        check(!ledger.claim("second", stop, 1100, 1400), "a running lease cannot be taken by another squad");
        check(ledger.busy("second", stop, 1100), "a running lease is visible to the other squad");
        check(!ledger.busy("first", stop, 1100), "a squad is never blocked by its own lease");
        check(!ledger.busy("second", stop, 1300), "a lease expires on its own");
        ledger.release("first", stop);
        check(!ledger.busy("second", stop, 1100), "release frees the stop immediately");
        check(ledger.claim("second", stop, 2000, 2200), "a released stop is claimable again");
        check(ledger.busy("first", stop, 2100), "the new lease is visible to the previous squad");
        check(ledger.claim("first", stop, 2400, 2500), "an expired lease can be reclaimed by another squad");
        ledger.visited("first", stop, 700);
        ledger.visited("second", other, 900);
        check(ledger.lastVisited(stop) == 700, "a visit is remembered for the stop");
        check(ledger.lastVisitedBy("first", stop) == 700, "a visit is remembered per squad");
        check(ledger.lastVisitedBy("second", stop) == 0, "visit history is kept per squad");
        check(ledger.trackedPositions() == 2, "the ledger tracks each stop exactly once");
    }

    /** (5) A single authored stop keeps the squad in its own neighbourhood. */
    private static void singleAnchorStaysLocal() {
        Fake fake = new Fake();
        Position only = new Position(0, 64, 120);
        SimulationRuntime sim = runtime(43, fake,
                squad("solo", PATROL, new Position(0, 64, 0), List.of(only), 400, STEP));
        check(sim.prepare(FAR), "single-stop profile prepares");
        double farthest = 0, closest = Double.MAX_VALUE;
        for (int tick = 0; tick < 6000; tick++) {
            sim.tick(FAR);
            double distance = sim.views().get(0).position().distance(only);
            farthest = Math.max(farthest, distance);
            closest = Math.min(closest, distance);
            if (closest < 1) {
                // Only the served neighbourhood has to stay bounded; the approach walk
                // starts one hundred and twenty blocks out by construction.
                check(distance <= BehaviorRegistry.SURVEY_RADIUS + 1e-3,
                        "single-stop patrol never leaves its territory, went " + distance + " blocks");
            }
        }
        check(closest < 1, "single-stop patrol reaches its stop");
        check(farthest > 5, "single-stop patrol still inspects nearby ground");
    }

    /** (6) Intentions stay authored on every step, and the roam id is the same implementation. */
    private static void intentsStayAuthored() {
        BehaviorRegistry registry = new BehaviorRegistry();
        BehaviorRegistry.Behavior patrol = registry.require(PATROL);
        BehaviorRegistry.Behavior roam = registry.require(ROAM);
        List<Position> anchors = ring(120, 64);
        GroupSpec spec = squad("authored", PATROL, new Position(0, 64, 0), anchors, 40, STEP);
        BehaviorRegistry.Memory memory = new BehaviorRegistry.Memory(new Random(101), new PatrolLedger());
        Position position = spec.spawn();
        for (long tick = 0; tick < 8000; tick++) {
            BehaviorRegistry.Intent intent = patrol.step(view(position, tick), spec, memory);
            assertAuthored(intent, spec, "patrol step " + tick);
            position = advance(position, intent.target(), STEP);
        }
        // The legacy id must remain a plain alias, not a second implementation.
        BehaviorRegistry.Memory patrolMemory = new BehaviorRegistry.Memory(new Random(101), new PatrolLedger());
        BehaviorRegistry.Memory roamMemory = new BehaviorRegistry.Memory(new Random(101), new PatrolLedger());
        Position patrolPosition = spec.spawn(), roamPosition = spec.spawn();
        for (long tick = 0; tick < 600; tick++) {
            BehaviorRegistry.Intent expected = patrol.step(view(patrolPosition, tick), spec, patrolMemory);
            BehaviorRegistry.Intent actual = roam.step(view(roamPosition, tick), spec, roamMemory);
            check(expected.waypoint() == actual.waypoint() && expected.target().equals(actual.target()),
                    "project_y:roam is an alias of project_y:patrol on tick " + tick);
            patrolPosition = advance(patrolPosition, expected.target(), STEP);
            roamPosition = advance(roamPosition, actual.target(), STEP);
        }
    }

    public static void main(String[] args) {
        tourCoversLocation();
        dwellWindowHoldsTheStop();
        blockedEdgeSkips();
        ledgerTracksOccupancy();
        singleAnchorStaysLocal();
        intentsStayAuthored();
        squadsShareStops();
        System.out.println("Patrol orders: " + checks + " checks passed (no Minecraft started).");
    }
}
