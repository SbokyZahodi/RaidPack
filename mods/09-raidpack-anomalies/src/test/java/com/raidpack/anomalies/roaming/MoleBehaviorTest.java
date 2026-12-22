package com.raidpack.anomalies.roaming;

import com.raidpack.client.roaming.MoleVisual;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Framework-free deterministic regression test for <b>Крот (Mole)</b>:
 * footstep sensing on soft earth vs total blindness on stone/planks/roof/still/Shift-sneak,
 * detection radius scaling (sprint vs walk vs silent crouch), freeze-to-evade lifecycle
 * (PATROL -> TELEGRAPH -> HUNT -> SEARCH churn -> SUBSIDE -> COOLDOWN -> PATROL),
 * fast rush faster than sprint, trampoline launch and full recharge ignoring footsteps,
 * hard-cover barrier stopping, earth-wave ERUPT strike, mound height curves,
 * and moving 3D audio loop modulation.
 */
public final class MoleBehaviorTest {
    private MoleBehaviorTest() {
    }

    public static void main(String[] args) {
        testFootstepSensingAndBlindness();
        testDetectionRadiusScaling();
        testTrampolineLaunchAndShiftSafety();
        testFreezeToEvadeLifecycle();
        testHardCoverBarrierStopsHunt();
        testCatchTriggersEruptStrike();
        testMoundHeightProfilePerPhase();
        testAudioLoopModulation();
        System.out.println("MoleBehaviorTest: all Mole sensing, Shift-silence, fast rush, trampoline erupt, recharge, freeze-evade, hard-cover, mound, and audio checks passed.");
    }

    private static PlayerMovementTracker.PlayerMotion motion(double speed, boolean onGround,
                                                             boolean sprinting, boolean crouching,
                                                             boolean justLanded,
                                                             RoamingAnomalyPhysics.SurfaceKind surface) {
        float sig = PlayerMovementTracker.computeFootstepSignal(
                speed, onGround, sprinting, crouching, justLanded, surface);
        return new PlayerMovementTracker.PlayerMotion(
                speed, 0.0D, onGround, sprinting, crouching, justLanded, surface, sig);
    }

    private static RoamingAnomalyInstance newMole(Vec3 start) {
        RoamingAnomalyInstance inst = new RoamingAnomalyInstance(
                101, RoamingAnomalyType.MOLE, "minecraft:overworld", "",
                start, 32.0D, 424242L, true, Long.MAX_VALUE);
        MoleBehavior.initInstance(inst);
        return inst;
    }

    private static final class MockWorld implements MoleBehavior.SimulationWorld {
        final List<MoleBehavior.TargetReading> targets = new ArrayList<>();
        final List<RoamingEventKind> events = new ArrayList<>();
        final List<String> sounds = new ArrayList<>();
        int strikeCount;
        BiPredicate<Double, Double> softPredicate = (x, z) -> true;
        private double rngState = 0.37D;

        @Override
        public boolean isSoftGround(double x, double z, double refY) {
            return softPredicate.test(x, z);
        }

        @Override
        public boolean insideBoundary(String boundaryId, double x, double z) {
            return true;
        }

        @Override
        public RoamingAnomalyPhysics.CollisionResult moveHorizontal(Vec3 pos, Vec3 velocity, double radius) {
            Vec3 next = new Vec3(pos.x + velocity.x, 64.05D, pos.z + velocity.z);
            return new RoamingAnomalyPhysics.CollisionResult(next, velocity, false, Vec3.ZERO, null);
        }

        @Override
        public List<MoleBehavior.TargetReading> targets() {
            return targets;
        }

        @Override
        public MoleBehavior.TargetReading findTarget(UUID uuid) {
            for (MoleBehavior.TargetReading t : targets) {
                if (t.uuid().equals(uuid)) {
                    return t;
                }
            }
            return null;
        }

        @Override
        public void applyEruptStrike(MoleBehavior.TargetReading victim, Vec3 pushDir) {
            strikeCount++;
        }

        @Override
        public void emitEvent(RoamingEventKind kind, Vec3 pos, Vec3 dir, float strength) {
            events.add(kind);
        }

        @Override
        public void playSound(Vec3 pos, String soundId, float volume, float pitch) {
            sounds.add(soundId);
        }

        @Override
        public void spawnParticles(String particleId, Vec3 pos, int count,
                                   double dx, double dy, double dz, double speed) {
        }

        @Override
        public double nextRandom() {
            rngState = (rngState + 0.29D) % 1.0D;
            return rngState;
        }
    }

    private static void step(RoamingAnomalyInstance inst, MockWorld world) {
        inst.advancePhaseTick();
        MoleBehavior.tickSimulated(inst, world);
    }

    private static void testFootstepSensingAndBlindness() {
        var stillSoft = motion(0.0D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var sprintStone = motion(0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.HARD_COVER);
        var airOverDirt = motion(0.28D, false, true, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var liquidMove = motion(0.18D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.LIQUID);

        check(MoleBehavior.effectiveFootstepSignal(stillSoft) == 0.0F, "standing still on dirt must be 0");
        check(MoleBehavior.effectiveFootstepSignal(sprintStone) == 0.0F, "sprinting on hard cover must be 0");
        check(MoleBehavior.effectiveFootstepSignal(airOverDirt) == 0.0F, "airborne must be 0");
        check(MoleBehavior.effectiveFootstepSignal(liquidMove) == 0.0F, "liquid must be 0");

        check(MoleBehavior.detectionRangeForMotion(stillSoft) == 0.0D, "still range must be 0");
        check(MoleBehavior.detectionRangeForMotion(sprintStone) == 0.0D, "stone/planks/roof range must be 0");
        check(MoleBehavior.detectionRangeForMotion(airOverDirt) == 0.0D, "airborne range must be 0");

        // Even with a lingering non-zero smoothed signal, stepping onto HARD_COVER must immediately blind Mole.
        var lingeringOnStone = new PlayerMovementTracker.PlayerMotion(
                0.22D, 0.0D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.HARD_COVER, 0.85F);
        check(MoleBehavior.effectiveFootstepSignal(lingeringOnStone) == 0.0F,
                "HARD_COVER must immediately cut footstep signal to 0");
        check(MoleBehavior.detectionRangeForMotion(lingeringOnStone) == 0.0D,
                "HARD_COVER must immediately give 0 detection radius");

        // Live tick check: Mole must stay peacefully in PATROL when player sprints 3 blocks away on stone/planks/roof
        // or stands motionless 3 blocks away on soft earth.
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        UUID playerId = UUID.randomUUID();
        world.targets.add(new MoleBehavior.TargetReading(playerId, 1, new Vec3(3.0D, 64.0D, 0.0D), sprintStone, false));
        for (int t = 0; t < 25; t++) {
            step(mole, world);
            check(mole.phase() == RoamingPhase.PATROL, "Mole must ignore sprinting player on stone/planks/roof");
        }
        world.targets.set(0, new MoleBehavior.TargetReading(playerId, 1, new Vec3(3.0D, 64.0D, 0.0D), stillSoft, true));
        for (int t = 0; t < 25; t++) {
            step(mole, world);
            check(mole.phase() == RoamingPhase.PATROL, "Mole must ignore frozen player on soft earth");
        }
    }

    private static void testDetectionRadiusScaling() {
        var crouchDirt = motion(0.065D, true, false, true, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var walkDirt = motion(0.215D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var sprintDirt = motion(0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var landDirt = motion(0.0D, true, false, false, true, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);

        double rCrouch = MoleBehavior.detectionRangeForMotion(crouchDirt);
        double rWalk = MoleBehavior.detectionRangeForMotion(walkDirt);
        double rSprint = MoleBehavior.detectionRangeForMotion(sprintDirt);
        double rLand = MoleBehavior.detectionRangeForMotion(landDirt);

        check(rCrouch == 0.0D, "Shift-sneak must be silent to Mole with 0 range, got " + rCrouch);
        check(rWalk >= 14.0D && rWalk <= 16.5D, "walk range should be ~15 blocks, got " + rWalk);
        check(rSprint >= 20.5D && rSprint <= 22.0D, "sprint range should be ~22 blocks, got " + rSprint);
        check(rLand >= 21.5D && rLand <= 22.0D, "landing range should reach ~22 blocks, got " + rLand);
        check(rSprint > rWalk && rWalk > rCrouch, "range must scale sprint > walk > silent crouch");

        // Verify at 19 blocks distance: walking is out of range, sprinting immediately triggers TELEGRAPH!
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        UUID pid = UUID.randomUUID();
        world.targets.add(new MoleBehavior.TargetReading(pid, 2, new Vec3(19.0D, 64.0D, 0.0D), walkDirt, true));
        for (int i = 0; i < 6; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.PATROL, "walking at 19 blocks must not trigger Mole");

        world.targets.set(0, new MoleBehavior.TargetReading(pid, 2, new Vec3(19.0D, 64.0D, 0.0D), sprintDirt, true));
        step(mole, world);
        check(mole.phase() == RoamingPhase.TELEGRAPH, "sprinting at 19 blocks must trigger TELEGRAPH");

        // Verify hunt speed scales slightly faster for sprinting vs walking.
        double walkHuntSpeed = MoleBehavior.huntSpeedForSignal(walkDirt.footstepSignal(), false);
        double sprintHuntSpeed = MoleBehavior.huntSpeedForSignal(sprintDirt.footstepSignal(), true);
        check(walkHuntSpeed >= 0.42D && walkHuntSpeed <= 0.435D, "walk hunt speed unexpected: " + walkHuntSpeed);
        check(sprintHuntSpeed > walkHuntSpeed && sprintHuntSpeed <= MoleBehavior.HUNT_MAX_SPEED
                        && sprintHuntSpeed >= 0.435D,
                "sprint hunt speed must exceed walk hunt speed: " + sprintHuntSpeed + " vs " + walkHuntSpeed);
        check(MoleBehavior.huntSpeedForSignal(1.0F, true) > 0.2806D,
                "Mole rush speed must exceed vanilla sprint (~0.2806 b/t)");
        check(MoleBehavior.huntSpeedForSignal(0.0F, false) >= 0.39D,
                "Even the slowest HUNT speed must be a fast rush");
    }

    private static void testTrampolineLaunchAndShiftSafety() {
        var soft = RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH;
        Vec3 launch = MoleBehavior.eruptLaunchVector(new Vec3(1.0D, 0.0D, 0.0D));
        check(launch.y == MoleBehavior.ERUPT_LAUNCH_UP, "trampoline launch must be vertical, got " + launch);
        check(Math.abs(launch.x) <= MoleBehavior.ERUPT_LAUNCH_SIDE + 1.0E-9D && launch.z == 0.0D,
                "trampoline launch must have only a small sideways component, got " + launch);
        check(launch.y > Math.hypot(launch.x, launch.z) * 4.0D,
                "trampoline launch must dominate over horizontal throw, got " + launch);

        Vec3 diag = MoleBehavior.eruptLaunchVector(new Vec3(3.0D, 1.0D, 4.0D));
        check(diag.y == MoleBehavior.ERUPT_LAUNCH_UP, "vertical launch must not depend on pushDir");
        check(Math.abs(Math.hypot(diag.x, diag.z) - MoleBehavior.ERUPT_LAUNCH_SIDE) < 1.0E-6D,
                "sideways launch must stay small on diagonal pushes, got " + diag);

        // Shift-sneak (crouching) is silent whether moving or landing, even with lingering smoothed signal.
        var sneakMove = motion(0.065D, true, false, true, false, soft);
        var sneakLand = motion(0.0D, true, false, true, true, soft);
        var lingeringSneak = new PlayerMovementTracker.PlayerMotion(
                0.065D, 0.0D, true, false, true, false, soft, 0.95F);
        check(MoleBehavior.effectiveFootstepSignal(sneakMove) == 0.0F, "sneak-walking must be silent");
        check(MoleBehavior.effectiveFootstepSignal(sneakLand) == 0.0F, "crouch-landing must be silent");
        check(MoleBehavior.effectiveFootstepSignal(lingeringSneak) == 0.0F,
                "crouching must immediately zero lingering footstep signal");
        check(MoleBehavior.detectionRangeForMotion(sneakMove) == 0.0D, "sneak range must be 0");
        check(MoleBehavior.detectionRangeForMotion(sneakLand) == 0.0D, "crouch-landing range must be 0");

        // Live tick: a player sneaking 3 blocks away on soft earth must never trigger the Mole.
        RoamingAnomalyInstance sneakingMole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld sneakWorld = new MockWorld();
        UUID sneakPid = UUID.randomUUID();
        sneakWorld.targets.add(new MoleBehavior.TargetReading(
                sneakPid, 7, new Vec3(3.0D, 64.0D, 0.0D), sneakMove, true));
        for (int i = 0; i < 25; i++) {
            step(sneakingMole, sneakWorld);
            check(sneakingMole.phase() == RoamingPhase.PATROL,
                    "Mole must ignore Shift-sneaking player on soft earth, got " + sneakingMole.phase());
        }

        // Live tick: a player who was sprinting but now sneaks must lose the lock within 8 ticks.
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        UUID pid = UUID.randomUUID();
        var sprintDirt = motion(0.28D, true, true, false, false, soft);
        world.targets.add(new MoleBehavior.TargetReading(pid, 8, new Vec3(12.0D, 64.0D, 0.0D), sprintDirt, true));
        step(mole, world);
        check(mole.phase() == RoamingPhase.TELEGRAPH, "sprinting player must trigger Mole");
        for (int i = 0; i < MoleBehavior.TELEGRAPH_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.HUNT, "expected HUNT after telegraph");
        world.targets.set(0, new MoleBehavior.TargetReading(pid, 8, new Vec3(12.0D, 64.0D, 0.0D), sneakMove, true));
        for (int i = 0; i < MoleBehavior.FREEZE_LOSE_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.SEARCH,
                "Shift-sneaking must make Mole lose the lock within 8 ticks, got " + mole.phase());
    }

    private static void testFreezeToEvadeLifecycle() {
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        UUID pid = UUID.randomUUID();
        var walkDirt = motion(0.215D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var stillDirt = motion(0.0D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);

        // Player walks 12 blocks away on soft earth -> triggers TELEGRAPH.
        world.targets.add(new MoleBehavior.TargetReading(pid, 3, new Vec3(12.0D, 64.0D, 0.0D), walkDirt, true));
        step(mole, world);
        check(mole.phase() == RoamingPhase.TELEGRAPH, "must enter TELEGRAPH on soft-earth footsteps");
        check(world.events.contains(RoamingEventKind.TELEGRAPH_PULSE), "must emit TELEGRAPH_PULSE");
        check(world.sounds.contains("predator_mole_telegraph"), "must play predator_mole_telegraph");

        // Advance through TELEGRAPH -> HUNT.
        for (int i = 0; i < MoleBehavior.TELEGRAPH_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.HUNT, "must enter HUNT after telegraph completes");
        for (int i = 0; i < 10; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.HUNT, "should still be hunting moving player");
        check(mole.secondaryMetric() > 0.85F, "mound must surge tall during HUNT, got " + mole.secondaryMetric());

        // Player freezes in place! Within FREEZE_LOSE_TICKS (8 ticks), Mole must drop lock -> SEARCH.
        world.targets.set(0, new MoleBehavior.TargetReading(pid, 3, new Vec3(12.0D, 64.0D, 0.0D), stillDirt, true));
        for (int i = 0; i < MoleBehavior.FREEZE_LOSE_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.SEARCH,
                "Mole must transition into SEARCH after 8 silent ticks, got " + mole.phase());
        check(mole.auxCounter() == 1, "SEARCH must begin in soil-churning state (auxCounter == 1)");
        check(mole.vel().lengthSqr() < 1.0E-6D, "Mole must halt forward movement in SEARCH");

        // Churn for SEARCH_CHURN_TICKS, then subside.
        for (int i = 0; i < MoleBehavior.SEARCH_CHURN_TICKS; i++) {
            step(mole, world);
        }
        check(world.events.contains(RoamingEventKind.SUBSIDE), "SEARCH must emit SUBSIDE after churning");
        check(world.sounds.contains("predator_mole_subside"), "SEARCH must play predator_mole_subside");
        check(mole.auxCounter() == 0, "auxCounter must clear to 0 once subsiding starts");

        // Complete SEARCH -> mound height subsides toward ~0.15 -> transitions into COOLDOWN.
        for (int i = MoleBehavior.SEARCH_CHURN_TICKS; i < MoleBehavior.SEARCH_TOTAL_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.COOLDOWN,
                "Mole must enter COOLDOWN after SEARCH finishes, got " + mole.phase());
        check(mole.secondaryMetric() < 0.24F,
                "Mound must visibly subside near 0.15 by end of SEARCH, got " + mole.secondaryMetric());
        check(mole.targetUuid() == null, "target must clear upon entering COOLDOWN");

        // Complete COOLDOWN -> returns cleanly to PATROL.
        for (int i = 0; i < MoleBehavior.COOLDOWN_AFTER_SEARCH_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.PATROL, "Mole must return to PATROL after COOLDOWN");
    }

    private static void testHardCoverBarrierStopsHunt() {
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        // Hard cover (stone/asphalt/porch) starts at x >= 7.0.
        world.softPredicate = (x, z) -> x < 7.0D;

        UUID pid = UUID.randomUUID();
        var walkDirt = motion(0.215D, true, false, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);
        var sprintStone = motion(0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.HARD_COVER);

        // Trigger HUNT while player is at x = 6.2 on dirt.
        world.targets.add(new MoleBehavior.TargetReading(pid, 4, new Vec3(6.2D, 64.0D, 0.0D), walkDirt, true));
        step(mole, world);
        for (int i = 0; i < MoleBehavior.TELEGRAPH_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.HUNT, "expected HUNT");

        // Player steps onto hard cover at x = 8.5.
        world.targets.set(0, new MoleBehavior.TargetReading(pid, 4, new Vec3(8.5D, 64.0D, 0.0D), sprintStone, false));
        for (int i = 0; i < 20; i++) {
            step(mole, world);
            check(mole.pos().x < 7.0D, "Mole must NEVER plow onto hard cover! pos.x=" + mole.pos().x);
        }
        check(mole.phase() == RoamingPhase.SEARCH || mole.phase() == RoamingPhase.COOLDOWN,
                "Mole must lose lock and enter SEARCH at hard cover edge, got " + mole.phase());
        check(world.strikeCount == 0, "Player safely on hard cover must NOT be struck");
    }

    private static void testCatchTriggersEruptStrike() {
        RoamingAnomalyInstance mole = newMole(new Vec3(0.0D, 64.05D, 0.0D));
        MockWorld world = new MockWorld();
        UUID pid = UUID.randomUUID();
        var sprintDirt = motion(0.28D, true, true, false, false, RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH);

        // Player keeps running on soft earth right in front of the Mole.
        world.targets.add(new MoleBehavior.TargetReading(pid, 5, new Vec3(3.5D, 64.0D, 0.0D), sprintDirt, true));
        for (int i = 0; i < 45; i++) {
            step(mole, world);
            if (world.strikeCount > 0) {
                break;
            }
        }
        check(world.strikeCount == 1, "Mole must execute earth-wave strike when catching moving victim on soft earth");
        check(world.events.contains(RoamingEventKind.ERUPT), "Strike must emit ERUPT event");
        check(world.sounds.contains("predator_mole_erupt"), "Strike must play predator_mole_erupt");
        check(mole.phase() == RoamingPhase.STRIKE, "Mole must enter brief STRIKE phase");

        for (int i = 0; i < MoleBehavior.STRIKE_TICKS; i++) {
            step(mole, world);
        }
        check(mole.phase() == RoamingPhase.COOLDOWN, "Mole must subside into COOLDOWN after STRIKE");
        check(world.events.contains(RoamingEventKind.SUBSIDE), "Post-strike must emit SUBSIDE");

        // Recharge lasts four seconds and ignores even loud footsteps right next to the Mole.
        check(MoleBehavior.COOLDOWN_AFTER_STRIKE_TICKS == 80, "Post-strike recharge must be 80 ticks (4 s)");
        for (int i = 0; i < MoleBehavior.COOLDOWN_AFTER_STRIKE_TICKS - 1; i++) {
            step(mole, world);
            check(mole.phase() == RoamingPhase.COOLDOWN,
                    "Recharging Mole must ignore footsteps until recharge ends (tick " + i + "), got " + mole.phase());
            check(world.strikeCount == 1, "Recharging Mole must not strike again");
        }
        step(mole, world);
        check(mole.phase() == RoamingPhase.PATROL,
                "Mole must return to PATROL after full recharge, got " + mole.phase());
    }

    private static void testMoundHeightProfilePerPhase() {
        float patrol = MoleBehavior.targetMoundHeight(RoamingPhase.PATROL, 10, 0.0F);
        float telegraphEnd = MoleBehavior.targetMoundHeight(RoamingPhase.TELEGRAPH, MoleBehavior.TELEGRAPH_TICKS, 0.85F);
        float hunt = MoleBehavior.targetMoundHeight(RoamingPhase.HUNT, 20, 1.0F);
        float searchChurn = MoleBehavior.targetMoundHeight(RoamingPhase.SEARCH, 10, 0.0F);
        float searchSubsided = MoleBehavior.targetMoundHeight(RoamingPhase.SEARCH, MoleBehavior.SEARCH_TOTAL_TICKS, 0.0F);
        float cooldown = MoleBehavior.targetMoundHeight(RoamingPhase.COOLDOWN, 40, 0.0F);

        check(patrol >= 0.30F && patrol <= 0.40F, "PATROL mound should be ~0.35, got " + patrol);
        check(telegraphEnd >= 0.72F && telegraphEnd <= 0.82F, "TELEGRAPH peak should be ~0.78, got " + telegraphEnd);
        check(hunt >= 0.98F && hunt <= 1.0F, "HUNT mound should surge to ~1.0, got " + hunt);
        check(searchChurn >= 0.54F && searchChurn <= 0.75F, "SEARCH churn mound unexpected: " + searchChurn);
        check(Math.abs(searchSubsided - MoleBehavior.MOUND_SUBSIDED) < 0.02F,
                "SEARCH subsided mound must drop to ~0.15, got " + searchSubsided);
        check(hunt > telegraphEnd && telegraphEnd > patrol && patrol > searchSubsided,
                "Mound height hierarchy must satisfy HUNT > TELEGRAPH > PATROL > SUBSIDED");
        check(cooldown >= 0.15F && cooldown <= 0.32F, "COOLDOWN mound should stay low, got " + cooldown);
    }

    private static void testAudioLoopModulation() {
        float patrolVol = MoleVisual.computePrimaryLoopVolume(RoamingPhase.PATROL, 0.25F, 0.35F, 0.07D);
        float telegraphVol = MoleVisual.computePrimaryLoopVolume(RoamingPhase.TELEGRAPH, 0.65F, 0.75F, 0.03D);
        float huntVol = MoleVisual.computePrimaryLoopVolume(RoamingPhase.HUNT, 0.95F, 1.0F, 0.28D);
        float subsidedVol = MoleVisual.computePrimaryLoopVolume(RoamingPhase.SEARCH, 0.16F, 0.15F, 0.0D);

        float patrolPitch = MoleVisual.computePrimaryLoopPitch(RoamingPhase.PATROL, 0.25F, 0.35F, 0.07D);
        float huntPitch = MoleVisual.computePrimaryLoopPitch(RoamingPhase.HUNT, 0.95F, 1.0F, 0.28D);

        check(huntVol > telegraphVol && telegraphVol > patrolVol && patrolVol > subsidedVol,
                "Primary crawl loop volume must scale HUNT > TELEGRAPH > PATROL > SUBSIDED");
        check(huntPitch > patrolPitch, "Primary crawl loop pitch must rise during HUNT");

        float churnSearchActive = MoleVisual.computeSecondaryLoopVolume(RoamingPhase.SEARCH, 0.56F, 0.64F, 1, 15);
        float churnSearchSubsided = MoleVisual.computeSecondaryLoopVolume(
                RoamingPhase.SEARCH, 0.20F, 0.20F, 0, MoleBehavior.SEARCH_CHURN_TICKS + 5);
        float churnPatrol = MoleVisual.computeSecondaryLoopVolume(RoamingPhase.PATROL, 0.25F, 0.35F, 0, 10);
        float churnCooldown = MoleVisual.computeSecondaryLoopVolume(RoamingPhase.COOLDOWN, 0.18F, 0.25F, 0, 10);

        check(churnSearchActive >= 0.85F, "Secondary churn loop must play loudly during SEARCH churn: " + churnSearchActive);
        check(churnSearchSubsided == 0.0F, "Secondary churn loop must silence once subsiding");
        check(churnPatrol == 0.0F && churnCooldown == 0.0F, "Secondary churn loop must be silent in PATROL/COOLDOWN");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("MoleBehaviorTest failed: " + message);
        }
    }
}
