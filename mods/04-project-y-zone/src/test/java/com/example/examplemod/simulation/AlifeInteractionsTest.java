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
    private record Report(long tick, Position position) {}
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    private static final class Fake implements NpcAdapter {
        final Map<UUID, Snapshot> entities = new LinkedHashMap<>();
        final List<BodyView> materialized = new ArrayList<>();
        boolean deniedSecond, blocked, paused;
        final Set<UUID> deniedBodies = new HashSet<>();
        int noises, engagements;
        long now;
        boolean recordSounds;
        GunfireCadence cadence = GunfireCadence.automatic(600);
        final List<Report> reports = new ArrayList<>();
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
        @Override public void combatNoise(String template, String payload, Position position) {
            noises++;
            if (recordSounds) reports.add(new Report(now, position));
        }
        @Override public GunfireCadence combatCadence(String template, String payload) { return cadence; }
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
        checkGunfireRhythm();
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

    private static void checkGunfireRhythm() {
        Fake fake = new Fake(); fake.recordSounds = true;
        SimulationRuntime runtime = simulation(fake, 4, Faction.STALKER, Faction.BANDIT);
        // Initial grace period: all five shooters are still alive, with independently phased volleys.
        for (int i = 1; i <= 200; i++) { fake.now = i; runtime.tick(FAR); }
        Map<Position, List<Long>> shots = new LinkedHashMap<>();
        for (Report report : fake.reports)
            shots.computeIfAbsent(report.position(), key -> new ArrayList<>()).add(report.tick());
        check(shots.size() == 5, "each living shooter has a separate sound origin");
        check(fake.noises > 80, "virtual fight has volleys rather than sparse squad reports");
        Set<Long> starts = new HashSet<>(), pauses = new HashSet<>();
        int completeBursts = 0;
        for (List<Long> times : shots.values()) {
            starts.add(times.get(0));
            int run = 1;
            for (int i = 1; i < times.size(); i++) {
                long gap = times.get(i) - times.get(i - 1);
                check(gap >= 2, "600 rpm weapon cannot emit faster than its own cadence");
                if (gap == 2) run++;
                else {
                    check(gap >= 10 && gap <= 32, "burst has a bounded pause");
                    check(run >= 3 && run <= 6, "automatic bursts have three to six shots");
                    pauses.add(gap); completeBursts++; run = 1;
                }
            }
            check(run <= 6, "last volley never becomes an endless automatic loop");
        }
        check(completeBursts > 10 && pauses.size() > 2 && starts.size() > 1,
                "opposing fighters have staggered starts and varied burst pauses");

        // Deaths and battle completion cancel future reports; no queued client volley survives a handoff.
        for (int i = 201; i <= 900; i++) {
            Set<Position> livingOrigins = new HashSet<>();
            for (GroupView group : runtime.views()) for (int j = 0; j < group.members().size(); j++)
                if (group.members().get(j).alive()) livingOrigins.add(group.slots().get(j));
            int before = fake.reports.size();
            fake.now = i; runtime.tick(FAR);
            for (int j = before; j < fake.reports.size(); j++)
                check(livingOrigins.contains(fake.reports.get(j).position()), "dead shooters cannot finish a pending burst");
        }
        int noises = fake.noises;
        for (int i = 0; i < 100; i++) runtime.tick(FAR);
        check(fake.noises == noises, "finished fights have no pending shots");

        fake = new Fake(); fake.recordSounds = true; fake.cadence = GunfireCadence.single(60);
        runtime = simulation(fake, 4, Faction.STALKER, Faction.BANDIT);
        for (int i = 1; i <= 200; i++) { fake.now = i; runtime.tick(FAR); }
        Map<Position, Long> lastShot = new HashMap<>();
        for (Report report : fake.reports) {
            Long previous = lastShot.put(report.position(), report.tick());
            check(previous == null || report.tick() - previous >= 20, "slow single-shot weapons never play automatic volleys");
        }
        fake = new Fake(); fake.cadence = GunfireCadence.SILENT;
        runtime = simulation(fake, 4, Faction.STALKER, Faction.BANDIT);
        for (int i = 0; i < 200; i++) runtime.tick(FAR);
        check(fake.noises == 0, "members without gun audio are silent");

        // Cosmetic randomness must not consume the damage RNG or change wounds/deaths/loot.
        Fake first = new Fake(), second = new Fake();
        SimulationRuntime one = simulation(first, 17, Faction.STALKER, Faction.BANDIT);
        SimulationRuntime two = new SimulationRuntime(new SimulationProfile(2, 8, 2, 192, 288, 0,
                List.of(group("first", Faction.STALKER, 3, "strong", 0), group("second", Faction.BANDIT, 2, "weak", 20))),
                second, new BehaviorRegistry(), new Random(17), new Random(9001));
        for (int i = 0; i < 1000; i++) {
            one.tick(FAR); two.tick(FAR);
            List<String> a = one.views().stream().flatMap(g -> g.members().stream())
                    .map(m -> m.alive() + ":" + m.health() + ":" + m.payload()).toList();
            List<String> b = two.views().stream().flatMap(g -> g.members().stream())
                    .map(m -> m.alive() + ":" + m.health() + ":" + m.payload()).toList();
            check(a.equals(b), "audio variation cannot alter combat results or loot");
        }
    }
}
