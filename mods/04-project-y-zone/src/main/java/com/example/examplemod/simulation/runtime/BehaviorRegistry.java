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
    public record Intent(Position target, int waypoint) {}
    /** Per-group mutable memory owned by the runtime; one instance per group. */
    public static final class Memory {
        private int poiIndex = -1;
        private long holdUntil = -1;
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
    /** Pick a point of interest, travel there, hold for the authored time, then pick a new one. */
    private static Intent roam(GroupView group, GroupSpec spec, Memory memory) {
        boolean currentBlocked = memory.poiIndex >= 0 && memory.isBlocked(memory.poiIndex);
        Position target = memory.poiIndex >= 0 ? spec.pois().get(memory.poiIndex) : null;
        double tolerance = group.presence() == Presence.ACTIVE ? 2 : 0.5;
        if (target != null && !currentBlocked && group.position().distance(target) <= tolerance && memory.holdUntil < 0) {
            memory.holdUntil = group.tick() + spec.holdTicks();
            memory.clearBlockedRoutes();
        }
        if (target == null || currentBlocked || (memory.holdUntil >= 0 && group.tick() >= memory.holdUntil)) {
            memory.poiIndex = spec.pois().size() == 1 ? 0
                    : nextIndex(memory.random, spec.pois().size(), memory.poiIndex, memory);
            memory.holdUntil = -1;
            target = spec.pois().get(memory.poiIndex);
        }
        return new Intent(target, memory.poiIndex);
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
