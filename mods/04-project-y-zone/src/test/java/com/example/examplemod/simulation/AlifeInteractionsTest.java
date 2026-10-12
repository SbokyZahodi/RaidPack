package com.example.examplemod.simulation;

import com.example.examplemod.simulation.api.*;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import com.example.examplemod.simulation.runtime.*;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Pure server model tests: no Minecraft world, client or game scenarios. */
public final class AlifeInteractionsTest {
    private static int checks;
    private static final Position FAR = new Position(1000, 70, 0);
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    private static final class Fake implements NpcAdapter {
        final Map<UUID, Snapshot> entities = new LinkedHashMap<>();
        final List<BodyView> materialized = new ArrayList<>();
        boolean deniedSecond, blocked, paused;
        final Set<UUID> deniedBodies = new HashSet<>();
        int noises, engagements;
        @Override public MemberSeed seed(String template, Faction faction) {
            return new MemberSeed(30, template.equals("strong") ? 5 : 2, "1");
        }
        @Override public Denial check(GroupView group, Position observer) {
            return deniedSecond && group.name().equals("second") ? Denial.VISIBLE : Denial.NONE;
        }
        @Override public UUID stage(Identity identity, String template, MemberView member, Position slot) {
            UUID entity = UUID.randomUUID(); entities.put(entity, new Snapshot(entity, slot, member.health(), member.payload())); return entity;
        }
        @Override public void activate(UUID entity) {}
        @Override public void remove(UUID entity) { entities.remove(entity); }
        @Override public Optional<Snapshot> snapshot(UUID entity) { return Optional.ofNullable(entities.get(entity)); }
        @Override public void move(UUID entity, Position target) {}
        @Override public boolean encounterPossible(Position first, Position second) { return !blocked; }
        @Override public void combatNoise(String template, String payload, Position position) { noises++; }
        @Override public boolean combatPaused() { return paused; }
        @Override public void engage(UUID first, UUID second) { engagements++; }
        @Override public LootTransfer loot(String recipient, String body) {
            int own = Integer.parseInt(recipient), remains = Integer.parseInt(body), moved = Math.min(4 - own, remains);
            return new LootTransfer(String.valueOf(own + moved), String.valueOf(remains - moved));
        }
        @Override public boolean materializeBody(BodyView body, Position observer) {
            if (deniedBodies.contains(body.id())) return false;
            materialized.add(body); return true;
        }
    }
    private static GroupSpec group(String name, Faction faction, int size, String template, double x) {
        List<Position> slots = new ArrayList<>();
        for (int i = 0; i < size; i++) slots.add(new Position(i * 2, 0, 0));
        Position position = new Position(x, 70, 0);
        return new GroupSpec(name, template, "project_y:roam", .1, 12000, position, slots,
                List.of(position, new Position(x, 70, 80)), Collections.nCopies(size, template), faction);
    }
    private static SimulationRuntime simulation(Fake fake, long seed, Faction first, Faction second) {
        return new SimulationRuntime(new SimulationProfile(2, 8, 2, 192, 288, 0,
                List.of(group("first", first, 3, "strong", 0), group("second", second, 2, "weak", 20))),
                fake, new BehaviorRegistry(), new Random(seed));
    }
    private static int lootTotal(SimulationRuntime runtime) {
        int total = 0;
        for (GroupView group : runtime.views()) for (MemberView member : group.members()) {
            if (member.alive()) total += Integer.parseInt(member.payload());
        }
        for (BodyView body : runtime.bodies()) total += Integer.parseInt(body.payload());
        return total;
    }
    public static void main(String[] args) {
        for (Faction a : List.of(Faction.STALKER, Faction.BANDIT, Faction.MILITARY)) {
            check(!a.hostileTo(a), "own faction is allied");
            for (Faction b : List.of(Faction.STALKER, Faction.BANDIT, Faction.MILITARY))
                check(a.hostileTo(b) == b.hostileTo(a), "human hostility is symmetric");
        }
        check(!Faction.STALKER.hostileTo(Faction.STALKER), "player and stalkers are allied");
        check(Faction.BANDIT.hostileTo(Faction.STALKER) && Faction.MILITARY.hostileTo(Faction.STALKER), "both hostile factions attack player");
        check(EncounterRules.hunts("mutant_cat", "mutant_tushkan", 1), "cat hunts weak prey");
        check(!EncounterRules.hunts("mutant_cat", "mutant_boar", 1), "healthy strong prey not selected");
        check(EncounterRules.hunts("mutant_cat", "mutant_boar", .2), "wounded strong prey becomes vulnerable");
        check(!EncounterRules.hunts("mutant_dog", "mutant_pseudodog", .1), "related canines are not prey");
        check(!EncounterRules.hunts("mutant_flesh", "mutant_tushkan", .1), "flesh does not hunt");
        Fake fake = new Fake(); SimulationRuntime runtime = simulation(fake, 4, Faction.STALKER, Faction.STALKER);
        for (int i = 0; i < 1000; i++) runtime.tick(FAR);
        check(runtime.views().stream().mapToLong(GroupView::living).sum() == 5 && fake.noises == 0, "allied squads roam without fighting");
        fake = new Fake(); fake.blocked = true; runtime = simulation(fake, 4, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 300; i++) runtime.tick(FAR);
        check(runtime.encounters().isEmpty() && fake.noises == 0, "terrain blocks contact");
        for (int seed = 0; seed < 100; seed++) {
            fake = new Fake(); runtime = simulation(fake, seed, Faction.STALKER, Faction.BANDIT);
            for (int i = 0; i < 1000; i++) {
                runtime.tick(FAR);
                check(lootTotal(runtime) == 5, "deaths and searches conserve finite loot");
            }
            check(runtime.encounters().isEmpty() && !runtime.bodies().isEmpty(), "battle has finite duration and leaves bodies");
            check(fake.entities.isEmpty() && fake.noises > 0, "virtual fight emits noise without entities");
            check(runtime.views().get(1).living() == 0, "larger better equipped squad has clear advantage");
            check(runtime.views().get(0).members().stream().anyMatch(m -> m.alive() && Integer.parseInt(m.payload()) > 1), "winner carries looted items");
        }
        // A player can arrive during the fight, with previous wounds and no further virtual damage.
        fake = new Fake(); runtime = simulation(fake, 5, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 270; i++) runtime.tick(FAR);
        List<Float> wounds = runtime.views().stream().flatMap(g -> g.members().stream()).filter(MemberView::alive).map(MemberView::health).toList();
        check(wounds.stream().anyMatch(h -> h < 30), "fight already inflicted wounds");
        runtime.tick(new Position(100, 70, 0));
        check(runtime.encounters().isEmpty() && fake.engagements > 0, "both sides hand off to real combat");
        check(fake.entities.values().stream().map(Snapshot::health).toList().equals(wounds), "first appearance preserves offline wounds");
        int noises = fake.noises;
        for (int i = 0; i < 100; i++) runtime.tick(new Position(100, 70, 0));
        check(fake.noises == noises, "real fight no longer emits virtual reports");
        // Failure of the second side must not expose half of a virtual battle or kill invisible actors.
        fake = new Fake(); fake.deniedSecond = true; runtime = simulation(fake, 5, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 270; i++) runtime.tick(FAR);
        List<Float> before = runtime.views().stream().flatMap(g -> g.members().stream()).map(MemberView::health).toList();
        for (int i = 0; i < 150; i++) runtime.tick(new Position(100, 70, 0));
        check(fake.entities.isEmpty(), "failed joint materialization rolls back first side");
        check(runtime.views().stream().flatMap(g -> g.members().stream()).map(MemberView::health).toList().equals(before), "denied observed battle causes no hidden damage");
        fake.deniedSecond = false;
        for (int i = 0; i < 101; i++) runtime.tick(new Position(100, 70, 0));
        check(runtime.encounters().isEmpty() && !fake.entities.isEmpty(), "joint handoff retries safely");
        fake = new Fake(); runtime = simulation(fake, 5, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 270; i++) runtime.tick(FAR);
        before = runtime.views().stream().flatMap(g -> g.members().stream()).map(MemberView::health).toList();
        noises = fake.noises; fake.paused = true;
        for (int i = 0; i < 300; i++) runtime.tick(FAR);
        check(fake.noises == noises && runtime.views().stream().flatMap(g -> g.members().stream()).map(MemberView::health).toList().equals(before),
                "blowout pause emits neither reports nor damage");
        fake.paused = false;
        for (int i = 0; i < 100; i++) runtime.tick(FAR);
        check(fake.noises > noises, "fight resumes after pause");
        // A pair of denied bodies must not starve the rest of the battlefield.
        fake = new Fake();
        runtime = new SimulationRuntime(new SimulationProfile(2, 8, 2, 192, 288, 0,
                List.of(group("first", Faction.STALKER, 3, "strong", 0), group("second", Faction.BANDIT, 4, "weak", 20))),
                fake, new BehaviorRegistry(), new Random(7));
        for (int i = 0; i < 1200; i++) runtime.tick(FAR);
        check(runtime.bodies().size() > 2, "multiple dead actors available for body scheduling");
        int queued = runtime.bodies().size();
        fake.deniedBodies.add(runtime.bodies().get(0).id()); fake.deniedBodies.add(runtime.bodies().get(1).id());
        for (int i = 0; i < 20; i++) runtime.tick(new Position(100, 70, 0));
        check(fake.materialized.size() == queued - 2 && runtime.bodies().size() == 2, "denied body retries leave budget for other bodies");
        // Body insertion transfers ownership once, even after repeated approach ticks.
        fake = new Fake(); runtime = simulation(fake, 4, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 1000; i++) runtime.tick(FAR);
        int bodies = runtime.bodies().size();
        for (int i = 0; i < 100; i++) runtime.tick(new Position(100, 70, 0));
        check(runtime.bodies().isEmpty() && fake.materialized.size() == bodies, "bodies materialize exactly once");
        runtime.finish(); runtime.tick(FAR);
        check(runtime.encounters().isEmpty() && runtime.bodies().isEmpty() && fake.entities.isEmpty(), "raid cleanup removes all simulation ownership");
        System.out.println("A-life interactions: " + checks + " checks passed (no game started).");
    }
}
