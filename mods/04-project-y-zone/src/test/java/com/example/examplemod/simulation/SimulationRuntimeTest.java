package com.example.examplemod.simulation;

import com.example.examplemod.simulation.api.NpcAdapter;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import com.example.examplemod.simulation.runtime.BehaviorRegistry;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Standalone Java checks. Deliberately does not load any Minecraft class. */
public final class SimulationRuntimeTest {
    private static int checks;
    private static final Position ORIGIN = new Position(0, 70, 0);
    private static final Position FAR = new Position(1000, 70, 0);
    private static final Position POI_A = new Position(60, 70, 0);
    private static final Position POI_B = new Position(-60, 70, 0);
    private static final List<Position> POIS = List.of(POI_A, POI_B);
    private static final class Fake implements NpcAdapter {
        final Map<UUID, Snapshot> entities = new LinkedHashMap<>();
        final List<String> templates = new ArrayList<>();
        final Set<String> unsupported = new HashSet<>();
        Denial denial = Denial.NONE;
        int creates, failAt = -1, activations, removals;
        boolean virtualization;
        boolean failCheck, failActivate;
        Runnable stageHook = () -> {};
        java.util.function.Predicate<Position> segmentOk = target -> true;
        java.util.function.Predicate<Position> restrictedGround = target -> false;
        @Override public void requireTemplate(String template) {
            if (unsupported.contains(template)) throw new IllegalArgumentException("unknown template");
        }
        @Override public boolean segmentPassable(Position from, Position to) { return segmentOk.test(to); }
        @Override public boolean restricted(Position target) { return restrictedGround.test(target); }
        @Override public Denial check(GroupView group, Position observer) {
            if (failCheck) throw new IllegalStateException("check failed");
            return denial;
        }
        @Override public UUID stage(Identity id, String template, MemberView member, Position slot) {
            if (++creates == failAt) throw new IllegalStateException("injected");
            UUID uuid = UUID.randomUUID();
            entities.put(uuid, new Snapshot(uuid, slot, member.health(), member.payload()));
            templates.add(template);
            stageHook.run();
            return uuid;
        }
        @Override public void activate(UUID id) { if (failActivate) throw new IllegalStateException("activate failed"); activations++; }
        @Override public void remove(UUID id) { entities.remove(id); removals++; }
        @Override public Optional<Snapshot> snapshot(UUID id) { return Optional.ofNullable(entities.get(id)); }
        @Override public void move(UUID id, Position target) {
            Snapshot snapshot = entities.get(id);
            if (snapshot != null) entities.put(id, new Snapshot(id, target, snapshot.health(), snapshot.payload()));
        }
        @Override public boolean supportsVirtualization() { return virtualization; }
        @Override public boolean canVirtualize(UUID id) { return true; }
    }
    private static GroupSpec spec(String behavior, long holdTicks, List<Position> pois, Position spawn) {
        return new GroupSpec("squad", "project_y_raid", behavior, 0.1, holdTicks,
                spawn, List.of(new Position(0, 0, 0), new Position(2, 0, 2)), pois);
    }
    private static SimulationRuntime runtime(Fake fake, String behavior) {
        return new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 0,
                List.of(spec(behavior, 40, POIS, ORIGIN))), fake, new BehaviorRegistry());
    }
    private static SimulationRuntime templateRuntime(Fake fake, String template) {
        return new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 0,
                List.of(new GroupSpec("pack", template, "project_y:roam", 0.1, 40, ORIGIN,
                        List.of(new Position(0, 0, 0), new Position(2, 0, 2)), POIS))), fake, new BehaviorRegistry());
    }
    private static double minPoiDistance(SimulationRuntime sim) {
        Position position = sim.views().get(0).position();
        return Math.min(position.distance(POI_A), position.distance(POI_B));
    }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static void rejects(Runnable action, String message) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException error) { rejected = true; }
        check(rejected, message);
    }
    public static void main(String[] args) {
        // Spawn distances are validated before the raid; population appears only on approach.
        Fake fake = new Fake(); SimulationRuntime sim = runtime(fake, "project_y:roam");
        check(sim.prepare(ORIGIN), "spawn distance accepted");
        check(fake.entities.isEmpty() && sim.bindings().isEmpty(), "preparation creates no NPCs");
        sim.tick(ORIGIN);
        check(fake.entities.size() == 2 && fake.activations == 2, "whole group activated on approach");
        var binding = sim.bindings().get(0);
        check(sim.accepts(binding.identity(), binding.entity()), "identity accepted");
        check(!sim.accepts(binding.identity(), UUID.randomUUID()), "duplicate UUID refused");
        check(sim.died(binding.identity(), binding.entity()), "death accepted");
        check(!sim.died(binding.identity(), binding.entity()), "duplicate death ignored");
        check(sim.views().get(0).living() == 1, "finite population after death");
        sim.finish(); int removes = fake.removals; sim.finish();
        check(fake.removals == removes && sim.bindings().isEmpty(), "idempotent finish");
        check(!sim.accepts(binding.identity(), binding.entity()), "finished identity rejected");

        fake = new Fake();
        SimulationRuntime strict = new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 300,
                List.of(spec("project_y:roam", 40, POIS, ORIGIN))), fake, new BehaviorRegistry());
        check(!strict.prepare(ORIGIN) && strict.finished(), "spawn too close to entry refuses raid");
        check(fake.entities.isEmpty(), "no NPCs after refused preparation");

        fake = new Fake(); fake.failAt = 2; sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.entities.isEmpty() && sim.bindings().isEmpty(), "partial creation rollback");
        check(!sim.finished() && sim.views().get(0).presence() == Presence.VIRTUAL, "group retries after rollback");
        fake.failAt = -1;
        for (int i = 0; i < 101; i++) sim.tick(ORIGIN);
        check(fake.entities.size() == 2, "backoff retry creates one group");

        fake = new Fake(); fake.failCheck = true; sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.creates == 0 && sim.views().get(0).denial() == Denial.ADAPTER_ERROR, "check exception reported");
        check(sim.lastError().contains("check failed"), "adapter error preserved for diagnosis");
        fake = new Fake(); fake.failActivate = true; sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.entities.isEmpty() && sim.views().get(0).denial() == Denial.ADAPTER_ERROR, "activation exception rolls back entire group");

        fake = new Fake(); fake.denial = Denial.VISIBLE; sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.creates == 0 && sim.views().get(0).position().equals(ORIGIN), "visible denial holds position");
        check(sim.views().get(0).denial() == Denial.VISIBLE, "typed denial");
        fake.denial = Denial.NONE;
        for (int i = 0; i < 101; i++) sim.tick(ORIGIN);
        check(fake.entities.size() == 2, "delayed retry creates one group");

        // Roaming: virtual travel to a point of interest, hold, then depart to another one.
        fake = new Fake(); sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        for (int i = 0; i < 590; i++) sim.tick(FAR);
        check(minPoiDistance(sim) < 5, "squad reaches a point of interest");
        check(fake.creates == 0, "distant simulation creates no entities");
        for (int i = 0; i < 30; i++) sim.tick(FAR);
        check(minPoiDistance(sim) < 0.001, "squad holds at the point");
        for (int i = 0; i < 90; i++) sim.tick(FAR);
        check(minPoiDistance(sim) > 2, "after the hold the squad departs to another point");
        sim.finish(); Position stopped = sim.views().get(0).position(); sim.tick(FAR);
        check(sim.views().get(0).position().equals(stopped), "no ticking after finish");

        fake = new Fake();
        SimulationRuntime single = new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 0,
                List.of(spec("project_y:roam", 40, List.of(POI_A), ORIGIN))), fake, new BehaviorRegistry());
        single.prepare(ORIGIN);
        for (int i = 0; i < 800; i++) single.tick(FAR);
        check(single.views().get(0).position().distance(POI_A) < 0.001, "single point keeps the squad anchored");

        fake = new Fake(); sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN); sim.tick(ORIGIN);
        UUID missing = sim.bindings().get(0).entity(); fake.entities.remove(missing);
        for (int i = 0; i < 700; i++) sim.tick(FAR);
        check(fake.creates == 2 && sim.views().get(0).living() == 2, "unloaded is neither dead nor replaced");

        fake = new Fake(); fake.virtualization = true;
        SimulationRuntime parked = new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 0,
                List.of(spec("project_y:roam", 12000, POIS, ORIGIN))), fake, new BehaviorRegistry());
        parked.prepare(ORIGIN); parked.tick(ORIGIN);
        UUID wounded = parked.bindings().get(0).entity();
        fake.entities.put(wounded, new Snapshot(wounded, ORIGIN, 7, "ammo=3"));
        for (int i = 0; i < 702; i++) parked.tick(FAR);
        check(fake.entities.isEmpty() && parked.views().get(0).presence() == Presence.VIRTUAL, "quiet group virtualized at anchor");
        for (int i = 0; i < 101; i++) parked.tick(POI_A);
        check(fake.entities.values().stream().anyMatch(s -> s.health() == 7 && s.payload().equals("ammo=3")),
                "state survives representation change");

        fake = new Fake(); sim = runtime(fake, "project_y:roam");
        SimulationRuntime cancelling = sim; fake.stageHook = cancelling::finish;
        sim.prepare(ORIGIN); sim.tick(ORIGIN);
        check(fake.entities.isEmpty() && sim.finished(), "finish during staging cancels operation");
        rejects(() -> runtime(new Fake(), "unknown"), "unknown task rejected");

        // Impassable straight routes are re-planned: the squad holds or picks another point.
        fake = new Fake(); fake.segmentOk = target -> target.distance(POI_A) > 1;
        SimulationRuntime detour = runtime(fake, "project_y:roam");
        detour.prepare(ORIGIN);
        for (int i = 0; i < 590; i++) detour.tick(FAR);
        check(detour.views().get(0).position().distance(POI_B) < 5, "blocked route to A re-plans onto B");
        check(detour.views().get(0).denial() == Denial.NONE, "re-planned route clears denial");

        fake = new Fake(); fake.segmentOk = target -> false;
        SimulationRuntime stuck = runtime(fake, "project_y:roam");
        stuck.prepare(ORIGIN);
        for (int i = 0; i < 100; i++) stuck.tick(FAR);
        check(stuck.views().get(0).position().equals(ORIGIN), "fully blocked map holds the squad");
        check(stuck.views().get(0).denial() == Denial.ROUTE_BLOCKED, "blocked route is reported as ROUTE_BLOCKED");
        check(fake.creates == 0, "blocked squad never materializes");

        // Protected ground (safe/extraction) ahead of the straight route: the squad
        // re-plans to another point instead of pinning at the boundary.
        fake = new Fake();
        fake.restrictedGround = target -> target.x() > 20 && target.x() < 40; // wall before POI_A at x=60
        SimulationRuntime reroute = runtime(fake, "project_y:roam");
        reroute.prepare(ORIGIN);
        boolean reachedB = false, enteredWall = false;
        for (int i = 0; i < 1400 && !reachedB; i++) {
            reroute.tick(FAR);
            Position at = reroute.views().get(0).position();
            if (at.x() > 20 && at.x() < 40) enteredWall = true;
            if (at.distance(POI_B) < 5) reachedB = true;
        }
        check(fake.creates == 0, "distant squad behind protected ground stays virtual");
        check(reachedB, "route into protected ground re-plans onto the open point");
        check(!enteredWall, "squad never stands inside protected ground");

        // The same hold is visible on the map: a lone point behind protected ground
        // pins just before it and reports RESTRICTED instead of a silent ОФЛАЙН.
        fake = new Fake(); fake.restrictedGround = target -> target.x() > 20 && target.x() < 40;
        SimulationRuntime pinned = new SimulationRuntime(new SimulationProfile(2, 4, 2, 192, 288, 0,
                List.of(spec("project_y:roam", 40, List.of(POI_A), ORIGIN))), fake, new BehaviorRegistry());
        pinned.prepare(ORIGIN);
        for (int i = 0; i < 400; i++) pinned.tick(FAR);
        check(pinned.views().get(0).position().x() <= 20.5, "squad holds before protected ground");
        check(pinned.views().get(0).denial() == Denial.RESTRICTED, "protected-ground hold reported as RESTRICTED");
        check(fake.creates == 0, "pinned squad never materializes while unobserved");

        // A squad whose next step is protected ground still materializes on approach:
        // activation is checked before the restricted hold, never after it.
        fake = new Fake(); fake.restrictedGround = target -> true;
        sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.entities.size() == 2 && fake.activations == 2, "approach activates despite restricted route");

        // A squad whose next step is protected ground still materializes on approach:
        // activation is checked before the restricted hold, never after it.
        fake = new Fake(); fake.restrictedGround = target -> true;
        sim = runtime(fake, "project_y:roam"); sim.prepare(ORIGIN);
        sim.tick(ORIGIN);
        check(fake.entities.size() == 2 && fake.activations == 2, "approach activates despite restricted route");
        // Mutant packs share the squad protocol; unknown mutant kinds fail before the raid starts.
        Fake unknownMutant = new Fake(); unknownMutant.unsupported.add("mutant_wolf");
        rejects(() -> templateRuntime(unknownMutant, "mutant_wolf"), "unknown mutant template rejected at construction");
        Fake pack = new Fake(); SimulationRuntime mutants = templateRuntime(pack, "mutant_dog");
        check(mutants.prepare(ORIGIN), "mutant pack prepared");
        mutants.tick(ORIGIN);
        check(pack.entities.size() == 2 && pack.activations == 2, "mutant pack materializes like a squad");
        check(pack.templates.stream().allMatch(t -> t.equals("mutant_dog")), "mutant template reaches the adapter");
        check(mutants.bindings().size() == 2, "mutant pack members are runtime bindings");
        mutants.finish();
        check(pack.entities.isEmpty(), "raid finish removes mutants");
        rejects(() -> new SimulationProfile(1, 4, 2, 192, 288, 0, List.of()), "old profile version rejected");
        check(new SimulationProfile(2, 96, 4, 192, 288, 128, List.of()).maxActive() == 96,
                "expanded raid budget is accepted");
        rejects(() -> new SimulationProfile(2, 129, 4, 192, 288, 128, List.of()),
                "expanded budget retains a finite upper bound");
        rejects(() -> new SimulationProfile(2, 1, 2, 192, 288, 0, List.of(spec("project_y:roam", 40, POIS, ORIGIN))),
                "population budget validated");
        rejects(() -> new Position(Double.NaN, 0, 0), "nonfinite coordinate rejected");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", 0.1, 40, ORIGIN,
                List.of(new Position(1, 0, 0), new Position(0, 0, 0)), POIS), "leader slot must be the group origin");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", 0.1, 40, ORIGIN,
                List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(2, 0, 2)), POIS), "duplicate slots rejected");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", 0.1, 40, ORIGIN,
                List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                        new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                        new Position(0, 0, 6), new Position(2, 0, 6), new Position(-2, 0, 6)),
                POIS), "nine slots rejected");
        GroupSpec eight = new GroupSpec("eight", "x", "project_y:roam", 0.1, 40, ORIGIN,
                List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                        new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                        new Position(0, 0, 6), new Position(2, 0, 6)),
                POIS);
        check(eight.slots().size() == 8, "eight slots accepted for a large pack");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", 0.1, 40, ORIGIN,
                List.of(new Position(0, 0, 0)), List.of()), "points of interest required");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", 0.1, -1, ORIGIN,
                List.of(new Position(0, 0, 0)), POIS), "negative hold rejected");

        // Equipment is resolved before activation, so retries and virtualization never reroll rare gear.
        Fake equipped = new Fake(); equipped.failAt = 2; equipped.virtualization = true;
        GroupSpec mixed = new GroupSpec("mixed", "project_y_novice", "project_y:roam", .1, 12000,
                ORIGIN, List.of(new Position(0,0,0),new Position(2,0,2)), List.of(ORIGIN),
                List.of("project_y_novice","project_y_veteran_light"));
        SimulationRuntime stable = new SimulationRuntime(new SimulationProfile(2,4,2,192,288,0,List.of(mixed)),equipped,new BehaviorRegistry());
        stable.prepare(ORIGIN); stable.tick(ORIGIN);
        equipped.failAt = -1;
        for(int i=0;i<101;i++)stable.tick(ORIGIN);
        check(equipped.templates.equals(List.of("project_y_novice","project_y_novice","project_y_veteran_light")),
                "failed materialization retries the same prepared member loadouts");
        for(int i=0;i<702;i++)stable.tick(FAR);
        check(stable.views().get(0).presence()==Presence.VIRTUAL,"equipped group virtualized at local anchor");
        for(int i=0;i<101;i++)stable.tick(ORIGIN);
        check(equipped.templates.subList(equipped.templates.size()-2,equipped.templates.size())
                .equals(mixed.memberTemplates()),"equipment survives representation changes");
        Fake invalidLoadout = new Fake(); invalidLoadout.unsupported.add("project_y_veteran_light");
        rejects(() -> new SimulationRuntime(new SimulationProfile(2,4,2,192,288,0,List.of(mixed)),invalidLoadout,new BehaviorRegistry()),
                "every prepared member template is validated before the raid");
        rejects(() -> new GroupSpec("bad", "x", "project_y:roam", .1,40,ORIGIN,
                List.of(new Position(0,0,0)),POIS,List.of("mutant_dog")), "mixed body types refused");
        Fake blockedApproach = new Fake(); blockedApproach.segmentOk = target -> false;
        SimulationRuntime present = runtime(blockedApproach,"project_y:roam");
        present.prepare(ORIGIN); present.tick(ORIGIN);
        check(blockedApproach.entities.size()==2,"blocked routes do not hide safe residents when approached");
        System.out.println("Simulation protocol: " + checks + " checks passed (no Minecraft started).");
    }
}
