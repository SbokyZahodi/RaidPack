package com.example.examplemod.simulation.runtime;

import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/**
 * Where a virtual squad walks. Instead of orbiting its own two or three authored
 * anchors forever, every squad serves a patrol order ("наряд"): a tour over a stable
 * of stops that the profile loader has already stretched across the whole location.
 * The squad walks the tour out and back, rests at each stop, inspects the
 * surroundings and moves on; a completed circuit is redrawn from where the squad
 * stands, so its next round looks different. Squads share one {@link PatrolLedger}
 * through their memory, which keeps two of them from serving the same stop at the
 * same time.
 *
 * <p>Behaviors return intentions only: they cannot spawn NPCs, touch the world or
 * mutate the store. Everything here is Minecraft-free and unit-testable.
 */
public final class BehaviorRegistry {
    public static final double SURVEY_RADIUS = 14;
    private static final long SURVEY_LEG_TICKS = 240;
    private static final long DWELL_MIN_TICKS = 200;
    /** Authored long holds are shortened: a patrol of a whole location has to keep moving. */
    private static final long DWELL_MAX_TICKS = 1200;
    private static final int MAX_ROUTE_SKIPS = 2;
    private static final double TOLERANCE_ACTIVE = 3;
    private static final double TOLERANCE_VIRTUAL = .5;
    private static final double ARRIVAL_Y = 6;
    private static final int TRAVEL = 0;
    private static final int REST = 1;
    private static final int SURVEY = 2;

    public record Intent(Position target, int waypoint) {}

    /** Per-group mutable memory owned by the runtime; one instance per group. */
    public static final class Memory {
        private final Random random;
        private final PatrolLedger ledger;
        /** Stops whose straight route was judged impassable from the current position. */
        private final Set<Integer> blocked = new HashSet<>();
        private int[] order;
        private int cursor;
        private int direction = 1;
        private int passes;
        private int phase = TRAVEL;
        private int poiIndex = -1;
        private Position destination;
        private int surveyLeg;
        private int stopLegs;
        private long legUntil = Long.MAX_VALUE;
        private long restUntil;
        private double surveyAngle;
        private int routeSkips;
        private long stopsTaken;
        private double travelled;
        private Position lastPosition;
        private String claimOwner;
        private Position claimStop;

        public Memory() { this(new Random()); }
        public Memory(Random random) { this(random, new PatrolLedger()); }
        public Memory(Random random, PatrolLedger ledger) {
            this.random = Objects.requireNonNull(random, "random");
            this.ledger = Objects.requireNonNull(ledger, "ledger");
        }

        /** Marks a point of interest as unreachable by a straight route from the current position. */
        public void blockRoute(int poiIndex) { blocked.add(poiIndex); }
        public boolean isBlocked(int poiIndex) { return blocked.contains(poiIndex); }
        /** Arrival resets route memory: impassability is direction-dependent, not permanent. */
        public void clearBlockedRoutes() { blocked.clear(); }

        // Read-only diagnostics for tests and `/projecty simulation status`.
        public int stopIndex() { return poiIndex; }
        public int stopsVisited() { return (int) stopsTaken; }
        public double travelled() { return travelled; }
        public boolean resting() { return phase == REST; }
        public long restUntil() { return restUntil; }
        public int tourLength() { return order == null ? 0 : order.length; }
    }

    @FunctionalInterface public interface Behavior { Intent step(GroupView group, GroupSpec spec, Memory memory); }
    private final Map<String, Behavior> types = new LinkedHashMap<>();
    public BehaviorRegistry() {
        Behavior patrol = BehaviorRegistry::patrol;
        register("project_y:patrol", patrol);
        // Legacy id: every authored raid profile from before the patrol orders still names it.
        register("project_y:roam", patrol);
    }

    /**
     * Walks the squad's tour: travel, rest, a couple of nearby inspections, next stop.
     * A blocked or already occupied stop is skipped; the decision is re-taken on the
     * next tick, so a misjudged route only costs a step, never the whole raid.
     */
    private static Intent patrol(GroupView group, GroupSpec spec, Memory memory) {
        List<Position> stops = spec.pois();
        long tick = group.tick();
        if (memory.lastPosition != null) memory.travelled += memory.lastPosition.distance(group.position());
        memory.lastPosition = group.position();
        if (memory.order == null || memory.order.length != stops.size()) begin(memory, group, spec, stops);
        Position anchor = stops.get(memory.poiIndex);
        if (memory.phase == REST) {
            if (tick < memory.restUntil) return new Intent(anchor, memory.poiIndex);
            if (memory.surveyLeg < memory.stopLegs) {
                memory.phase = SURVEY;
                memory.destination = surveyPoint(anchor, memory);
                memory.legUntil = tick + SURVEY_LEG_TICKS;
                return new Intent(memory.destination, memory.poiIndex);
            }
            advance(memory, group, spec, stops, tick);
            return new Intent(memory.destination, memory.poiIndex);
        }
        if (memory.phase == SURVEY) {
            if (!arrived(group, memory.destination) && tick < memory.legUntil) {
                return new Intent(memory.destination, memory.poiIndex);
            }
            memory.surveyLeg++;
            if (memory.surveyLeg < memory.stopLegs) {
                memory.destination = surveyPoint(anchor, memory);
                memory.legUntil = tick + SURVEY_LEG_TICKS;
                return new Intent(memory.destination, memory.poiIndex);
            }
            advance(memory, group, spec, stops, tick);
            return new Intent(memory.destination, memory.poiIndex);
        }
        if (memory.isBlocked(memory.poiIndex) && memory.routeSkips <= MAX_ROUTE_SKIPS) {
            memory.routeSkips++;
            advance(memory, group, spec, stops, tick);
        } else if (memory.isBlocked(memory.poiIndex)) {
            // Every stop of this circuit was refused by terrain: redraw from where we stand
            // instead of retrying a straight line the runtime will reject again.
            memory.routeSkips = 0;
            memory.clearBlockedRoutes();
            advance(memory, group, spec, stops, tick);
        } else if (arrived(group, memory.destination)) {
            serveStop(memory, group, spec, stops, anchor, tick);
        } else if (tick >= memory.legUntil) {
            // Terrain never confirmed a block, the leg simply took too long: re-plan.
            memory.routeSkips = Math.min(memory.routeSkips + 1, MAX_ROUTE_SKIPS + 1);
            advance(memory, group, spec, stops, tick);
        }
        return new Intent(memory.destination, memory.poiIndex);
    }

    private static void begin(Memory memory, GroupView group, GroupSpec spec, List<Position> stops) {
        memory.order = tour(stops, nearest(stops, spec.spawn()), memory.random);
        memory.cursor = 0;
        memory.direction = 1;
        memory.passes = 0;
        memory.poiIndex = memory.order[0];
        memory.destination = stops.get(memory.poiIndex);
        memory.phase = TRAVEL;
        memory.surveyLeg = 0;
        memory.stopLegs = 0;
        memory.routeSkips = 0;
        memory.legUntil = group.tick() + travelBudget(group, spec, memory.destination);
        memory.surveyAngle = memory.random.nextDouble() * Math.PI * 2;
    }

    /** Called once the squad stands on its stop: lease it, then rest and look around. */
    private static void serveStop(Memory memory, GroupView group, GroupSpec spec, List<Position> stops,
                                  Position anchor, long tick) {
        memory.routeSkips = 0;
        memory.clearBlockedRoutes();
        memory.ledger.visited(group.name(), anchor, tick);
        long dwell = dwellTicks(spec, memory);
        if (memory.ledger.claim(group.name(), anchor, tick, tick + dwell)) {
            memory.claimOwner = group.name();
            memory.claimStop = anchor;
        } else {
            // The stop belongs to a neighbouring squad. Walk on: the next stop may be free,
            // and a lease always expires, so the squad is never stuck waiting forever.
            advance(memory, group, spec, stops, tick);
            return;
        }
        memory.stopsTaken++;
        memory.phase = REST;
        memory.restUntil = tick + dwell;
        memory.destination = anchor;
        memory.legUntil = Long.MAX_VALUE;
        memory.stopLegs = memory.order.length == 1
                ? 1 + memory.random.nextInt(2) : inspectLegs(memory.random);
        memory.surveyLeg = 0;
        memory.surveyAngle = memory.random.nextDouble() * Math.PI * 2;
    }

    /** Moves the squad one stop along its tour, reversing or redrawing the tour at the ends. */
    private static void advance(Memory memory, GroupView group, GroupSpec spec, List<Position> stops, long tick) {
        releaseClaim(memory);
        int next = memory.cursor + memory.direction;
        if (next < 0 || next >= memory.order.length) {
            memory.direction = -memory.direction;
            memory.passes++;
            next = memory.cursor + memory.direction;
            if (next < 0 || next >= memory.order.length) next = memory.cursor;
            if (memory.passes % 2 == 0) {
                // Fresh circuit starting at the stop farthest from here, so the squad
                // visibly sets off on a new round instead of resting on the same point.
                memory.order = tour(stops, farthest(stops, group.position()), memory.random);
                memory.cursor = 0;
                next = 0;
            }
        }
        memory.cursor = next;
        memory.poiIndex = memory.order[memory.cursor];
        memory.destination = stops.get(memory.poiIndex);
        memory.phase = TRAVEL;
        memory.surveyLeg = 0;
        memory.stopLegs = 0;
        memory.legUntil = tick + travelBudget(group, spec, memory.destination);
    }

    /**
     * A jittered nearest-neighbour circuit: each next stop is one of the closest unused
     * ones, so the walk stays plausible while every raid draws a slightly different order.
     */
    private static int[] tour(List<Position> stops, int start, Random random) {
        int count = stops.size();
        int[] order = new int[count];
        boolean[] used = new boolean[count];
        int current = start;
        for (int step = 0; step < count; step++) {
            order[step] = current;
            used[current] = true;
            int next = -1;
            double best = Double.MAX_VALUE;
            for (int candidate = 0; candidate < count; candidate++) {
                if (used[candidate]) continue;
                double score = stops.get(current).distance(stops.get(candidate)) * (.85 + random.nextDouble() * .3);
                if (score < best) { best = score; next = candidate; }
            }
            current = next;
        }
        return order;
    }

    private static int nearest(List<Position> stops, Position origin) {
        int best = 0;
        double distance = Double.MAX_VALUE;
        for (int i = 0; i < stops.size(); i++) {
            double candidate = stops.get(i).distance(origin);
            if (candidate < distance) { distance = candidate; best = i; }
        }
        return best;
    }

    private static int farthest(List<Position> stops, Position origin) {
        int best = 0;
        double distance = -1;
        for (int i = 0; i < stops.size(); i++) {
            double candidate = stops.get(i).distance(origin);
            if (candidate > distance) { distance = candidate; best = i; }
        }
        return best;
    }

    private static long dwellTicks(GroupSpec spec, Memory memory) {
        long base = Math.max(DWELL_MIN_TICKS, Math.min(DWELL_MAX_TICKS, spec.holdTicks()));
        return Math.max(DWELL_MIN_TICKS, Math.round(base * (.8 + memory.random.nextDouble() * .4)));
    }

    private static int inspectLegs(Random random) {
        int roll = random.nextInt(4);
        return roll < 2 ? 0 : roll == 2 ? 1 : 2;
    }

    private static Position surveyPoint(Position anchor, Memory memory) {
        double angle = memory.surveyAngle + memory.surveyLeg * 2.4;
        double radius = 6 + memory.random.nextDouble() * (SURVEY_RADIUS - 6);
        return new Position(anchor.x() + Math.cos(angle) * radius, anchor.y(),
                anchor.z() + Math.sin(angle) * radius);
    }

    /** Generous deadline for one leg; it only has to catch a squad that never arrives. */
    private static long travelBudget(GroupView group, GroupSpec spec, Position target) {
        double speed = Math.max(.02, spec.blocksPerTick());
        long expected = (long) (group.position().distance(target) / speed);
        return Math.max(600, expected * 2 + 600);
    }

    private static boolean arrived(GroupView group, Position destination) {
        if (destination == null) return false;
        double tolerance = group.presence() == Presence.ACTIVE ? TOLERANCE_ACTIVE : TOLERANCE_VIRTUAL;
        return Math.hypot(group.position().x() - destination.x(), group.position().z() - destination.z()) <= tolerance
                && Math.abs(group.position().y() - destination.y()) <= ARRIVAL_Y;
    }

    private static void releaseClaim(Memory memory) {
        if (memory.claimStop == null) return;
        memory.ledger.release(memory.claimOwner, memory.claimStop);
        memory.claimOwner = null;
        memory.claimStop = null;
    }

    public void register(String id, Behavior behavior) {
        if (id == null || behavior == null || types.putIfAbsent(id, behavior) != null) {
            throw new IllegalArgumentException("Invalid or duplicate behavior: " + id);
        }
    }
    public Behavior require(String id) {
        Behavior behavior = types.get(id);
        if (behavior == null) throw new IllegalArgumentException("Unknown behavior: " + id);
        return behavior;
    }
}
