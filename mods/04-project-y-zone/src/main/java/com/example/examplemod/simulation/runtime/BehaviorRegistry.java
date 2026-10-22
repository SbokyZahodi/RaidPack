package com.example.examplemod.simulation.runtime;

import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Behaviors return intentions; they cannot spawn NPCs or mutate the store. */
public final class BehaviorRegistry {
    public static final double SURVEY_RADIUS = 14;
    public record Intent(Position target, int waypoint) {}
    /** Per-group mutable memory owned by the runtime; one instance per group. */
    public static final class Memory {
        private int poiIndex = -1;
        private Position destination;
        private int surveyLeg;
        private long legUntil;
        private double surveyAngle;
        /** Points of interest whose straight route was judged impassable. */
        private final Set<Integer> blocked = new HashSet<>();
        private final Random random;
        public Memory() { this(new Random()); }
        public Memory(Random random) { this.random = Objects.requireNonNull(random); }
        /** Marks a point of interest as unreachable by a straight route from the current position. */
        public void blockRoute(int poiIndex) { blocked.add(poiIndex); }
        public boolean isBlocked(int poiIndex) { return blocked.contains(poiIndex); }
        /** Arrival resets route memory: impassability is direction-dependent, not permanent. */
        public void clearBlockedRoutes() { blocked.clear(); }
    }
    @FunctionalInterface public interface Behavior { Intent step(GroupView group, GroupSpec spec, Memory memory); }
    private final Map<String, Behavior> types = new LinkedHashMap<>();
    public BehaviorRegistry() {
        register("project_y:roam", BehaviorRegistry::roam);
    }
    /** Visit an anchor, inspect four nearby places, then continue to another anchor. */
    private static Intent roam(GroupView group, GroupSpec spec, Memory memory) {
        boolean currentBlocked = memory.poiIndex >= 0 && memory.isBlocked(memory.poiIndex);
        if (memory.destination == null || currentBlocked) {
            memory.poiIndex = spec.pois().size() == 1 ? 0
                    : nextIndex(memory.random, spec.pois().size(), memory.poiIndex, memory);
            memory.destination = spec.pois().get(memory.poiIndex);
            memory.surveyLeg = 0;
            memory.legUntil = Long.MAX_VALUE;
            memory.surveyAngle = memory.random.nextDouble() * Math.PI * 2;
        }
        Position target = memory.destination;
        double tolerance = group.presence() == Presence.ACTIVE ? 3 : .5;
        boolean arrived = Math.hypot(group.position().x() - target.x(), group.position().z() - target.z()) <= tolerance
                && Math.abs(group.position().y() - target.y()) <= 6;
        if (arrived || group.tick() >= memory.legUntil) {
            if (arrived) memory.clearBlockedRoutes();
            if (++memory.surveyLeg <= 4) {
                Position anchor = spec.pois().get(memory.poiIndex);
                double angle = memory.surveyAngle + memory.surveyLeg * 2.4;
                double radius = 6 + memory.random.nextDouble() * (SURVEY_RADIUS - 6);
                memory.destination = new Position(anchor.x() + Math.cos(angle) * radius, anchor.y(),
                        anchor.z() + Math.sin(angle) * radius);
                memory.legUntil = group.tick() + 240;
            } else {
                // Single-anchor groups keep exploring their own territory too.
                memory.poiIndex = spec.pois().size() == 1 ? 0
                        : nextIndex(memory.random, spec.pois().size(), memory.poiIndex, memory);
                memory.destination = spec.pois().get(memory.poiIndex);
                memory.surveyLeg = 0;
                memory.legUntil = Long.MAX_VALUE;
                memory.surveyAngle = memory.random.nextDouble() * Math.PI * 2;
            }
        }
        return new Intent(memory.destination, memory.poiIndex);
    }
    private static int nextIndex(Random random, int count, int current, Memory memory) {
        Set<Integer> passable = new HashSet<>();
        for (int i = 0; i < count; i++) if (i != current && !memory.isBlocked(i)) passable.add(i);
        if (passable.isEmpty()) for (int i = 0; i < count; i++) if (i != current) passable.add(i);
        if (passable.isEmpty()) return current;
        int pick = random.nextInt(passable.size());
        return new ArrayList<>(passable).get(pick);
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
