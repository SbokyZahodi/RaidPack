package com.example.examplemod.simulation.api;

import java.util.Optional;
import java.util.UUID;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Server-thread port. Staged NPCs must be inert until activate; remove must never produce loot. */
public interface NpcAdapter {
    default MemberSeed seed(String template, Faction faction) { return new MemberSeed(20, 2, ""); }
    /** Conservative checks in loaded terrain; must not force chunk loading. */
    default boolean encounterPossible(Position first, Position second) { return segmentPassable(first, second); }
    default void combatNoise(String template, String payload, Position position) {}
    default GunfireCadence combatCadence(String template, String payload) { return GunfireCadence.automatic(600); }
    default boolean combatPaused() { return false; }
    /** Transfer without generating loot; the two returned payloads must conserve items. */
    default LootTransfer loot(String recipient, String body) { return new LootTransfer(recipient, body); }
    /** True only after the body and its existing loot have been inserted successfully. */
    default boolean materializeBody(BodyView body, Position observer) { return false; }
    default void engage(UUID first, UUID second) {}
    Denial check(GroupView group, Position observer);
    /** Details of the last failed check for this group, without triggering another terrain search. */
    default String denialDetail(GroupView group) { return ""; }
    UUID stage(Identity identity, String template, MemberView member, Position slot);
    /** Fail fast on a template the adapter cannot create; runs before the raid starts. */
    default void requireTemplate(String template) {}
    void activate(UUID entity);
    void remove(UUID entity);
    Optional<Snapshot> snapshot(UUID entity);
    void move(UUID entity, Position target);
    /**
     * Re-applies the walk gaze without touching navigation or path planning.
     * The runtime refreshes it every server tick: movement itself is scheduled
     * only every few ticks, and an unrefreshed look target expires inside the
     * vanilla look controller, which turns the head back to the body and reads
     * as a constant left-right twitch.
     */
    default void look(UUID entity, Position target) {}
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
