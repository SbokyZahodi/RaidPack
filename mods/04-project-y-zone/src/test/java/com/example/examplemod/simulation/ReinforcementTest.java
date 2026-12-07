package com.example.examplemod.simulation;

import com.example.examplemod.simulation.api.*;
import com.example.examplemod.simulation.model.PopulationSettings;
import com.example.examplemod.simulation.model.PopulationSettings.LoadoutPools;
import com.example.examplemod.simulation.model.ReinforcementPlan;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import com.example.examplemod.simulation.runtime.BehaviorRegistry;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Pure model checks for the finite reinforcement reserve; no Minecraft is started. */
public final class ReinforcementTest {
    private static int checks;
    private static final Position ORIGIN = new Position(0, 70, 0);
    private static final Position FAR = new Position(1000, 70, 0);

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(Runnable action, String message) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, message);
    }

    private static final class Fake implements NpcAdapter {
        final Map<UUID, Snapshot> entities = new LinkedHashMap<>();
        java.util.function.Predicate<Position> restrictedGround = position -> false;
        @Override public MemberSeed seed(String template, Faction faction) { return new MemberSeed(20, 2, "1"); }
        @Override public Denial check(GroupView group, Position observer) { return Denial.NONE; }
        @Override public UUID stage(Identity identity, String template, MemberView member, Position slot) {
            UUID entity = UUID.randomUUID();
            entities.put(entity, new Snapshot(entity, slot, member.health(), member.payload()));
            return entity;
        }
        @Override public void activate(UUID entity) {}
        @Override public void remove(UUID entity) { entities.remove(entity); }
        @Override public Optional<Snapshot> snapshot(UUID entity) { return Optional.ofNullable(entities.get(entity)); }
        @Override public void move(UUID entity, Position target) {
            Snapshot snapshot = entities.get(entity);
            if (snapshot != null) entities.put(entity, new Snapshot(entity, target, snapshot.health(), snapshot.payload()));
        }
        @Override public boolean restricted(Position target) { return restrictedGround.test(target); }
        @Override public boolean encounterPossible(Position first, Position second) { return false; }
    }

    private static Faction faction(String template) {
        return template.startsWith("mutant_") ? Faction.NONE : Faction.STALKER;
    }
    private static GroupSpec group(String name, String template, double x, int size) {
        Position spawn = new Position(x, 70, 0);
        return new GroupSpec(name, template, "project_y:roam", .1, 40, spawn,
                PopulationSettings.formation(size),
                List.of(spawn, new Position(x, 70, 80)),
                Collections.nCopies(size, template), faction(template));
    }
    private static ReinforcementPlan.Reserve reserve(String id, String template, int size, double... xs) {
        List<Position> anchors = new ArrayList<>();
        for (double x : xs) anchors.add(new Position(x, 70, 0));
        return new ReinforcementPlan.Reserve(id, template, faction(template), "project_y:roam", .1, 40,
                List.of(anchors.get(anchors.size() - 1)), anchors, size, size, "", 1);
    }
    private static ReinforcementPlan plan(int maxPerRaid, int maxBodies, ReinforcementPlan.Reserve... reserves) {
        return new ReinforcementPlan(maxPerRaid, maxBodies, 200, 20, 0, .5, 1,
                100, 50, 1000, 50, List.of(reserves));
    }
    private static SimulationRuntime runtime(Fake fake, SimulationProfile profile, ReinforcementPlan plan, long seed) {
        return new SimulationRuntime(profile, fake, new BehaviorRegistry(), plan, new LoadoutPools(null),
                new Random(seed), new Random(seed ^ 0x1234L), new Random(seed ^ 0x5678L));
    }
    private static void tick(SimulationRuntime runtime, Position observer, int ticks) {
        for (int i = 0; i < ticks; i++) runtime.tick(observer);
    }
    private static void killGroup(SimulationRuntime runtime, String name) {
        UUID id = runtime.views().stream().filter(group -> group.name().equals(name)).findFirst().orElseThrow().id();
        for (SimulationRuntime.Binding binding : runtime.bindings()) {
            if (binding.identity().group().equals(id)) runtime.died(binding.identity(), binding.entity());
        }
    }
    private static void killAll(SimulationRuntime runtime) {
        for (SimulationRuntime.Binding binding : runtime.bindings()) runtime.died(binding.identity(), binding.entity());
    }
    private static GroupView firstReserve(SimulationRuntime runtime) {
        return runtime.views().stream().filter(group -> group.name().startsWith("reserve_")).findFirst().orElseThrow();
    }

    public static void main(String[] args) {
        // A wipe activates one reserve, keeps it virtual first, then respects cooldown and the raid cap.
        Fake fake = new Fake();
        SimulationRuntime runtime = runtime(fake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("alpha", "project_y_novice", 0, 2), group("bravo", "project_y_novice", 60, 2))),
                plan(2, 6, reserve("reserve_mutants", "mutant_dog", 3, 500),
                        reserve("reserve_npc", "project_y_novice", 3, -500)), 1);
        check(runtime.prepare(FAR), "raid prepares");
        tick(runtime, ORIGIN, 5);
        check(runtime.bindings().size() == 4, "initial squads materialize");
        killAll(runtime);
        tick(runtime, ORIGIN, 1);
        check(runtime.reinforcementsUsed() == 1, "a low population activates one reserve");
        check(runtime.views().size() == 3, "one reserve joins the roster");
        check(firstReserve(runtime).presence() == Presence.VIRTUAL, "the reserve stays virtual until approached");
        check(runtime.bindings().isEmpty(), "no reserve bodies exist before materialization");
        GroupView first = firstReserve(runtime);
        tick(runtime, first.position(), 105);
        check(runtime.bindings().size() == 3, "the reserve materializes through the normal path");
        killAll(runtime);
        tick(runtime, ORIGIN, 50);
        check(runtime.reinforcementsUsed() == 1, "cooldown blocks a second wave");
        tick(runtime, ORIGIN, 250);
        check(runtime.reinforcementsUsed() == 2, "the second reserve arrives after cooldown");
        GroupView second = runtime.views().stream()
                .filter(group -> group.name().startsWith("reserve_") && !group.id().equals(first.id()))
                .findFirst().orElseThrow();
        tick(runtime, second.position(), 105);
        killAll(runtime);
        tick(runtime, ORIGIN, 250);
        check(runtime.reinforcementsUsed() == 2, "maxPerRaid bounds the reserve");
        check(runtime.views().size() == 4, "no extra groups after the cap");
        runtime.finish();
        tick(runtime, ORIGIN, 250);
        check(runtime.reinforcementsUsed() == 2, "a finished raid cannot reinforce");

        // A raid that still has people does not refill.
        Fake healthyFake = new Fake();
        SimulationRuntime healthy = runtime(healthyFake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("alpha", "project_y_novice", 0, 2), group("bravo", "project_y_novice", 60, 2),
                                group("charlie", "project_y_novice", 120, 2))),
                plan(1, 4, reserve("reserve_mutants", "mutant_dog", 2, 500)), 2);
        tick(healthy, ORIGIN, 5);
        killGroup(healthy, "alpha");
        tick(healthy, ORIGIN, 1);
        check(healthy.reinforcementsUsed() == 0, "a population above the threshold stays as is");

        // The emptiest anchor wins; a candidate next to a living squad is refused.
        Fake densityFake = new Fake();
        SimulationRuntime density = runtime(densityFake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("bait", "project_y_novice", 0, 2), group("watcher", "project_y_novice", 100, 2))),
                plan(1, 3, reserve("reserve_dogs", "mutant_dog", 3, 120, 500)), 3);
        tick(density, ORIGIN, 5);
        killGroup(density, "bait");
        tick(density, ORIGIN, 1);
        GroupView placed = firstReserve(density);
        check(Math.abs(placed.position().x() - 500) < .001, "the empty anchor wins over a crowded one");

        // The reserve keeps the initial mutant/NPC share instead of always spawning the same role.
        Fake ratioFake = new Fake();
        SimulationRuntime ratio = runtime(ratioFake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("mutants", "mutant_dog", 0, 2), group("people", "project_y_novice", 60, 2))),
                plan(1, 4, reserve("reserve_mutants", "mutant_dog", 2, -500),
                        reserve("reserve_npc", "project_y_novice", 2, 500)), 4);
        tick(ratio, ORIGIN, 5);
        killGroup(ratio, "mutants");
        tick(ratio, ORIGIN, 1);
        check(firstReserve(ratio).template().startsWith("mutant_"), "the depleted mutant share is restored");

        // No candidate far enough from another squad means no reserve this cycle.
        Fake crowdedFake = new Fake();
        SimulationRuntime crowded = runtime(crowdedFake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("bait", "project_y_novice", 0, 2), group("watcher", "project_y_novice", 100, 2))),
                plan(1, 3, reserve("reserve_dogs", "mutant_dog", 3, 110, 120)), 5);
        tick(crowded, ORIGIN, 5);
        killGroup(crowded, "bait");
        tick(crowded, ORIGIN, 1);
        check(crowded.reinforcementsUsed() == 0, "a crowded area is not reinforced");

        // minTicks delays the very first reserve even if the population is already low.
        Fake delayFake = new Fake();
        ReinforcementPlan delayed = new ReinforcementPlan(1, 4, 200, 20, 500, .5, 1,
                100, 50, 1000, 50, List.of(reserve("reserve_dogs", "mutant_dog", 3, 500)));
        SimulationRuntime delayedRuntime = runtime(delayFake, new SimulationProfile(2, 16, 4, 192, 288, 0,
                        List.of(group("alpha", "project_y_novice", 0, 2))), delayed, 6);
        tick(delayedRuntime, ORIGIN, 5);
        killGroup(delayedRuntime, "alpha");
        tick(delayedRuntime, ORIGIN, 300);
        check(delayedRuntime.reinforcementsUsed() == 0, "minTicks protects the opening of the raid");
        tick(delayedRuntime, ORIGIN, 250);
        check(delayedRuntime.reinforcementsUsed() == 1, "the reserve becomes available after minTicks");

        // Plan and reserve validation.
        rejects(() -> new ReinforcementPlan(1, 4, 100, 20, 0, .5, 1, 100, 50, 1000, 50,
                List.of(reserve("reserve_dogs", "mutant_dog", 3, 500))), "cooldown below two hundred ticks is rejected");
        rejects(() -> new ReinforcementPlan(1, 4, 200, 20, 0, .5, 1, 100, 50, 1000, 50,
                List.of(reserve("same", "mutant_dog", 3, 500), reserve("same", "mutant_dog", 3, 600))),
                "duplicate reserve ids are rejected");
        rejects(() -> new ReinforcementPlan.Reserve("bad", "mutant_dog", Faction.NONE, "project_y:roam", .1, 40,
                List.of(ORIGIN), List.of(ORIGIN), 2, 2, "agroprom_t1", 1), "mutants cannot use loadout pools");
        rejects(() -> new ReinforcementPlan.Reserve("bad", "mutant_dog", Faction.NONE, "project_y:roam", .1, 40,
                List.of(ORIGIN), List.of(), 2, 2, "", 1), "a reserve needs an anchor");
        check(!ReinforcementPlan.NONE.enabled(), "an empty plan is disabled");

        System.out.println("Reinforcement reserve: " + checks
                + " checks passed; finite waves, density, role share, cooldown and caps (no game started).");
    }
}
