package com.example.examplemod.simulation.runtime;

import com.example.examplemod.simulation.api.NpcAdapter;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Single writer, bounded round-robin scheduler. All public mutation runs on the server thread. */
public final class SimulationRuntime {
    public record Binding(Identity identity, UUID entity) {}
    private static final class Member {
        final UUID id = UUID.randomUUID();
        boolean alive = true;
        float health = 20;
        Position position;
        String payload = "";
        UUID entity;
        Member(Position position) { this.position = position; }
        MemberView view() { return new MemberView(id, alive, health, position, payload); }
    }
    private static final class Group {
        final UUID id = UUID.randomUUID();
        final GroupSpec spec;
        final BehaviorRegistry.Memory memory = new BehaviorRegistry.Memory();
        final List<Member> members = new ArrayList<>();
        Presence presence = Presence.VIRTUAL;
        Denial denial = Denial.NONE;
        Position position;
        int generation, waypoint;
        /** Cached walkability verdict of the current route, keyed by its waypoint. */
        int checkedWaypoint = -1;
        boolean routeBlocked;
        long routeCheckedAt;
        long lastTick, nextAttempt, quietSince = -1;
        Group(GroupSpec spec) {
            this.spec = spec; position = spec.spawn();
            spec.slots().forEach(slot -> members.add(new Member(shift(spec.spawn(), slot))));
        }
        GroupView view() {
            List<Position> slots = spec.slots().stream().map(slot -> shift(position, slot)).toList();
            return new GroupView(id, spec.name(), spec.template(), presence, generation, spec.behavior(),
                    waypoint, position, members.stream().map(Member::view).toList(), slots, denial, lastTick);
        }
    }
    private static Position shift(Position base, Position offset) {
        return new Position(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z());
    }
    private final UUID session = UUID.randomUUID();
    private final SimulationProfile profile;
    private final NpcAdapter adapter;
    private final BehaviorRegistry behaviors;
    private final List<Group> groups = new ArrayList<>();
    private int cursor;
    private long tick;
    private boolean finished;
    private long failures;
    private String lastError = "";

    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors) {
        this.profile = Objects.requireNonNull(profile); this.adapter = Objects.requireNonNull(adapter);
        this.behaviors = Objects.requireNonNull(behaviors);
        for (GroupSpec spec : profile.groups()) {
            behaviors.require(spec.behavior());
            adapter.requireTemplate(spec.template());
            groups.add(new Group(spec));
        }
    }
    public UUID session() { return session; }
    public long tickCount() { return tick; }
    public boolean finished() { return finished; }
    public long failures() { return failures; }
    public String lastError() { return lastError; }
    public List<GroupView> views() { return groups.stream().map(Group::view).toList(); }
    public List<Binding> bindings() {
        List<Binding> result = new ArrayList<>();
        for (Group group : groups) for (Member member : group.members) if (member.entity != null) {
            result.add(new Binding(new Identity(session, group.id, member.id, group.generation), member.entity));
        }
        return List.copyOf(result);
    }

    /** Must complete before teleporting the player: validates authored spawn distances. */
    public boolean prepare(Position entry) {
        for (Group group : groups) if (group.position.distance(entry) < profile.spawnMinDistance()) {
            finish(); return false;
        }
        return true;
    }

    public void tick(Position observer) {
        if (finished) return;
        tick++;
        for (int count = 0; count < Math.min(profile.maxGroupsPerTick(), groups.size()); count++) {
            Group group = groups.get(cursor++ % groups.size());
            if (cursor == Integer.MAX_VALUE) cursor = 0;
            update(group, observer);
        }
    }
    private void update(Group group, Position observer) {
        long elapsed = Math.min(100, tick - group.lastTick);
        group.lastTick = tick;
        if (group.presence == Presence.FINISHED) return;
        if (group.members.stream().noneMatch(member -> member.alive)) { group.presence = Presence.FINISHED; return; }
        if (group.presence == Presence.ACTIVE) {
            boolean complete = capture(group);
            if (!complete) { group.denial = Denial.CHUNKS_NOT_READY; return; }
            var intent = route(group);
            if (intent == null) { group.denial = Denial.ROUTE_BLOCKED; return; }
            group.denial = Denial.NONE;
            group.waypoint = intent.waypoint();
            for (int i = 0; i < group.members.size(); i++) {
                Member member = group.members.get(i);
                Position offset = group.spec.slots().get(i);
                if (member.alive && member.entity != null) adapter.move(member.entity, new Position(
                        intent.target().x() + offset.x(), intent.target().y() + offset.y(),
                        intent.target().z() + offset.z()));
            }
            if (group.position.distance(observer) > profile.releaseRadius() && adapter.supportsVirtualization()) {
                boolean safe = group.members.stream().filter(m -> m.alive).allMatch(m -> adapter.canVirtualize(m.entity));
                if (safe) {
                    if (group.quietSince < 0) group.quietSince = tick;
                    if (tick - group.quietSince >= 600) dematerialize(group);
                } else group.quietSince = -1;
            } else group.quietSince = -1;
            return;
        }
        if (group.presence != Presence.VIRTUAL) return;
        var intent = route(group);
        if (intent == null) { group.denial = Denial.ROUTE_BLOCKED; return; }
        group.denial = Denial.NONE;
        Position proposed = grounded(group.position.toward(intent.target(), group.spec.blocksPerTick() * elapsed));
        double reach = profile.activationRadius() + group.position.distance(proposed);
        if (group.position.distance(observer) <= reach) {
            if (tick >= group.nextAttempt) {
                group.position = grounded(group.position);
                materialize(group, observer);
            }
            return; // Wait here on denial; never walk invisibly into the observation area.
        }
        if (adapter.restricted(proposed)) {
            // Protected ground ahead (safe/extraction): activate on approach, otherwise
            // report the hold and hand the waypoint back so the group re-plans its route
            // instead of pinning at the boundary forever with an empty denial.
            group.denial = Denial.RESTRICTED;
            group.memory.blockRoute(intent.waypoint());
            return;
        }
        group.waypoint = intent.waypoint();
        group.position = proposed;
    }
    /**
     * Behavior intent with a coarse straight-route check. An impassable route
     * is handed back to the behavior once for a re-plan and the group holds
     * until a walkable waypoint is found; blocked verdicts are re-checked
     * periodically because unloaded terrain counts as passable.
     */
    private BehaviorRegistry.Intent route(Group group) {
        BehaviorRegistry.Behavior behavior = behaviors.require(group.spec.behavior());
        BehaviorRegistry.Intent intent = behavior.step(group.view(), group.spec, group.memory);
        validateIntent(group, intent);
        if (group.checkedWaypoint != intent.waypoint()) {
            group.checkedWaypoint = intent.waypoint();
            group.routeCheckedAt = tick;
            group.routeBlocked = !adapter.segmentPassable(group.position, intent.target());
        } else if (group.routeBlocked && tick - group.routeCheckedAt >= 200) {
            group.routeCheckedAt = tick;
            group.routeBlocked = !adapter.segmentPassable(group.position, intent.target());
        }
        if (!group.routeBlocked) return intent;
        group.memory.blockRoute(intent.waypoint());
        return null;
    }
    /** Virtual walking is 2D: without terrain snapping the anchor ends up buried or floating. */
    private Position grounded(Position proposed) {
        return adapter.ground(proposed)
                .map(ground -> new Position(proposed.x(), ground.y(), proposed.z()))
                .orElse(proposed);
    }
    private void validateIntent(Group group, BehaviorRegistry.Intent intent) {
        if (intent == null || intent.waypoint() < 0 || intent.waypoint() >= group.spec.pois().size()
                || !group.spec.pois().get(intent.waypoint()).equals(intent.target())) {
            throw new IllegalArgumentException("Behavior returned an unauthored destination: " + group.spec.name());
        }
    }
    private boolean materialize(Group group, Position observer) {
        if (finished || group.presence != Presence.VIRTUAL) return false;
        if (bindings().size() + group.view().living() > profile.maxActive()) {
            group.denial = Denial.BUDGET_EXHAUSTED; return false;
        }
        group.nextAttempt = tick + 100;
        Denial check;
        try { check = adapter.check(group.view(), observer); }
        catch (RuntimeException error) {
            failures++; lastError = error.toString(); group.denial = Denial.ADAPTER_ERROR; return false;
        }
        if (check != Denial.NONE) { group.denial = check; return false; }
        group.presence = Presence.MATERIALIZING;
        group.generation++;
        List<UUID> staged = new ArrayList<>();
        try {
            GroupView view = group.view();
            for (int i = 0; i < group.members.size(); i++) {
                Member member = group.members.get(i);
                if (!member.alive) continue;
                UUID entity = Objects.requireNonNull(adapter.stage(
                        new Identity(session, group.id, member.id, group.generation), group.spec.template(),
                        member.view(), view.slots().get(i)), "Adapter returned no entity");
                if (bindings().stream().anyMatch(binding -> binding.entity().equals(entity))) {
                    throw new IllegalStateException("Adapter returned a duplicate entity UUID");
                }
                staged.add(entity); member.entity = entity;
            }
            if (finished || group.presence != Presence.MATERIALIZING) throw new IllegalStateException("Cancelled creation");
            group.presence = Presence.ACTIVE;
            for (UUID entity : staged) adapter.activate(entity);
            group.denial = Denial.NONE;
            return true;
        } catch (RuntimeException error) {
            failures++;
            lastError = error.toString();
            for (UUID entity : staged) adapter.remove(entity);
            for (Member member : group.members) member.entity = null;
            group.presence = finished ? Presence.FINISHED : Presence.VIRTUAL;
            group.denial = Denial.ADAPTER_ERROR;
            return false;
        }
    }
    private boolean capture(Group group) {
        List<Snapshot> snapshots = new ArrayList<>();
        for (Member member : group.members) if (member.alive) {
            Optional<Snapshot> snapshot = adapter.snapshot(member.entity);
            if (snapshot.isEmpty()) return false; // Unloaded is not dead, and must never be replaced.
            if (!snapshot.get().entity().equals(member.entity)) throw new IllegalStateException("Snapshot identity mismatch");
            snapshots.add(snapshot.get());
        }
        int index = 0;
        for (Member member : group.members) if (member.alive) {
            Snapshot snapshot = snapshots.get(index++);
            member.position = snapshot.position(); member.health = snapshot.health(); member.payload = snapshot.payload();
        }
        group.position = snapshots.get(0).position();
        return true;
    }
    private void dematerialize(Group group) {
        // Require an authored anchor: never snap a real group back to an arbitrary segment.
        if (group.spec.pois().stream().noneMatch(p -> p.distance(group.position) < 2)) return;
        group.presence = Presence.DEMATERIALIZING;
        for (Member member : group.members) if (member.entity != null) { adapter.remove(member.entity); member.entity = null; }
        group.presence = Presence.VIRTUAL; group.quietSince = -1; group.nextAttempt = tick + 100;
    }
    public boolean died(Identity identity, UUID entity) {
        if (finished || !session.equals(identity.session())) return false;
        for (Group group : groups) if (group.id.equals(identity.group()) && group.generation == identity.generation()) {
            for (Member member : group.members) if (member.id.equals(identity.member()) && member.alive && entity.equals(member.entity)) {
                member.alive = false; member.health = 0; member.entity = null;
                return true;
            }
        }
        return false;
    }
    public boolean accepts(Identity identity, UUID entity) {
        return !finished && bindings().stream().anyMatch(binding -> binding.identity().equals(identity) && binding.entity().equals(entity));
    }
    public void finish() {
        if (finished) return;
        finished = true;
        for (Group group : groups) {
            group.presence = Presence.FINISHED;
            for (Member member : group.members) if (member.entity != null) { adapter.remove(member.entity); member.entity = null; }
        }
    }
}
