package com.example.examplemod.simulation.api;

import java.util.Optional;
import java.util.UUID;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Server-thread port. Staged NPCs must be inert until activate; remove must never produce loot. */
public interface NpcAdapter {
    Denial check(GroupView group, Position observer);
    UUID stage(Identity identity, String template, MemberView member, Position slot);
    /** Fail fast on a template the adapter cannot create; runs before the raid starts. */
    default void requireTemplate(String template) {}
    void activate(UUID entity);
    void remove(UUID entity);
    Optional<Snapshot> snapshot(UUID entity);
    void move(UUID entity, Position target);
    default boolean supportsVirtualization() { return false; }
    default boolean canVirtualize(UUID entity) { return false; }
    /** Standable terrain surface at the target's X/Z, or empty when the chunk is not loaded. */
    default Optional<Position> ground(Position target) { return Optional.empty(); }
    /** True when the position lies in ground the squad must never enter (safe/extraction zones). */
    default boolean restricted(Position target) { return false; }
    /**
     * Coarse walkability of the straight segment: liquids and cliff walls
     * block it. Unloaded chunks count as passable — the verdict may be
     * re-checked later once the terrain is known.
     */
    default boolean segmentPassable(Position from, Position to) { return true; }
}
