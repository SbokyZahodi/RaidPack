package com.example.examplemod.simulation.api;

import java.util.List;
import java.util.UUID;

/** Immutable boundary values. No Minecraft objects may be retained by the simulation model. */
public final class SimulationTypes {
    private SimulationTypes() {}

    public record Position(double x, double y, double z) {
        public Position {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Non-finite position");
            }
        }
        public double distance(Position other) {
            return Math.sqrt(Math.pow(x - other.x, 2) + Math.pow(y - other.y, 2) + Math.pow(z - other.z, 2));
        }
        public Position toward(Position other, double distance) {
            if (!Double.isFinite(distance) || distance < 0) throw new IllegalArgumentException("Invalid travel distance");
            double length = distance(other);
            double t = length == 0 ? 1 : Math.min(1, distance / length);
            return new Position(x + (other.x - x) * t, y + (other.y - y) * t, z + (other.z - z) * t);
        }
    }
    public enum Presence { VIRTUAL, MATERIALIZING, ACTIVE, DEMATERIALIZING, FINISHED }
    public enum Denial { NONE, TOO_CLOSE, VISIBLE, RECENTLY_OBSERVED, CHUNKS_NOT_READY,
        NO_VALID_SLOTS, BUDGET_EXHAUSTED, ADAPTER_ERROR, UNSUPPORTED, CONTACT, STALE_OPERATION, RESTRICTED,
        ROUTE_BLOCKED }
    public record Identity(UUID session, UUID group, UUID member, int generation) {}
    public record MemberView(UUID id, boolean alive, float health, Position position, String payload) {}
    public record MemberSeed(float health, float power, float protection, String payload) {
        public MemberSeed(float health, float power, String payload) { this(health, power, 1, payload); }
        public MemberSeed {
            if (!Float.isFinite(health) || health <= 0 || !Float.isFinite(power) || power <= 0
                    || !Float.isFinite(protection) || protection < 1 || payload == null)
                throw new IllegalArgumentException("Invalid member seed");
        }
    }
    public record BodyView(UUID id, String template, Faction faction, Position position, String payload, long deathTick) {}
    public record LootTransfer(String recipient, String remainder) {}
    public record EncounterView(UUID first, UUID second, long startedTick, String phase) {}
    public record GroupView(UUID id, String name, String template, Presence presence, int generation,
                            String behavior, int waypoint, Position position, List<MemberView> members,
                            List<Position> slots, Denial denial, long tick, Faction faction, String denialDetail) {
        public GroupView { members = List.copyOf(members); slots = List.copyOf(slots); }
        public GroupView(UUID id, String name, String template, Presence presence, int generation,
                         String behavior, int waypoint, Position position, List<MemberView> members,
                         List<Position> slots, Denial denial, long tick, Faction faction) {
            this(id, name, template, presence, generation, behavior, waypoint, position,
                    members, slots, denial, tick, faction, "");
        }
        public long living() { return members.stream().filter(MemberView::alive).count(); }
    }
    public record Snapshot(UUID entity, Position position, float health, String payload) {
        public Snapshot {
            if (entity == null || position == null || !Float.isFinite(health) || health <= 0 || payload == null) {
                throw new IllegalArgumentException("Invalid living NPC snapshot");
            }
        }
    }
}
