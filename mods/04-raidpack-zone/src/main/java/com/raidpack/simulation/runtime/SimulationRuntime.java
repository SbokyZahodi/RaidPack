package com.raidpack.simulation.runtime;

import com.raidpack.simulation.api.NpcAdapter;
import com.raidpack.simulation.model.PopulationSettings.LoadoutPools;
import com.raidpack.simulation.model.ReinforcementPlan;
import com.raidpack.simulation.model.SimulationProfile;
import com.raidpack.simulation.model.SimulationProfile.GroupSpec;
import com.raidpack.simulation.api.EncounterRules;
import com.raidpack.simulation.api.GunfireCadence;
import java.util.*;
import net.minecraft.network.chat.Component;
import static com.raidpack.simulation.api.SimulationTypes.*;

/** Single writer, bounded round-robin scheduler. All public mutation runs on the server thread. */
public final class SimulationRuntime {
    public record Binding(Identity identity, UUID entity) {}
    private static final class Member {
        final UUID id = UUID.randomUUID();
        boolean alive = true;
        float health = 20;
        float maxHealth, power, protection;
        Position position;
        String payload = "";
        UUID entity;
        GunfireCadence soundCadence;
        long nextShot = -1;
        int burstRemaining;
        Member(Position position, MemberSeed seed) {
            this.position = position; health = maxHealth = seed.health(); power = seed.power(); protection = seed.protection(); payload = seed.payload();
        }
        MemberView view() { return new MemberView(id, alive, health, position, payload); }
    }
    private static final class Group {
        final UUID id = UUID.randomUUID();
        final GroupSpec spec;
        final BehaviorRegistry.Memory memory;
        final List<Member> members = new ArrayList<>();
        Presence presence = Presence.VIRTUAL;
        Denial denial = Denial.NONE;
        String denialDetail = "";
        Position position;
        int generation, waypoint;
        /** Latest route destination, re-applied to every body once per server tick. */
        Position lookTarget;
        Position attraction;
        long attractionUntil, attractionCheckedAt;
        boolean attractionBlocked;
        /** Cached walkability verdict of the current route, keyed by its waypoint. */
        int checkedWaypoint = -1;
        Position checkedDestination;
        boolean routeBlocked;
        long routeCheckedAt;
        long lastTick, nextAttempt, quietSince = -1;
        long lootUntil;
        final List<UUID> lootBodies = new ArrayList<>();
        Group(GroupSpec spec, NpcAdapter adapter, Random routeRandom, PatrolLedger patrolLedger) {
            this.spec = spec; position = spec.spawn();
            memory = new BehaviorRegistry.Memory(routeRandom, patrolLedger);
            for (int i = 0; i < spec.slots().size(); i++) members.add(new Member(shift(spec.spawn(), spec.slots().get(i)),
                    adapter.seed(spec.memberTemplates().get(i), spec.faction())));
        }
        GroupView view() {
            List<Position> slots = spec.slots().stream().map(slot -> shift(position, slot)).toList();
            return new GroupView(id, spec.name(), spec.template(), presence, generation, spec.behavior(),
                    waypoint, position, members.stream().map(Member::view).toList(), slots, denial, lastTick,
                    spec.faction(), denialDetail);
        }
    }
    private static final class Body {
        final UUID id;
        final String template;
        final com.raidpack.simulation.api.Faction faction;
        final Position position;
        final long deathTick;
        long nextAttempt;
        String payload;
        Body(Member member, Group group, int index, long tick) {
            id = member.id; template = group.spec.memberTemplates().get(index); faction = group.spec.faction();
            position = shift(group.position, group.spec.slots().get(index)); payload = member.payload; deathTick = tick;
        }
        BodyView view() { return new BodyView(id, template, faction, position, payload, deathTick); }
    }
    private static final class Encounter {
        final Group first, second;
        final long started;
        long nextRound;
        final List<UUID> bodies = new ArrayList<>();
        Encounter(Group first, Group second, long tick) {
            this.first = first; this.second = second; started = tick; nextRound = tick + 200;
            Set<UUID> previousBodies = new LinkedHashSet<>(first.lootBodies);
            previousBodies.addAll(second.lootBodies); bodies.addAll(previousBodies);
            first.lootBodies.clear(); second.lootBodies.clear();
            first.lootUntil = second.lootUntil = 0;
            for (Group group : List.of(first, second)) for (Member member : group.members) {
                member.nextShot = -1;
                member.burstRemaining = 0;
            }
        }
    }
    private static Position shift(Position base, Position offset) {
        return new Position(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z());
    }
    private final UUID session = UUID.randomUUID();
    private final SimulationProfile profile;
    private final NpcAdapter adapter;
    private final BehaviorRegistry behaviors;
    /** Shared by every group of this raid: who currently holds which patrol stop. */
    private final PatrolLedger patrolLedger = new PatrolLedger();
    private final List<Group> groups = new ArrayList<>();
    private int cursor;
    private long tick;
    private boolean finished;
    private long failures;
    private String lastError = "";
    private final List<Encounter> encounters = new ArrayList<>();
    private final Map<UUID, Body> bodies = new LinkedHashMap<>();
    private final Random combatRandom;
    private final Random soundRandom;
    private final Random reinforcementRandom;
    private final ReinforcementPlan reinforcements;
    private final LoadoutPools loadouts;
    private final Set<String> usedReserves = new HashSet<>();
    private final List<VacantAnchor> vacantAnchors = new ArrayList<>();
    private final int initialLiving, initialMutantLiving;
    private int reinforcementsUsed, reinforcedBodies;
    private long nextReinforcementTick;
    private String lastReinforcement = "";
    private static final long VACANT_TTL = 12000;
    private static final int MAX_VACANT = 16;
    private record VacantAnchor(Position position, long tick) {}

    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors) {
        this(profile, adapter, behaviors, ReinforcementPlan.NONE, new LoadoutPools(null),
                new Random(), new Random(0xA11FEL), new Random());
    }
    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors, Random random) {
        this(profile, adapter, behaviors, random, new Random(0xA11FEL));
    }
    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors,
                             Random random, Random soundRandom) {
        this(profile, adapter, behaviors, ReinforcementPlan.NONE, new LoadoutPools(null),
                random, soundRandom, new Random());
    }
    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors,
                             ReinforcementPlan reinforcements, LoadoutPools loadouts) {
        this(profile, adapter, behaviors, reinforcements, loadouts,
                new Random(), new Random(0xA11FEL), new Random());
    }
    public SimulationRuntime(SimulationProfile profile, NpcAdapter adapter, BehaviorRegistry behaviors,
                             ReinforcementPlan reinforcements, LoadoutPools loadouts,
                             Random random, Random soundRandom, Random reinforcementRandom) {
        combatRandom = Objects.requireNonNull(random);
        this.soundRandom = Objects.requireNonNull(soundRandom);
        this.reinforcementRandom = Objects.requireNonNull(reinforcementRandom);
        this.reinforcements = Objects.requireNonNull(reinforcements);
        this.loadouts = Objects.requireNonNull(loadouts);
        this.profile = Objects.requireNonNull(profile); this.adapter = Objects.requireNonNull(adapter);
        this.behaviors = Objects.requireNonNull(behaviors);
        // Route choices share the raid seed, but neither consume damage rolls
        // during movement nor depend on cosmetic gunfire randomness.
        Random routeSeeds = new Random(combatRandom.nextLong());
        for (GroupSpec spec : profile.groups()) {
            behaviors.require(spec.behavior());
            adapter.requireTemplate(spec.template());
            spec.memberTemplates().forEach(adapter::requireTemplate);
            groups.add(new Group(spec, adapter, new Random(routeSeeds.nextLong()), patrolLedger));
        }
        for (ReinforcementPlan.Reserve reserve : reinforcements.reserves()) {
            behaviors.require(reserve.behavior());
            adapter.requireTemplate(reserve.template());
        }
        int living = 0, mutants = 0;
        for (Group group : groups) {
            living += group.members.size();
            if (group.spec.template().startsWith("mutant_")) mutants += group.members.size();
        }
        initialLiving = living;
        initialMutantLiving = mutants;
        nextReinforcementTick = reinforcements.minTicks();
    }
    public UUID session() { return session; }
    public long tickCount() { return tick; }
    public boolean finished() { return finished; }
    public long failures() { return failures; }
    public String lastError() { return lastError; }
    public List<GroupView> views() { return groups.stream().map(Group::view).toList(); }
    public List<BodyView> bodies() { return bodies.values().stream().map(Body::view).toList(); }
    public List<EncounterView> encounters() {
        return encounters.stream().map(e -> new EncounterView(e.first.id, e.second.id, e.started,
                tick < e.nextRound && tick < e.started + 200 ? "CONTACT" : "FIGHTING")).toList();
    }
    public List<Binding> bindings() {
        List<Binding> result = new ArrayList<>();
        for (Group group : groups) for (Member member : group.members) if (member.entity != null) {
            result.add(new Binding(new Identity(session, group.id, member.id, group.generation), member.entity));
        }
        return List.copyOf(result);
    }

    /** Must complete before teleporting the player: validates authored spawn distances. */
    public boolean prepare(Position entry) {
        for (Group group : groups) {
            for (Position slot : group.view().slots()) {
                if (Math.hypot(slot.x() - entry.x(), slot.z() - entry.z()) < profile.spawnMinDistance()) {
                    finish(); return false;
                }
            }
        }
        return true;
    }

    /** A bounded detour to an actual world event; combat and materialization safety still apply. */
    public int attract(Position destination, double radius, long duration, int limit) {
        if (finished || duration <= 0 || limit <= 0 || adapter.restricted(destination)) return 0;
        var selected = groups.stream().filter(group -> group.presence != Presence.FINISHED)
                .filter(group -> !group.spec.template().startsWith("mutant_") && group.view().living() > 0)
                .filter(group -> group.position.distance(destination) <= radius)
                .sorted(Comparator.comparingDouble(group -> group.position.distance(destination)))
                .limit(Math.min(limit, 3)).toList();
        for (Group group : selected) {
            group.attraction = destination;
            group.attractionUntil = tick + duration;
            group.attractionCheckedAt = -200;
        }
        return selected.size();
    }
    public void clearAttraction() {
        for (Group group : groups) { group.attraction = null; group.attractionUntil = 0; }
    }
    /**
     * Finite reserve activation. Waits for a real population drop, picks the
     * emptiest pre-checked anchor and adds the group as virtual; the existing
     * materialization checks still own the actual appearance.
     */
    private void reinforce(Position observer) {
        if (!reinforcements.enabled() || finished || initialLiving == 0) return;
        if (reinforcementsUsed >= reinforcements.maxPerRaid() || reinforcedBodies >= reinforcements.maxBodies()) return;
        if (tick < nextReinforcementTick) return;
        int living = livingBodies();
        int threshold = Math.max(reinforcements.minLiving(),
                (int) Math.ceil(initialLiving * reinforcements.triggerLivingShare()));
        if (living > threshold) return;
        ReinforcementPlan.Reserve reserve = chooseReserve(living);
        if (reserve == null) { nextReinforcementTick = tick + reinforcements.retryTicks(); return; }
        Position anchor = chooseAnchor(reserve, observer);
        if (anchor == null) { nextReinforcementTick = tick + reinforcements.retryTicks(); return; }
        Group group = activate(reserve, anchor);
        if (group == null) { nextReinforcementTick = tick + reinforcements.retryTicks(); return; }
        reinforcementsUsed++;
        reinforcedBodies += group.members.size();
        lastReinforcement = group.spec.name() + " (" + (int) anchor.x() + ", " + (int) anchor.z() + ")";
        nextReinforcementTick = tick + reinforcements.cooldownTicks();
    }
    private ReinforcementPlan.Reserve chooseReserve(int living) {
        int remaining = reinforcements.maxBodies() - reinforcedBodies;
        List<ReinforcementPlan.Reserve> available = reinforcements.reserves().stream()
                .filter(reserve -> !usedReserves.contains(reserve.id()))
                .filter(reserve -> reserve.sizeMin() <= remaining).toList();
        if (available.isEmpty()) return null;
        double target = initialLiving == 0 ? .5 : initialMutantLiving / (double) initialLiving;
        double current = living == 0 ? 0 : mutantLiving() / (double) living;
        int bias = com.raidpack.world.ActiveRaidState.current().reserveBias();
        boolean wantMutant;
        if (bias > 0 && available.stream().anyMatch(ReinforcementPlan.Reserve::mutant)) {
            wantMutant = true;
        } else if (bias < 0 && available.stream().anyMatch(r -> !r.mutant())) {
            wantMutant = false;
        } else if (current < target - .07) wantMutant = true;
        else if (current > target + .07) wantMutant = false;
        else wantMutant = reinforcementRandom.nextBoolean();
        List<ReinforcementPlan.Reserve> role = available.stream()
                .filter(reserve -> reserve.mutant() == wantMutant).toList();
        if (role.isEmpty()) role = available;
        int total = role.stream().mapToInt(ReinforcementPlan.Reserve::weight).sum();
        int roll = reinforcementRandom.nextInt(total);
        for (ReinforcementPlan.Reserve reserve : role) {
            roll -= reserve.weight();
            if (roll < 0) return reserve;
        }
        return role.get(role.size() - 1);
    }
    private Position chooseAnchor(ReinforcementPlan.Reserve reserve, Position observer) {
        LinkedHashSet<Position> candidates = new LinkedHashSet<>(reserve.anchors());
        for (VacantAnchor vacant : vacantAnchors) if (tick - vacant.tick() <= VACANT_TTL) {
            candidates.add(vacant.position());
        }
        Position best = null;
        double bestScore = Double.MAX_VALUE;
        for (Position candidate : candidates) {
            double distance = horizontal(candidate, observer);
            if (distance < reinforcements.spawnBandMin() || distance > reinforcements.spawnBandMax()) continue;
            if (adapter.restricted(candidate)) continue;
            if (reserve.pois().stream().anyMatch(poi -> poi.distance(candidate) > 1024)) continue;
            double nearest = Double.MAX_VALUE;
            int nearby = 0;
            for (Group group : groups) {
                if (group.presence == Presence.FINISHED) continue;
                int alive = living(group);
                if (alive == 0) continue;
                double groupDistance = horizontal(group.position, candidate);
                nearest = Math.min(nearest, groupDistance);
                if (groupDistance < reinforcements.densityRadius()) nearby += alive;
            }
            if (nearest < reinforcements.minGroupDistance()) continue;
            double score = nearby * 1000 - Math.min(nearest, 1000);
            if (score < bestScore) { bestScore = score; best = candidate; }
        }
        return best;
    }
    private Group activate(ReinforcementPlan.Reserve reserve, Position anchor) {
        int size = reserve.rollSize(reinforcementRandom);
        if (reinforcedBodies + size > reinforcements.maxBodies()) return null;
        String name = uniqueName(reserve);
        try {
            GroupSpec spec = reserve.instantiate(name, anchor, size, loadouts, reinforcementRandom);
            Group group = new Group(spec, adapter, new Random(reinforcementRandom.nextLong()), patrolLedger);
            group.lastTick = tick;
            group.nextAttempt = tick + 100;
            groups.add(group);
            usedReserves.add(reserve.id());
            return group;
        } catch (RuntimeException error) {
            failures++;
            lastError = error.toString();
            usedReserves.add(reserve.id());
            return null;
        }
    }
    private String uniqueName(ReinforcementPlan.Reserve reserve) {
        String base = reserve.id();
        int suffix = reinforcementsUsed + 1;
        String name = base + "_r" + suffix;
        while (true) {
            String candidate = name;
            if (groups.stream().noneMatch(group -> group.spec.name().equals(candidate))) break;
            suffix++;
            name = base + "_r" + suffix;
        }
        if (name.length() > 48) {
            String tail = "_r" + suffix;
            name = base.substring(0, Math.max(1, 48 - tail.length())) + tail;
        }
        return name;
    }
    private void finishGroup(Group group) {
        if (group.presence == Presence.FINISHED) return;
        group.presence = Presence.FINISHED;
        group.lookTarget = null;
        vacantAnchors.add(new VacantAnchor(group.position, tick));
        vacantAnchors.removeIf(anchor -> tick - anchor.tick() > VACANT_TTL);
        while (vacantAnchors.size() > MAX_VACANT) vacantAnchors.remove(0);
    }
    private static double horizontal(Position first, Position second) {
        return Math.hypot(first.x() - second.x(), first.z() - second.z());
    }
    private static int living(Group group) {
        int alive = 0;
        for (Member member : group.members) if (member.alive) alive++;
        return alive;
    }
    public int livingBodies() {
        int alive = 0;
        for (Group group : groups) {
            if (group.presence != Presence.FINISHED) alive += living(group);
        }
        return alive;
    }
    private int mutantLiving() {
        int alive = 0;
        for (Group group : groups) {
            if (group.presence != Presence.FINISHED && group.spec.template().startsWith("mutant_")) {
                alive += living(group);
            }
        }
        return alive;
    }
    public int reinforcementsUsed() { return reinforcementsUsed; }
    public int reinforcedBodies() { return reinforcedBodies; }
    public String reinforcementSummary() {
        if (!reinforcements.enabled()) return Component.translatable("g6.sim.reinforcement_none").getString();
        return Component.translatable("g6.sim.reinforcement_summary", reinforcementsUsed, reinforcements.maxPerRaid(),
                reinforcedBodies, reinforcements.maxBodies(), livingBodies(), initialLiving,
                lastReinforcement.isEmpty() ? ""
                        : Component.translatable("g6.sim.reinforcement_last", lastReinforcement).getString()).getString();
    }
    public void tick(Position observer) {
        if (finished) return;
        tick++;
        advanceEncounters(observer);
        if (tick % 20 == 0) findEncounters(observer);
        reinforce(observer);
        for (int count = 0; count < Math.min(profile.maxGroupsPerTick(), groups.size()); count++) {
            Group group = groups.get(cursor++ % groups.size());
            if (cursor == Integer.MAX_VALUE) cursor = 0;
            update(group, observer);
        }
        applyGaze();
        int bodyBudget = 2;
        Iterator<Body> iterator = bodies.values().iterator();
        while (iterator.hasNext()) {
            Body body = iterator.next();
            if (tick - body.deathTick >= 36000) { iterator.remove(); continue; }
            if (bodyBudget > 0 && tick >= body.nextAttempt && body.position.distance(observer) <= profile.activationRadius()) {
                bodyBudget--;
                body.nextAttempt = tick + 100;
                if (adapter.materializeBody(body.view(), observer)) iterator.remove();
            }
        }
    }
    /**
     * Movement is scheduled in turns (a few groups per tick), but the head must
     * be refreshed every tick. A look target left alone for longer than the
     * vanilla look controller remembers reads as a constant left-right twitch,
     * which is what calm friendly squads were doing while patrolling.
     */
    private void applyGaze() {
        for (Group group : groups) {
            Position target = group.lookTarget;
            if (group.presence != Presence.ACTIVE || target == null) continue;
            for (int i = 0; i < group.members.size(); i++) {
                Member member = group.members.get(i);
                if (!member.alive || member.entity == null) continue;
                adapter.look(member.entity, shift(target, group.spec.slots().get(i)));
            }
        }
    }
    private void update(Group group, Position observer) {
        long elapsed = Math.min(100, tick - group.lastTick);
        group.lastTick = tick;
        if (group.presence == Presence.FINISHED) return;
        if (group.members.stream().noneMatch(member -> member.alive)) { finishGroup(group); return; }
        if (group.presence == Presence.ACTIVE) {
            boolean complete = capture(group);
            if (!complete) return;
            var intent = route(group);
            if (intent == null) { group.lookTarget = null; setDenial(group, Denial.ROUTE_BLOCKED); return; }
            setDenial(group, Denial.NONE);
            group.waypoint = intent.waypoint();
            group.lookTarget = intent.target();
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
        if (inEncounter(group)) return;
        if (!group.lootBodies.isEmpty() && scavenge(group, observer, elapsed)) return;
        // A blocked destination must not hide an otherwise safely placed group on approach.
        if (group.position.distance(observer) <= profile.activationRadius()) {
            if (tick >= group.nextAttempt) {
                group.position = grounded(group.position);
                materialize(group, observer);
            }
            return;
        }
        var intent = route(group);
        if (intent == null) { setDenial(group, Denial.ROUTE_BLOCKED); return; }
        setDenial(group, Denial.NONE);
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
            setDenial(group, Denial.RESTRICTED);
            group.memory.blockRoute(intent.waypoint());
            return;
        }
        group.waypoint = intent.waypoint();
        group.position = proposed;
    }
    private boolean inEncounter(Group group) {
        return encounters.stream().anyMatch(e -> e.first == group || e.second == group);
    }
    private double healthFraction(Group group) {
        return group.members.stream().filter(m -> m.alive).mapToDouble(m -> m.health / m.maxHealth).average().orElse(0);
    }
    private boolean attacks(Group first, Group second) {
        return EncounterRules.attacks(first.spec.template(), first.spec.faction(), second.spec.template(),
                second.spec.faction(), healthFraction(second));
    }
    private void findEncounters(Position observer) {
        for (int i = 0; i < groups.size(); i++) {
            Group first = groups.get(i);
            if (first.presence == Presence.FINISHED || inEncounter(first)) continue;
            for (int j = i + 1; j < groups.size(); j++) {
                Group second = groups.get(j);
                if (second.presence == Presence.FINISHED || inEncounter(second)
                        || first.view().living() == 0 || second.view().living() == 0) continue;
                double range = EncounterRules.mutant(first.spec.template()) || EncounterRules.mutant(second.spec.template()) ? 24 : 48;
                if (first.position.distance(second.position) > range || !(attacks(first, second) || attacks(second, first))
                        || !adapter.encounterPossible(first.position, second.position)) continue;
                if (first.presence == Presence.ACTIVE || second.presence == Presence.ACTIVE) {
                    if (first.presence == Presence.VIRTUAL && tick >= first.nextAttempt) materialize(first, observer);
                    if (second.presence == Presence.VIRTUAL && tick >= second.nextAttempt) materialize(second, observer);
                    if (first.presence == Presence.ACTIVE && second.presence == Presence.ACTIVE) engage(first, second);
                    continue;
                }
                if (first.presence == Presence.VIRTUAL && second.presence == Presence.VIRTUAL) {
                    encounters.add(new Encounter(first, second, tick));
                    break;
                }
            }
        }
    }
    private void engage(Group first, Group second) {
        for (Member a : first.members) if (a.alive && a.entity != null) {
            Member target = second.members.stream().filter(b -> b.alive && b.entity != null)
                    .min(Comparator.comparingDouble(b -> b.position.distance(a.position))).orElse(null);
            if (target != null) adapter.engage(a.entity, target.entity);
        }
        for (Member b : second.members) if (b.alive && b.entity != null) {
            Member target = first.members.stream().filter(a -> a.alive && a.entity != null)
                    .min(Comparator.comparingDouble(a -> a.position.distance(b.position))).orElse(null);
            if (target != null) adapter.engage(b.entity, target.entity);
        }
    }
    private void advanceEncounters(Position observer) {
        Iterator<Encounter> iterator = encounters.iterator();
        while (iterator.hasNext()) {
            Encounter e = iterator.next();
            if (finished) return;
            if (adapter.combatPaused()) { e.nextRound++; continue; }
            if (e.first.position.distance(observer) <= profile.activationRadius() + 48
                    || e.second.position.distance(observer) <= profile.activationRadius() + 48) {
                // Both groups transfer in one server tick. A denied second group rolls the first back.
                if (tick >= e.first.nextAttempt && tick >= e.second.nextAttempt && materialize(e.first, observer)) {
                    if (materialize(e.second, observer)) {
                        engage(e.first, e.second); iterator.remove();
                    } else if (!finished) rollbackPresence(e.first);
                }
                if (finished) return;
                continue; // Never apply invisible damage in the observation area.
            }
            emitNoise(e.first); emitNoise(e.second);
            if (tick < e.nextRound) continue;
            e.nextRound = tick + 40;
            Map<Member, Float> damage = new LinkedHashMap<>();
            rollDamage(e.first, e.second, damage); rollDamage(e.second, e.first, damage);
            damage.forEach((member, amount) -> member.health = Math.max(0, member.health - amount));
            markDead(e.first, e); markDead(e.second, e);
            boolean firstAlive = e.first.view().living() > 0, secondAlive = e.second.view().living() > 0;
            if (!firstAlive || !secondAlive) {
                if (firstAlive) queueLoot(e.first, e.bodies);
                if (secondAlive) queueLoot(e.second, e.bodies);
                iterator.remove();
            }
        }
    }
    private void rollbackPresence(Group group) {
        capture(group);
        for (Member member : group.members) if (member.entity != null) { adapter.remove(member.entity); member.entity = null; }
        group.presence = Presence.VIRTUAL;
    }
    private void emitNoise(Group group) {
        if (EncounterRules.mutant(group.spec.template())) return;
        for (int i = 0; i < group.members.size(); i++) {
            Member member = group.members.get(i);
            if (!member.alive) continue;
            String template = group.spec.memberTemplates().get(i);
            if (member.nextShot < 0) {
                member.soundCadence = adapter.combatCadence(template, member.payload);
                member.nextShot = tick + soundRandom.nextInt(12);
            }
            GunfireCadence cadence = member.soundCadence;
            if (tick < member.nextShot || cadence.maxShots() == 0) continue;
            if (member.burstRemaining == 0)
                member.burstRemaining = cadence.minShots() + soundRandom.nextInt(cadence.maxShots() - cadence.minShots() + 1);
            adapter.combatNoise(template, member.payload, shift(group.position, group.spec.slots().get(i)));
            member.nextShot = tick + (--member.burstRemaining > 0 ? cadence.shotInterval()
                    : cadence.minPause() + soundRandom.nextInt(cadence.maxPause() - cadence.minPause() + 1));
        }
    }
    private void rollDamage(Group attackers, Group targets, Map<Member, Float> damage) {
        List<Member> living = targets.members.stream().filter(m -> m.alive).toList();
        if (living.isEmpty()) return;
        for (Member attacker : attackers.members) if (attacker.alive) {
            Member target = living.get(combatRandom.nextInt(living.size()));
            float hit = attacker.power * (.6F + combatRandom.nextFloat() * .8F) / target.protection;
            damage.merge(target, hit, Float::sum);
        }
    }
    private void markDead(Group group, Encounter encounter) {
        for (int i = 0; i < group.members.size(); i++) {
            Member member = group.members.get(i);
            if (member.alive && member.health <= 0) {
                member.alive = false;
                Body body = new Body(member, group, i, tick);
                bodies.put(body.id, body); encounter.bodies.add(body.id); member.payload = "";
            }
        }
        if (living(group) == 0) finishGroup(group);
    }
    private void queueLoot(Group group, List<UUID> ids) {
        if (EncounterRules.mutant(group.spec.template())) return;
        group.lootBodies.addAll(ids); group.lootUntil = 0;
    }
    private boolean scavenge(Group group, Position observer, long elapsed) {
        group.lootBodies.removeIf(id -> !bodies.containsKey(id));
        if (group.lootBodies.isEmpty()) return false;
        Body body = bodies.get(group.lootBodies.get(0));
        double step = group.spec.blocksPerTick() * elapsed;
        if (group.position.distance(observer) <= profile.activationRadius() + step) {
            if (tick >= group.nextAttempt && materialize(group, observer)) group.lootBodies.clear();
            return true; // Physical scavenging continues from the same inventory.
        }
        if (group.position.distance(body.position) > 3) {
            if (!adapter.segmentPassable(group.position, body.position)) { group.lootBodies.remove(0); return true; }
            Position proposed = grounded(group.position.toward(body.position, step));
            if (adapter.restricted(proposed)) { group.lootBodies.remove(0); return true; }
            group.position = proposed; group.lootUntil = 0;
            return true;
        }
        if (group.lootUntil == 0) group.lootUntil = tick + 80;
        if (tick < group.lootUntil) return true;
        for (Member member : group.members) if (member.alive) {
            LootTransfer result = adapter.loot(member.payload, body.payload);
            member.payload = result.recipient(); body.payload = result.remainder();
        }
        group.lootBodies.remove(0); group.lootUntil = 0;
        return true;
    }
    /**
     * Behavior intent with a coarse straight-route check. An impassable route
     * is handed back to the behavior once for a re-plan and the group holds
     * until a walkable waypoint is found; blocked verdicts are re-checked
     * periodically because unloaded terrain counts as passable.
     */
    private BehaviorRegistry.Intent route(Group group) {
        if (group.attraction != null && tick < group.attractionUntil && !adapter.restricted(group.attraction)) {
            if (group.presence == Presence.ACTIVE) return new BehaviorRegistry.Intent(group.attraction, group.waypoint);
            if (tick - group.attractionCheckedAt >= 200) {
                group.attractionBlocked = !adapter.segmentPassable(group.position, group.attraction);
                group.attractionCheckedAt = tick;
            }
            if (!group.attractionBlocked) return new BehaviorRegistry.Intent(group.attraction, group.waypoint);
        }
        BehaviorRegistry.Behavior behavior = behaviors.require(group.spec.behavior());
        BehaviorRegistry.Intent intent = behavior.step(group.view(), group.spec, group.memory);
        validateIntent(group, intent);
        // Physical navigation can go around walls and use indoor floors. The
        // virtual straight-line terrain verdict must not veto those real paths.
        if (group.presence == Presence.ACTIVE) return intent;
        if (group.checkedWaypoint != intent.waypoint() || !intent.target().equals(group.checkedDestination)) {
            group.checkedWaypoint = intent.waypoint();
            group.checkedDestination = intent.target();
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
                || !withinSurvey(group.spec.pois().get(intent.waypoint()), intent.target())) {
            throw new IllegalArgumentException("Behavior returned an unauthored destination: " + group.spec.name());
        }
    }
    private static boolean withinSurvey(Position anchor, Position target) {
        return target != null && target.y() == anchor.y()
                && anchor.distance(target) <= BehaviorRegistry.SURVEY_RADIUS + 1.0E-6;
    }
    private static void setDenial(Group group, Denial denial) {
        group.denial = denial;
        group.denialDetail = "";
    }
    private boolean materialize(Group group, Position observer) {
        if (finished || group.presence != Presence.VIRTUAL) return false;
        if (bindings().size() + group.view().living() > profile.maxActive()) {
            setDenial(group, Denial.BUDGET_EXHAUSTED); return false;
        }
        group.nextAttempt = tick + 100;
        Denial check;
        try {
            check = adapter.check(group.view(), observer);
            group.denialDetail = check == Denial.NONE ? "" : adapter.denialDetail(group.view());
        }
        catch (RuntimeException error) {
            failures++; lastError = error.toString(); setDenial(group, Denial.ADAPTER_ERROR); return false;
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
                        new Identity(session, group.id, member.id, group.generation), group.spec.memberTemplates().get(i),
                        member.view(), view.slots().get(i)), "Adapter returned no entity");
                if (bindings().stream().anyMatch(binding -> binding.entity().equals(entity))) {
                    throw new IllegalStateException("Adapter returned a duplicate entity UUID");
                }
                staged.add(entity); member.entity = entity;
            }
            if (finished || group.presence != Presence.MATERIALIZING) throw new IllegalStateException("Cancelled creation");
            group.presence = Presence.ACTIVE;
            for (UUID entity : staged) adapter.activate(entity);
            setDenial(group, Denial.NONE);
            return true;
        } catch (RuntimeException error) {
            failures++;
            lastError = error.toString();
            for (UUID entity : staged) adapter.remove(entity);
            for (Member member : group.members) member.entity = null;
            group.presence = finished ? Presence.FINISHED : Presence.VIRTUAL;
            setDenial(group, Denial.ADAPTER_ERROR);
            return false;
        }
    }
    private boolean capture(Group group) {
        List<Snapshot> snapshots = new ArrayList<>();
        for (int memberIndex = 0; memberIndex < group.members.size(); memberIndex++) {
            Member member = group.members.get(memberIndex);
            if (!member.alive) continue;
            Optional<Snapshot> snapshot = adapter.snapshot(member.entity);
            if (snapshot.isEmpty()) {
                // Unloaded is not dead, and must never be replaced.
                setDenial(group, Denial.CHUNKS_NOT_READY);
                group.denialDetail = Component.translatable("g6.sim.denial_member_wait", memberIndex + 1,
                        group.members.size()).getString();
                return false;
            }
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
        // Survey positions belong to the same authored territory. Preserve the actual
        // captured position when changing representation; never snap back to the anchor.
        if (group.spec.pois().stream().noneMatch(p -> p.distance(group.position) < BehaviorRegistry.SURVEY_RADIUS + 2)) return;
        group.presence = Presence.DEMATERIALIZING;
        for (Member member : group.members) if (member.entity != null) { adapter.remove(member.entity); member.entity = null; }
        group.presence = Presence.VIRTUAL; group.quietSince = -1; group.nextAttempt = tick + 100;
        group.lookTarget = null;
    }
    public boolean died(Identity identity, UUID entity) {
        if (finished || !session.equals(identity.session())) return false;
        for (Group group : groups) if (group.id.equals(identity.group()) && group.generation == identity.generation()) {
            for (Member member : group.members) if (member.id.equals(identity.member()) && member.alive && entity.equals(member.entity)) {
                member.alive = false; member.health = 0; member.entity = null; member.payload = "";
                if (living(group) == 0) finishGroup(group);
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
        encounters.clear(); bodies.clear(); vacantAnchors.clear();
        for (Group group : groups) {
            group.presence = Presence.FINISHED;
            group.lookTarget = null;
            for (Member member : group.members) if (member.entity != null) { adapter.remove(member.entity); member.entity = null; }
        }
    }
}
