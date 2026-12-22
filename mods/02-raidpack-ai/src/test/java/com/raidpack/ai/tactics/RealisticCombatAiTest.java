package com.raidpack.ai.tactics;

import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.DetectionRules;
import com.raidpack.ai.awareness.DetectionRules.DetectionMeter;
import com.raidpack.ai.awareness.DetectionRules.Environment;
import com.raidpack.ai.awareness.DetectionRules.Posture;
import com.raidpack.ai.awareness.DetectionRules.Sample;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure-Java verification of realistic NPC combat mechanics: FOV & light/weather
 * detection, rank reaction curves, weapon-class spacing, two-way suppression,
 * squad fire-and-maneuver, cover reservation, and wounded cover healing.
 */
public final class RealisticCombatAiTest {
    private static int checks;

    public static void main(String[] args) {
        run();
    }

    static void run() {
        checks = 0;
        testDetectionFovAndRidge();
        testDarknessAndWeather();
        testReactionAndAccuracy();
        testWeaponClasses();
        testSuppressionModel();
        testSquadFireAndManeuver();
        testExpandedCoverSearch();
        testFieldHealing();
        testCycleInterruptAndOverwatch();
        testSuppressiveMachineGunners();
        System.out.println("Realistic combat AI: " + checks + " checks passed (no game started).");
    }

    private static void testDetectionFovAndRidge() {
        // Behind the NPC at 25m must never be spotted visually.
        Sample behind = new Sample(25, 155, true, Posture.STANDING, false, true,
                false, false, SquadRank.VETERAN, false, 128, Environment.CLEAR_DAY);
        check(DetectionRules.fillRatePerSecond(behind) == 0.0, "NPC cannot see behind its back at 25m");

        // Direct FOV spots significantly faster than peripheral FOV.
        Sample front = new Sample(30, 10, true, Posture.STANDING, false, true,
                false, false, SquadRank.SKILLED, false, 128, Environment.CLEAR_DAY);
        Sample peripheral = new Sample(30, 85, true, Posture.STANDING, false, true,
                false, false, SquadRank.SKILLED, false, 128, Environment.CLEAR_DAY);
        check(DetectionRules.fillRatePerSecond(front) > DetectionRules.fillRatePerSecond(peripheral) * 1.8,
                "direct gaze detects faster than peripheral vision");

        // Head-only peek over a hill crest is slower than full silhouette and not instant, without making NPCs blind.
        Sample hillPeek = new Sample(45, 5, false, Posture.STANDING, false, false,
                false, false, SquadRank.SKILLED, false, 128, Environment.CLEAR_DAY);
        double peekRate = DetectionRules.fillRatePerSecond(hillPeek);
        check(peekRate > 0.30 && peekRate < 0.85,
                "peeking head over a ridge at 45m takes ~1.2-3 seconds, never instant and never blind");

        // Overcast dusk at 45m must still be detectable (regression from dusk hill screenshot).
        Environment dusk = new Environment(0.35, 0, false, false);
        Sample duskHill = new Sample(45, 10, true, Posture.STANDING, false, false,
                false, false, SquadRank.SKILLED, false, 128, dusk);
        check(DetectionRules.fillRatePerSecond(duskHill) >= 0.45,
                "standing player at 45m in overcast dusk is still spotted within ~2s");

        DetectionMeter meter = new DetectionMeter();
        Object player = new Object();
        double afterBriefPeek = meter.observe(player, hillPeek, 8, 8); // 0.4s peek
        check(afterBriefPeek < DetectionRules.DETECTED_THRESHOLD,
                "brief 0.4s ridge peek does not lock target immediately");
        for (int t = 12; t <= 120; t += 4) {
            meter.observe(player, hillPeek, 4, t);
        }
        check(meter.level(player) >= DetectionRules.DETECTED_THRESHOLD,
                "sustained exposure eventually completes detection");

        // Decay when hidden.
        double beforeDecay = meter.level(player);
        meter.decayUnseen(140, 20);
        check(meter.level(player) < beforeDecay, "unseen awareness decays over time");

        // Novice detects slower than Master.
        Sample novice = new Sample(25, 0, true, Posture.STANDING, false, true,
                false, false, SquadRank.NOVICE, false, 128, Environment.CLEAR_DAY);
        Sample master = new Sample(25, 0, true, Posture.STANDING, false, true,
                false, false, SquadRank.MASTER, false, 128, Environment.CLEAR_DAY);
        check(DetectionRules.fillRatePerSecond(master) > DetectionRules.fillRatePerSecond(novice) * 1.4,
                "master detects faster than novice");
    }

    private static void testDarknessAndWeather() {
        Environment day = Environment.CLEAR_DAY;
        Environment darkNight = new Environment(0.0, 0, false, false);
        Environment stormyNight = new Environment(0.0, 0, true, true);
        Environment litNight = new Environment(0.0, 14, false, false);

        double dayRange = DetectionRules.effectiveRange(day, Posture.STANDING, false, false, false, false, 128);
        double nightRange = DetectionRules.effectiveRange(darkNight, Posture.STANDING, false, false, false, false, 128);
        double stormRange = DetectionRules.effectiveRange(stormyNight, Posture.CROUCHING, false, false, false, false, 128);
        double litRange = DetectionRules.effectiveRange(litNight, Posture.STANDING, false, false, false, false, 128);

        check(nightRange < dayRange * 0.65, "dark night sharply reduces visual detection range");
        check(stormRange < nightRange * 0.72, "crouching in a stormy night reduces detection range further");
        check(litRange > nightRange * 1.4, "standing near a bright light source exposes the target at night");

        Sample silentNight = new Sample(30, 0, true, Posture.CROUCHING, false, false,
                false, false, SquadRank.SKILLED, false, 128, stormyNight);
        Sample firingNight = new Sample(30, 0, true, Posture.CROUCHING, false, false,
                true, false, SquadRank.SKILLED, false, 128, stormyNight);
        check(DetectionRules.fillRatePerSecond(firingNight) > DetectionRules.fillRatePerSecond(silentNight),
                "firing a weapon at night reveals the shooter faster");
    }

    private static void testReactionAndAccuracy() {
        int noviceSurprise = NpcCombatTiming.initialReactionTicks(SquadRank.NOVICE, true, 35, 0);
        int masterSurprise = NpcCombatTiming.initialReactionTicks(SquadRank.MASTER, true, 35, 0);
        int masterRepeeking = NpcCombatTiming.initialReactionTicks(SquadRank.MASTER, false, 20, 0);
        check(noviceSurprise >= 12, "novice needs a human reaction beat (~0.6s+) on surprise contact");
        check(masterSurprise >= 5 && masterSurprise < noviceSurprise, "master reacts faster than novice but still human");
        check(masterRepeeking < masterSurprise, "watching a known corner reacts faster than surprise");

        double firstShot = CombatAccuracy.deviationMultiplier(SquadRank.NOVICE, 0, true, false, false, 0.0, 0.0);
        double settled = CombatAccuracy.deviationMultiplier(SquadRank.NOVICE, 50, true, false, false, 0.0, 0.0);
        double moving = CombatAccuracy.deviationMultiplier(SquadRank.SKILLED, 40, false, true, false, 0.0, 0.0);
        double suppressed = CombatAccuracy.deviationMultiplier(SquadRank.SKILLED, 40, false, false, false, 0.85, 0.0);
        check(firstShot > settled * 2.0, "unexpected first shot is wider before settling");
        check(moving > settled * 2.2, "snap-firing while moving is significantly less accurate");
        check(suppressed > settled * 2.0, "heavy suppression degrades NPC accuracy");

        check(CombatAccuracy.aimAligned(0.0F, 0.0F, 0.0, 0.0, 10.0, 18.0), "facing +Z aligns with target at +Z");
        check(!CombatAccuracy.aimAligned(0.0F, 0.0F, 10.0, 0.0, 0.0, 18.0), "facing +Z rejects firing sideways at +X");
    }

    private static void testWeaponClasses() {
        check(WeaponClass.classify("shotgun", "tacz:m870") == WeaponClass.CLOSE, "shotgun classifies as CLOSE");
        check(WeaponClass.classify("smg", "tacz:mp5a5") == WeaponClass.CLOSE, "SMG classifies as CLOSE");
        check(WeaponClass.classify("rifle", "tacz:ak47") == WeaponClass.ASSAULT, "AK-47 classifies as ASSAULT");
        check(WeaponClass.classify("sniper", "tacz:ai_awp") == WeaponClass.LONG, "sniper classifies as LONG");
        check(WeaponClass.classify("rifle", "tacz:mk14") == WeaponClass.LONG, "MK14 DMR classifies as LONG");

        double close = WeaponClass.CLOSE.preferredRange(1.0, 0);
        double assault = WeaponClass.ASSAULT.preferredRange(1.0, 0);
        double longRange = WeaponClass.LONG.preferredRange(1.0, 0);
        check(close < assault && assault < longRange, "weapon preferred ranges order CLOSE < ASSAULT < LONG");
        check(NpcCombatTiming.forward(12.0, longRange, WeaponClass.LONG) < 0, "sniper backs off when rushed at 12m");
        check(NpcCombatTiming.forward(20.0, close, WeaponClass.CLOSE) > 0, "shotgun advances from 20m");
    }

    private static void testSuppressionModel() {
        SuppressionModel novice = new SuppressionModel();
        SuppressionModel master = new SuppressionModel();
        SuppressionModel zombie = new SuppressionModel();

        for (int i = 0; i < 4; i++) {
            novice.addNearMiss(0.8, SquadRank.NOVICE, false, i * 2);
            master.addNearMiss(0.8, SquadRank.MASTER, false, i * 2);
            zombie.addNearMiss(0.8, SquadRank.NOVICE, true, i * 2);
        }
        check(novice.pinned(), "sustained close near-misses pin a novice");
        check(master.level() < novice.level(), "master resists suppression better than novice");
        check(!zombie.underFire(), "zombified fighters barely react to suppression");
        check(novice.extraHideTicks(SquadRank.NOVICE) > 20, "pinned novice stays down behind cover longer");

        double beforeDecay = novice.level();
        for (int t = 0; t < 40; t++) novice.tick(SquadRank.NOVICE, true, false);
        check(novice.level() < beforeDecay, "suppression decays while in cover");
    }

    private static void testSquadFireAndManeuver() {
        SquadTactics squad = new SquadTactics();
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID b = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID c = UUID.fromString("00000000-0000-0000-0000-000000000003");

        List<SquadTactics.MemberSnapshot> members = List.of(
                new SquadTactics.MemberSnapshot(a, true, true, false, false, false, WeaponClass.CLOSE, 1.0, 0),
                new SquadTactics.MemberSnapshot(b, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0),
                new SquadTactics.MemberSnapshot(c, true, true, false, false, false, WeaponClass.LONG, 1.0, 0)
        );
        Map<UUID, SquadTactics.Directive> first = squad.assign(100, members);
        long movers = first.values().stream().filter(d -> d.role() == SquadTactics.Role.MANEUVER).count();
        long overwatch = first.values().stream().filter(d -> d.role() == SquadTactics.Role.OVERWATCH).count();
        check(movers == 1 && overwatch == 2, "3-man squad has 1 bounding and 2 on overwatch");
        check(first.get(a).role() == SquadTactics.Role.MANEUVER, "close-range fighter bounds first");
        check(first.get(b).shouldSuppress() && first.get(c).shouldSuppress(),
                "overwatch fighters suppress while ally bounds");
        check(first.get(a).sector() != first.get(b).sector(), "squadmates spread across distinct flank sectors");

        // Complete A's bound -> B should rotate into maneuver next.
        squad.completeManeuver(a);
        List<SquadTactics.MemberSnapshot> afterBound = List.of(
                new SquadTactics.MemberSnapshot(a, true, true, false, false, false, WeaponClass.CLOSE, 1.0, 150),
                new SquadTactics.MemberSnapshot(b, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0),
                new SquadTactics.MemberSnapshot(c, true, true, false, false, false, WeaponClass.LONG, 1.0, 0)
        );
        Map<UUID, SquadTactics.Directive> second = squad.assign(160, afterBound);
        check(second.get(b).role() == SquadTactics.Role.MANEUVER && second.get(a).role() == SquadTactics.Role.OVERWATCH,
                "roles rotate so the newly positioned fighter now covers the next mover");

        // Cover reservation prevents stacking.
        squad.reserveCover(a, 10.5, 20.5, 300);
        check(squad.isReservedByOther(b, 11.0, 21.0, 200), "ally cannot claim a cover spot reserved by teammate");
        check(!squad.isReservedByOther(a, 11.0, 21.0, 200), "fighter ignores its own cover reservation");
        check(!squad.isReservedByOther(b, 11.0, 21.0, 305), "expired cover reservation releases");
    }

    private static void testExpandedCoverSearch() {
        CoverSearch.World sideWall = new CoverSearch.World() {
            public int groundY(int x, int z) { return 64; }
            public boolean solid(int x, int y, int z) { return x == 3 && z >= 6 && z <= 9 && y >= 64 && y <= 66; }
            public boolean restricted(int x, int y, int z) { return false; }
            public boolean standable(int x, int y, int z) { return !solid(x, y, z) && !solid(x, y + 1, z); }
            public boolean los(double x, double y, double z, double tx, double ty, double tz) {
                for (int i = 0; i <= 120; i++) {
                    double t = i / 120.0;
                    if (solid((int) Math.floor(x + (tx - x) * t), (int) Math.floor(y + (ty - y) * t),
                            (int) Math.floor(z + (tz - z) * t))) return false;
                }
                return true;
            }
        };
        CoverSearch.Query query = new CoverSearch.Query(0.5, 64, 0.5, 25.5, 64, 7.5, 1.0, 0);
        check(CoverSearch.findShelter(query, sideWall) == null, "old 4-block shelter search misses cover 6+ blocks away");
        CoverSearch.Shelter found = CoverSearch.findTacticalShelter(query, sideWall, 9, 18.0, 1, null, null);
        check(found != null, "expanded 9-block tactical search finds the flank cover wall");
        CoverSearch.Shelter avoided = CoverSearch.findTacticalShelter(query, sideWall, 9, 18.0, 1,
                (x, z) -> Math.hypot(x - found.hidden().x(), z - found.hidden().z()) < 1.5, null);
        check(avoided != null && Math.hypot(avoided.hidden().x() - found.hidden().x(),
                avoided.hidden().z() - found.hidden().z()) >= 1.0,
                "ally reservation shifts teammate to another cover spot along the wall");
    }

    private static void testFieldHealing() {
        NpcFieldHealing healing = new NpcFieldHealing();
        check(!healing.wantsToHeal(0.80, SquadRank.SKILLED, false, true, 100), "healthy fighter does not heal");
        check(!healing.wantsToHeal(0.30, SquadRank.SKILLED, true, true, 100), "zombified fighter never heals");
        check(!healing.wantsToHeal(0.30, SquadRank.SKILLED, false, false, 100), "fighter without medkit cannot heal");
        check(healing.wantsToHeal(0.35, SquadRank.SKILLED, false, true, 100), "wounded fighter with medkit wants cover heal");

        check(healing.begin(100, NpcFieldHealing.HealKind.MEDKIT), "cover heal starts cleanly");
        check(healing.tick(120, false, false, 20.0) == NpcFieldHealing.TickResult.IN_PROGRESS, "heal stays in progress");
        check(healing.tick(130, true, false, 5.0) == NpcFieldHealing.TickResult.CANCELLED,
                "enemy rushing within 8m while exposed interrupts heal");
        check(!healing.active(), "cancelled heal clears active state");

        check(healing.begin(220, NpcFieldHealing.HealKind.ARMY_MEDKIT), "heal can retry after brief cooldown");
        check(healing.tick(285, false, false, 20.0) == NpcFieldHealing.TickResult.COMPLETED,
                "uninterrupted heal completes after duration");
        check(!healing.wantsToHeal(0.35, SquadRank.SKILLED, false, true, 300), "cooldown prevents back-to-back healing");
    }

    private static void testCycleInterruptAndOverwatch() {
        NpcCombatCycle cycle = new NpcCombatCycle();
        cycle.move();
        check(!cycle.canFire(), "moving blocks aimed fire");
        cycle.interruptToFire(100, 3);
        cycle.tick(103);
        check(cycle.canFire(), "interruptToFire breaks blind movement into immediate firing");

        cycle.burst(105);
        cycle.burst(108);
        cycle.holdOverwatch(120, 25);
        check(!cycle.decide(130) && cycle.canFire(), "holdOverwatch keeps covering lane open for bounding ally");

        cycle.arrive(200, true, 0);
        cycle.extendHide(210, 40);
        check(!cycle.decide(240) && cycle.decide(250), "extendHide keeps suppressed fighter behind cover longer");
    }

    private static void testSuppressiveMachineGunners() {
        for (int jitter = 0; jitter < 16; jitter++) {
            int aimed = NpcCombatTiming.burstShots(3, false, false, NpcCombatStyle.SUPPRESSIVE, jitter);
            int suppressing = NpcCombatTiming.burstShots(3, false, true, NpcCombatStyle.SUPPRESSIVE, jitter);
            int moving = NpcCombatTiming.burstShots(3, true, false, NpcCombatStyle.SUPPRESSIVE, jitter);
            int pause = NpcCombatTiming.burstPauseTicks(4, WeaponClass.ASSAULT, SquadRank.VETERAN,
                    true, NpcCombatStyle.SUPPRESSIVE, jitter);
            check(aimed >= 10 && aimed <= 16, "suppressive MG aimed burst is 10..16 rounds");
            check(suppressing >= 12 && suppressing <= 18, "suppressive MG cover burst is 12..18 rounds");
            check(moving >= 5 && moving <= 8, "suppressive MG moving burst stays aggressive");
            check(pause >= 1 && pause <= 2, "suppressive MG pauses only 1..2 ticks between bursts");
        }
        int stdPause = NpcCombatTiming.burstPauseTicks(4, WeaponClass.ASSAULT, SquadRank.VETERAN,
                true, NpcCombatStyle.STANDARD, 0);
        check(stdPause >= 3, "standard burst pause remains unchanged");

        double stdAim = CombatAccuracy.deviationMultiplier(SquadRank.VETERAN, 40, false, false,
                false, 0.0, 0.0, NpcCombatStyle.STANDARD);
        double mgAim = CombatAccuracy.deviationMultiplier(SquadRank.VETERAN, 40, false, false,
                false, 0.0, 0.0, NpcCombatStyle.SUPPRESSIVE);
        check(mgAim > stdAim * 1.5, "suppressive MG uses a wider saturation cone than precision rifles");

        SuppressionModel regular = new SuppressionModel();
        SuppressionModel heavyMg = new SuppressionModel();
        for (int i = 0; i < 4; i++) {
            regular.addNearMiss(0.8, SquadRank.VETERAN, false, false, i * 2);
            heavyMg.addNearMiss(0.8, SquadRank.VETERAN, false, true, i * 2);
        }
        check(heavyMg.level() < regular.level() * 0.55,
                "heavy exoskeleton suppressors resist incoming suppression much better");

        SquadTactics squad = new SquadTactics();
        UUID boss = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID g1 = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID g2 = UUID.fromString("00000000-0000-0000-0000-000000000012");
        UUID g3 = UUID.fromString("00000000-0000-0000-0000-000000000013");
        UUID g4 = UUID.fromString("00000000-0000-0000-0000-000000000014");
        List<SquadTactics.MemberSnapshot> crew = List.of(
                new SquadTactics.MemberSnapshot(boss, true, true, false, false, false, WeaponClass.LONG, 1.0, 0, false),
                new SquadTactics.MemberSnapshot(g1, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0, true),
                new SquadTactics.MemberSnapshot(g2, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0, true),
                new SquadTactics.MemberSnapshot(g3, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0, true),
                new SquadTactics.MemberSnapshot(g4, true, true, false, false, false, WeaponClass.ASSAULT, 1.0, 0, true)
        );
        Map<UUID, SquadTactics.Directive> orders = squad.assign(500, crew);
        check(orders.get(boss).role() == SquadTactics.Role.MANEUVER,
                "boss marksman stays free to maneuver while MG escort covers");
        for (UUID guard : List.of(g1, g2, g3, g4)) {
            check(orders.get(guard).role() == SquadTactics.Role.OVERWATCH
                    && orders.get(guard).shouldSuppress(),
                    "all four MG guards with LOS hold overwatch and continuously suppress");
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
