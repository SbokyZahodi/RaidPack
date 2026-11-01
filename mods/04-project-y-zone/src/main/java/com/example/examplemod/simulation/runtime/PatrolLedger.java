package com.example.examplemod.simulation.runtime;

import com.example.examplemod.simulation.api.SimulationTypes.Position;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Raid-wide record of which squad stands on which stop. Behaviors reach it through
 * their {@link BehaviorRegistry.Memory} and use it as a shared reservation book: a
 * stop leased by one squad is reported as busy to every other squad, so groups stop
 * stacking on the same authored point. Leases are short and expire on their own, so
 * a finished, killed or abandoned squad can never pin a stop forever.
 *
 * <p>The ledger is plain Java state owned by one {@link SimulationRuntime} and touched
 * only on the server thread, exactly like the rest of the simulation model.
 */
public final class PatrolLedger {
    private record Claim(String group, long until) {}
    private final Map<Position, Claim> claims = new HashMap<>();
    private final Map<Position, Long> visitedAt = new HashMap<>();
    private final Map<String, Map<Position, Long>> visitsByGroup = new HashMap<>();

    /**
     * Leases a stop to one squad from {@code tick} until {@code until}. Another squad's
     * still-running lease rejects the claim, which is how a patrol learns to walk on to
     * its next stop instead of stacking on a point a neighbour already occupies.
     */
    public boolean claim(String group, Position stop, long tick, long until) {
        require(group, stop);
        if (tick < 0) throw new IllegalArgumentException("Tick must not be negative");
        if (until < tick) throw new IllegalArgumentException("Lease must not end before it starts");
        Claim current = claims.get(stop);
        if (current != null && !current.group().equals(group) && current.until() > tick) return false;
        claims.put(stop, new Claim(group, until));
        return true;
    }

    /** Hand the stop back when the squad walks off; unused leases expire anyway. */
    public void release(String group, Position stop) {
        Claim current = claims.get(stop);
        if (current != null && current.group().equals(group)) claims.remove(stop);
    }

    public boolean busy(String group, Position stop, long tick) {
        Claim current = claims.get(stop);
        if (current == null) return false;
        if (current.until() <= tick) { claims.remove(stop); return false; }
        return !current.group().equals(group);
    }

    public void visited(String group, Position stop, long tick) {
        require(group, stop);
        if (tick < 0) throw new IllegalArgumentException("Tick must not be negative");
        visitedAt.merge(stop, tick, Math::max);
        visitsByGroup.computeIfAbsent(group, ignored -> new HashMap<>()).merge(stop, tick, Math::max);
    }

    /** Last time any squad served the stop; zero means never during this raid. */
    public long lastVisited(Position stop) {
        return visitedAt.getOrDefault(stop, 0L);
    }

    public long lastVisitedBy(String group, Position stop) {
        Map<Position, Long> own = visitsByGroup.get(group);
        return own == null ? 0L : own.getOrDefault(stop, 0L);
    }

    /** Number of stops the ledger currently knows about; a cheap sanity check for tests. */
    public int trackedPositions() {
        Set<Position> all = new HashSet<>(claims.keySet());
        all.addAll(visitedAt.keySet());
        return all.size();
    }

    private static void require(String group, Position stop) {
        Objects.requireNonNull(group, "group");
        if (group.isBlank()) throw new IllegalArgumentException("Group name required");
        Objects.requireNonNull(stop, "stop");
    }
}
