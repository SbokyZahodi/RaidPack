package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Offline checks for the NPC death sequence: the tone layer that sits between
 * the death event and the limp ragdoll.
 *
 * <p>The solver plumbing is exercised with a scripted stub drive, so the rig
 * contract (stance at spawn, steering in the bone's own frame, one clock tick
 * per physics tick, the buckle drop) is verified independently of the
 * choreography. {@link NpcCollapseDrive} itself is then checked for the
 * invariants the game relies on: monotone tone, bounded steering, deterministic
 * seeds, per-kind windows and a collapse that ends lying on the ground.</p>
 */
public final class NpcDeathSequenceTest {
    private static final List<CorpseRig.Box> FLOOR = List.of(new CorpseRig.Box(-30, -2, -30, 30, 0, 30));
    private static final List<CorpseRig.Box> VOID = List.of();
    private static final Vector3f ZERO = new Vector3f();
    private static final float TAU = (float) (Math.PI * 2);

    public static void main(String[] args) {
        checkStance();
        checkSteerFrame();
        checkClock();
        checkBuckleDrop();
        checkDriveBounds();
        checkDriveKinds();
        checkDriveDeterminism();
        checkCollapses();
        checkRestingSilhouettes();
        checkProppedCollapse();
        checkWallSupport();
        checkCollapseDirections();
        checkSteepSlopeAndAnomalyAntiStatue();
        checkHitImpactAndZones();
        checkNoFloatingLimbs();
        checkNoSelfExcitingSpin();
        System.out.println("NPC death sequence checks passed: spawn stance, frame-local steering,"
                + " one clock tick per tick, buckle drop, tone/steer bounds, per-kind windows,"
                + " seed determinism, six reference collapses, propped pose, walls, 384 varied collapses,"
                + " steep-slope anomaly anti-statue, and localized hit impact.");
    }

    /** The spawn frame must already show the death stance, not the idle pose. */
    private static void checkStance() {
        Stub stub = new Stub(20);
        stub.stanceBone = 2;
        stub.stance.rotationX(.44F);   // ≈25 degrees forward: a limb still holding a weapon
        CorpseRig posed = rig(stub, 0);
        CorpseRig idle = rig(null, 0);
        CorpsePose a = new CorpsePose(6), b = new CorpsePose(6);
        posed.pose(a.positions, a.rotations);
        idle.pose(b.positions, b.rotations);
        // A stance rotates a limb about its joint: the shoulder pivot stays put.
        require(a.positions[2].distance(b.positions[2]) < 1e-3F, "stance moved the shoulder pivot");
        require(angle(a.rotations[2], b.rotations[2]) > .3F, "stance did not rotate the arm");
        require(a.positions[0].distance(b.positions[0]) < 1e-3F, "stance moved the torso");
        require(a.positions[1].distance(b.positions[1]) < 1e-3F, "stance moved the head");
        require(jointGap(posed) < 1e-3F, "spawn pose has a joint gap: " + jointGap(posed));
        for (int i = 0; i < 6; i++) {
            require(posed.bodies[i].omega.length() < 1e-6F,
                    "the canned per-bone spin survived next to the drive on bone " + i);
        }
    }

    /** Steering is authored in the bone's own frame, so it survives the body's facing. */
    private static void checkSteerFrame() {
        float yaw = (float) (Math.PI / 2);
        Stub stub = new Stub(10);
        stub.steerBone = 0;
        stub.steer.set(1, 0, 0);
        CorpseRig rig = rig(stub, yaw);
        rig.tick(VOID);
        Vector3f expected = new Vector3f(1, 0, 0).rotate(new Quaternionf().rotationY(yaw));
        Vector3f omega = new Vector3f(rig.bodies[0].omega).normalize();
        require(omega.dot(expected.normalize()) > .9F,
                "steer was not applied in the bone's own frame: " + omega);
    }

    /** The drive's clock is advanced exactly once per physics tick. */
    private static void checkClock() {
        Stub stub = new Stub(6);
        CorpseRig rig = rig(stub, .4F);
        for (int i = 0; i < 10; i++) rig.tick(VOID);
        require(stub.advances == 10, "drive advanced " + stub.advances + " times in ten ticks");
        require(rig.bodies[0].omega.length() < .6F, "steering continued after the drive went inactive");
    }

    /** Losing support sinks the trunk faster than free fall, but never launches it. */
    private static void checkBuckleDrop() {
        Stub plain = new Stub(20);
        Stub dropping = new Stub(20);
        dropping.dropY = -1;
        dropping.dropTicks = 1;
        CorpseRig a = rig(plain, 0), b = rig(dropping, 0);
        for (int i = 0; i < 4; i++) {
            a.tick(VOID);
            b.tick(VOID);
        }
        float drop = a.bodies[0].position.y - b.bodies[0].position.y;
        require(drop > .02F && drop < .6F, "buckle drop out of range: " + drop);
        require(b.bodies[0].position.isFinite(), "buckle drop produced a nonfinite pose");
    }

    /** Tone falls monotonically, stops within the documented window, stays bounded. */
    private static void checkDriveBounds() {
        Vector3f steer = new Vector3f(), drop = new Vector3f();
        for (NpcDeathKind kind : NpcDeathKind.values()) {
            NpcCollapseDrive drive = drive(kind, 7);
            float previous = drive.tone();
            require(previous > 0 && previous <= 1, kind + " spawns without tone: " + previous);
            int ticks = 0;
            while (drive.active()) {
                drive.advance();
                ticks++;
                require(ticks < 60, kind + " drive never stopped");
                float tone = drive.tone();
                require(tone <= previous + 1e-6F, kind + " tone rose at tick " + ticks);
                require(tone >= 0 && tone <= 1, kind + " tone left [0,1] at tick " + ticks);
                previous = tone;
                for (int bone = 0; bone < 6; bone++) {
                    steer.zero();
                    drive.steer(bone, steer);
                    require(steer.isFinite(), kind + " nonfinite steer on bone " + bone + " at tick " + ticks);
                    require(steer.length() <= 10.0001F,
                            kind + " steer above the reflex bound on bone " + bone + ": " + steer.length());
                }
                drop.zero();
                drive.drop(drop);
                require(drop.isFinite() && drop.y >= -3.0001F && drop.y <= 0,
                        kind + " bad buckle drop at tick " + ticks + ": " + drop.y);
            }
            require(ticks <= 40, kind + " kept muscle tone for " + ticks + " ticks");
            require(previous == 0, kind + " stayed tense after going inactive");
        }
    }

    /** Each death cause reads differently and the stance only bends the arms. */
    private static void checkDriveKinds() {
        require(NpcDeathKind.HEADSHOT.limpTicks() < NpcDeathKind.TORSO.limpTicks(),
                "a headshot must lose tone faster than a torso wound");
        require(NpcDeathKind.LIMB.limpTicks() < NpcDeathKind.TORSO.limpTicks(),
                "a leg hit removes support faster than a torso wound");
        Quaternionf stance = new Quaternionf();
        for (NpcDeathKind kind : NpcDeathKind.values()) {
            NpcCollapseDrive drive = drive(kind, 11);
            // A body thrown by a blast or already falling is flailing, not
            // standing guard: only deaths that catch an upright NPC keep the
            // weapon hold at spawn.
            boolean standing = kind == NpcDeathKind.HEADSHOT || kind == NpcDeathKind.TORSO
                    || kind == NpcDeathKind.LIMB || kind == NpcDeathKind.GENERIC;
            stance.identity();
            drive.stance(0, stance);
            require(stance.dot(new Quaternionf()) > .9999F, kind + " tilts the root at spawn");
            for (int arm = 2; arm <= 3; arm++) {
                stance.identity();
                drive.stance(arm, stance);
                float angle = angle(stance, new Quaternionf());
                if (standing) {
                    require(angle > .3F && angle < .75F, kind + " arm stance is not a forward hold: " + angle);
                } else {
                    require(angle < .75F, kind + " spawns with a staged weapon hold");
                }
            }
        }
        require(dropPeak(NpcDeathKind.BLAST) == 0, "a blast death must not push the body into the ground");
        require(dropPeak(NpcDeathKind.LIMB) > dropPeak(NpcDeathKind.TORSO),
                "a leg hit must sink the trunk harder than a torso wound");
        require(headLag(NpcDeathKind.TORSO) > .5F, "torso deaths need head whiplash");
        require(maxSteer(NpcDeathKind.HEADSHOT) > .5F, "a headshot snaps the head");
    }

    /** The same seed replays the same death; different seeds read differently. */
    private static void checkDriveDeterminism() {
        Vector3f steer = new Vector3f(), other = new Vector3f();
        for (NpcDeathKind kind : NpcDeathKind.values()) {
            NpcCollapseDrive first = drive(kind, 3), second = drive(kind, 3), different = drive(kind, 4);
            boolean differs = false;
            int ticks = 0;
            while (first.active()) {
                first.advance();
                second.advance();
                different.advance();
                ticks++;
                for (int bone = 0; bone < 6; bone++) {
                    steer.zero();
                    other.zero();
                    first.steer(bone, steer);
                    second.steer(bone, other);
                    require(steer.equals(other), kind + " is not deterministic at tick " + ticks);
                    other.zero();
                    different.steer(bone, other);
                    if (steer.distanceSquared(other) > 1e-6F) differs = true;
                }
            }
            require(ticks > 0, kind + " never advanced");
            require(differs, kind + " ignores the death seed: every body falls the same way");
        }
    }

    /** A full collapse ends on the floor with attached joints. */
    private static void checkCollapses() {
        for (NpcDeathKind kind : NpcDeathKind.values()) {
            CorpseRig rig = rig(drive(kind, 5), .4F);
            Vector3f spawn = new Vector3f(rig.bodies[0].position);
            float speed = 0;
            int ticks = 0;
            while (!rig.asleep() && ticks < 600) {
                rig.tick(FLOOR);
                ticks++;
                for (var body : rig.bodies) {
                    if (body == null) continue;
                    require(body.position.isFinite(), kind + " exploded at tick " + ticks);
                    speed = Math.max(speed, body.position.distance(body.tickPosition));
                }
                require(speed < 20, kind + " launched a body part at " + speed + " m/tick");
            }
            float lowest = Float.POSITIVE_INFINITY, highest = Float.NEGATIVE_INFINITY;
            Vector3f point = new Vector3f();
            for (var body : rig.bodies) {
                if (body == null) continue;
                for (int c = 0; c < 8; c++) {
                    point.set((c & 1) == 0 ? -body.half.x : body.half.x,
                            (c & 2) == 0 ? -body.half.y : body.half.y,
                            (c & 4) == 0 ? -body.half.z : body.half.z)
                            .rotate(body.rotation).add(body.position);
                    lowest = Math.min(lowest, point.y);
                    highest = Math.max(highest, point.y);
                }
            }
            float gap = jointGap(rig);
            float travel = rig.bodies[0].position.distance(spawn);
            System.out.printf("%s: ticks=%d bottom=%.3f top=%.3f gap=%.4f travel=%.2f%n",
                    kind, ticks, lowest, highest, gap, travel);
            require(rig.asleep(), kind + " never settled");
            require(lowest > -.04F, kind + " sank into the floor: " + lowest);
            require(gap < .05F, kind + " ended with a detached joint: " + gap);
            require(highest < 1.15F, kind + " ended still standing upright: " + highest);
            require(travel < 3.5F, kind + " slid too far: " + travel);
        }
    }

    private static NpcCollapseDrive drive(NpcDeathKind kind, int seed) {
        return new NpcCollapseDrive(kind, seed, .4F, new Vector3f(0, 0, 1), new Vector3f(.4F, 0, .2F));
    }

    /** Measure limb directions, so axial twists and root yaw cannot count as different silhouettes. */
    private static void checkRestingSilhouettes() {
        Random seeds = new Random(19843);
        List<Vector3f[]> distinct = new ArrayList<>();
        Vector3f hit = new Vector3f(0, 0, -1);
        int spreadArms = 0;
        int offsetLegs = 0;
        for (int sample = 0; sample < 32; sample++) {
            int seed = seeds.nextInt();
            CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                    new NpcCorpseMotion(seed, 0, ZERO, hit),
                    new NpcCollapseDrive(NpcDeathKind.TORSO, seed, 0, hit, ZERO));
            for (int tick = 0; tick < 600 && !rig.asleep(); tick++) rig.tick(FLOOR);
            require(rig.asleep(), "NPC did not settle after a torso hit: seed=" + seed);

            Quaternionf toTorso = new Quaternionf(rig.bodies[0].rotation).conjugate();
            Vector3f[] limbs = new Vector3f[4];
            for (int limb = 0; limb < limbs.length; limb++) {
                limbs[limb] = new Vector3f(0, -1, 0).rotate(rig.bodies[limb + 2].rotation).rotate(toTorso);
            }
            if (limbs[0].x > .5F || limbs[1].x < -.5F) spreadArms++;
            if (limbs[2].angle(limbs[3]) > Math.toRadians(15)) offsetLegs++;
            if (distinct.stream().noneMatch(previous -> similarSilhouette(previous, limbs))) distinct.add(limbs);
        }
        System.out.printf("NPC torso hits from one direction: %d/32 distinct silhouettes, %d spread arms, %d offset legs.%n",
                distinct.size(), spreadArms, offsetLegs);
        require(distinct.size() >= 12 && spreadArms >= 4 && offsetLegs >= 2,
                "Same-direction torso hits left too many NPCs with matching limb positions");
    }

    private static boolean similarSilhouette(Vector3f[] a, Vector3f[] b) {
        double squaredAngles = 0;
        for (int i = 0; i < a.length; i++) {
            float angle = a[i].angle(b[i]);
            squaredAngles += angle * angle;
        }
        double tolerance = Math.toRadians(10);
        return squaredAngles < a.length * tolerance * tolerance;
    }

    /** A body can lose its momentum with straight legs still carrying the bent trunk. */
    private static void checkProppedCollapse() {
        Stub limp = new Stub(0);
        limp.stances[0] = new Quaternionf().rotationX(.85F);
        for (int bone = 2; bone < 6; bone++) {
            limp.stances[bone] = new Quaternionf().rotationX(bone < 4 ? -.85F : -.6F);
        }
        CorpseRig rig = rig(limp, 0);
        float bottom = Float.POSITIVE_INFINITY;
        Vector3f corner = new Vector3f();
        for (var body : rig.bodies) for (int c = 0; c < 8; c++) {
            corner.set((c & 1) == 0 ? -body.half.x : body.half.x,
                    (c & 2) == 0 ? -body.half.y : body.half.y,
                    (c & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
            bottom = Math.min(bottom, corner.y);
        }
        for (var body : rig.bodies) body.position.y += .002F - bottom;
        for (int tick = 0; tick < 600 && !rig.asleep(); tick++) rig.tick(FLOOR);
        float up = new Vector3f(0, 1, 0).rotate(rig.bodies[0].rotation).y;
        require(rig.asleep(), "Propped corpse never settled");
        require(up < .3F, "Propped corpse froze above the floor: up=" + up);
        require(rig.bodies[0].position.y < .55F, "Propped corpse kept the torso above the floor");
    }

    /** Sliding against a vertical surface is not resting on the ground. */
    private static void checkWallSupport() {
        List<CorpseRig.Box> shaft = List.of(
                new CorpseRig.Box(-5, -30, -5, -.249F, 30, 5),
                new CorpseRig.Box(.249F, -30, -5, 5, 30, 5));
        CorpseRig rig = rig(new Stub(0), 0);
        for (int tick = 0; tick < 200; tick++) {
            rig.tick(shaft);
            require(!rig.asleep(), "Corpse froze against a wall without ground support at tick " + tick);
        }
    }

    /** Real deaths vary the hit, facing, movement and seed together, not just the drive. */
    private static void checkCollapseDirections() {
        var slope = new java.util.ArrayList<CorpseRig.Box>();
        for (int strip = -32; strip <= 32; strip++) {
            slope.add(new CorpseRig.Box(-20, -20, strip * .5F - .25F,
                    20, strip * .25F, strip * .5F + .25F));
        }
        List<List<CorpseRig.Box>> scenes = List.of(FLOOR, List.copyOf(slope));
        java.util.Random random = new java.util.Random(240825);
        for (int scene = 0; scene < scenes.size(); scene++) for (NpcDeathKind kind : NpcDeathKind.values()) {
            for (int sample = 0; sample < 32; sample++) {
                int seed = random.nextInt();
                float yaw = sample * .47F;
                Vector3f hit = new Vector3f(0, 0, 1).rotateY(sample * TAU / 32);
                Vector3f movement = sample % 3 == 0 ? new Vector3f(hit).mul(2) : new Vector3f();
                CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1, yaw, movement,
                        new NpcCorpseMotion(seed, yaw, movement, hit),
                        new NpcCollapseDrive(kind, seed, yaw, hit, movement));
                int ticks = 0;
                while (!rig.asleep() && ticks < 600) {
                    rig.tick(scenes.get(scene));
                    ticks++;
                }
                String label = "scene=" + scene + " " + kind + " sample=" + sample + " seed=" + seed;
                float up = new Vector3f(0, 1, 0).rotate(rig.bodies[0].rotation).y;
                require(rig.asleep(), label + " never settled: up=" + up + " torsoY=" + rig.bodies[0].position.y);
                require(up < .65F, label + " froze propped on its limbs: up=" + up);
                require(jointGap(rig) < .05F, label + " settled with detached joints");
            }
        }
        System.out.println("NPC death directions: 384 seeded collapses on flat ground and a stepped slope passed.");
    }

    /** Reproduces the uphill-slope + anomaly posture where old bodies froze upright. */
    private static void checkSteepSlopeAndAnomalyAntiStatue() {
        // Steep 1-block-per-block hillside directly behind the NPC (the screenshot scenario).
        List<CorpseRig.Box> hillside = List.of(
                new CorpseRig.Box(-20, -2, -20, 20, 0, .35F),
                new CorpseRig.Box(-20, -2, .35F, 20, 1.0F, 1.35F),
                new CorpseRig.Box(-20, -2, 1.35F, 20, 2.0F, 20));
        Random random = new Random(99123);
        for (int i = 0; i < 48; i++) {
            int seed = random.nextInt();
            NpcDeathKind kind = i % 2 == 0 ? NpcDeathKind.GENERIC : NpcDeathKind.TORSO;
            Vector3f hitUphill = new Vector3f(0, 0, 1);
            DeathImpact impact = kind == NpcDeathKind.GENERIC
                    ? new DeathImpact(hitUphill, 0.6F, 0F, 0.55F, false, false, true)
                    : new DeathImpact(hitUphill, 0.68F, (i % 3 - 1) * 0.6F, 0.7F, false, false, false);
            CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                    new NpcCorpseMotion(seed, 0, ZERO, hitUphill),
                    new NpcCollapseDrive(kind, seed, 0, hitUphill, ZERO, impact));
            for (int t = 0; t < 600 && !rig.asleep(); t++) rig.tick(hillside);
            float up = new Vector3f(0, 1, 0).rotate(rig.bodies[0].rotation).y;
            require(rig.asleep(), "Hillside " + kind + " sample=" + i + " never settled: up=" + up);
            require(up < .62F, "Hillside " + kind + " sample=" + i + " froze upright: up=" + up);
            require(jointGap(rig) < .05F, "Hillside " + kind + " sample=" + i + " detached joint");
        }
        System.out.println("Steep hillside & anomaly anti-statue: 48 collapses settled flat without freezing upright.");
    }

    /** Stronger weapons shove further; shoulder hits spin opposite ways; headshots whip the head. */
    private static void checkHitImpactAndZones() {
        Vector3f hit = new Vector3f(0, 0, 1);
        DeathImpact pistol = new DeathImpact(hit, 0.65F, 0F, 0.30F, false, false, false);
        DeathImpact shotgun = new DeathImpact(hit, 0.65F, 0F, 1.35F, false, false, false);
        CorpseRig rPistol = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                new NpcCorpseMotion(77, 0, ZERO, hit),
                new NpcCollapseDrive(NpcDeathKind.TORSO, 77, 0, hit, ZERO, pistol));
        CorpseRig rShotgun = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                new NpcCorpseMotion(77, 0, ZERO, hit),
                new NpcCollapseDrive(NpcDeathKind.TORSO, 77, 0, hit, ZERO, shotgun));
        for (int t = 0; t < 200 && (!rPistol.asleep() || !rShotgun.asleep()); t++) {
            rPistol.tick(FLOOR);
            rShotgun.tick(FLOOR);
        }
        require(rShotgun.bodies[0].position.z > rPistol.bodies[0].position.z + 0.25F,
                "Shotgun impact did not displace body further than pistol: shotgun="
                        + rShotgun.bodies[0].position.z + " pistol=" + rPistol.bodies[0].position.z);

        DeathImpact leftShoulder = new DeathImpact(hit, 0.70F, -0.8F, 0.85F, false, false, false);
        DeathImpact rightShoulder = new DeathImpact(hit, 0.70F, 0.8F, 0.85F, false, false, false);
        CorpseRig rLeft = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                new NpcCorpseMotion(88, 0, ZERO, hit),
                new NpcCollapseDrive(NpcDeathKind.TORSO, 88, 0, hit, ZERO, leftShoulder));
        CorpseRig rRight = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                new NpcCorpseMotion(88, 0, ZERO, hit),
                new NpcCollapseDrive(NpcDeathKind.TORSO, 88, 0, hit, ZERO, rightShoulder));
        require(rLeft.bodies[0].omega.y * rRight.bodies[0].omega.y < 0F,
                "Left and right shoulder hits did not twist the torso in opposite directions");

        DeathImpact headHit = new DeathImpact(hit, 0.90F, 0F, 0.85F, true, false, false);
        CorpseRig rHead = new CorpseRig(CorpseSkeleton.NPC, 1, 0, ZERO,
                new NpcCorpseMotion(99, 0, ZERO, hit),
                new NpcCollapseDrive(NpcDeathKind.HEADSHOT, 99, 0, hit, ZERO, headHit));
        require(rHead.bodies[1].omega.length() > 5.0F, "Headshot did not whip the head on spawn impact");
        System.out.println("Hit impact & zones: shotgun knockback, shoulder spin and headshot whip passed.");
    }

    /** Resting NPCs on flat ground must never freeze with an arm or leg sticking up in the air. */
    private static void checkNoFloatingLimbs() {
        Random random = new Random(54321);
        Vector3f joint = new Vector3f(), tip = new Vector3f();
        for (int i = 0; i < 64; i++) {
            int seed = random.nextInt();
            NpcDeathKind kind = NpcDeathKind.values()[i % NpcDeathKind.values().length];
            float yaw = i * 0.37F;
            Vector3f hit = new Vector3f(0, 0, 1).rotateY(i * TAU / 16);
            DeathImpact impact = new DeathImpact(hit, 0.3F + (i % 5) * 0.15F, ((i % 3) - 1) * 0.6F,
                    0.45F + (i % 4) * 0.3F, kind == NpcDeathKind.HEADSHOT, kind == NpcDeathKind.BLAST,
                    kind == NpcDeathKind.GENERIC);
            CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1, yaw, ZERO,
                    new NpcCorpseMotion(seed, yaw, ZERO, hit),
                    new NpcCollapseDrive(kind, seed, yaw, hit, ZERO, impact));
            for (int t = 0; t < 600 && !rig.asleep(); t++) rig.tick(FLOOR);
            require(rig.asleep(), "Floating-limb check " + kind + " #" + i + " never settled");
            for (int limb = 2; limb <= 5; limb++) {
                var b = rig.bodies[limb];
                joint.set(b.center).negate().rotate(b.rotation).add(b.position);
                tip.set(0, -b.half.y, 0).rotate(b.rotation).add(b.position);
                require(tip.y <= joint.y + 0.14F || tip.y <= 0.40F,
                        "Limb " + limb + " froze sticking up in the air (" + kind + " #" + i
                                + "): jointY=" + joint.y + " tipY=" + tip.y);
            }
        }
        System.out.println("No floating limbs: 64 varied NPC deaths settled with all arms and legs resting down.");
    }

    /**
     * Regression for two self-exciting spin bugs on flat ground:
     * 1) Non-commutative BCH cross-product torque in {@code limit()} making arms oscillate and whip
     *    180 deg across the chest on a motionless flat-lying corpse.
     * 2) Body-following 90-deg anti-statue torque making a reclined corpse precess in circles around Y.
     */
    private static void checkNoSelfExcitingSpin() {
        // A. Passive NPC placed flat on its back with arms pushed into large 3D multi-axis limit corners.
        Random backRng = new Random(42);
        for (int trial = 0; trial < 48; trial++) {
            CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1.0F, 0F, ZERO,
                    new NpcCorpseMotion(0, 0, ZERO, new Vector3f(0, 0, 1)), null);
            Quaternionf torsoQ = new Quaternionf().rotationX((float) (-Math.PI / 2));
            rig.bodies[0].rotation.set(torsoQ);
            rig.bodies[0].position.set(0, 0.13F, 0);
            rig.bodies[0].velocity.zero();
            rig.bodies[0].omega.zero();
            for (int i = 1; i < 6; i++) {
                CorpseRig.Body p = rig.bodies[0], c = rig.bodies[i];
                Quaternionf rel = new Quaternionf();
                if (trial == 0 && (i == 2 || i == 3)) {
                    rel.rotationXYZ(-1.60F, i == 2 ? -0.45F : 0.45F, i == 2 ? -1.45F : 1.45F);
                } else if (i == 2 || i == 3) {
                    rel.rotationXYZ(backRng.nextFloat() * 3.4F - 2.0F,
                            backRng.nextFloat() * 2.0F - 1.0F,
                            backRng.nextFloat() * 3.0F - 1.5F);
                }
                c.rotation.set(p.rotation).mul(rel).normalize();
                Vector3f anchor = new Vector3f(CorpseSkeleton.NPC.restPosition[i])
                        .sub(CorpseSkeleton.NPC.restPosition[0]).sub(p.center)
                        .rotate(p.rotation).add(p.position);
                c.position.set(anchor).add(new Vector3f(c.center).rotate(c.rotation));
                c.velocity.zero();
                c.omega.zero();
            }
            float low = Float.POSITIVE_INFINITY;
            Vector3f pt = new Vector3f();
            for (var body : rig.bodies) for (int k = 0; k < 8; k++) {
                pt.set((k & 1) == 0 ? -body.half.x : body.half.x,
                        (k & 2) == 0 ? -body.half.y : body.half.y,
                        (k & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
                low = Math.min(low, pt.y);
            }
            for (var body : rig.bodies) body.position.y += 0.002F - low;
            Quaternionf[] prev = new Quaternionf[6];
            float[] deg = new float[6];
            for (int b = 0; b < 6; b++) prev[b] = new Quaternionf(rig.bodies[b].rotation);
            for (int t = 0; t < 300 && !rig.asleep(); t++) {
                rig.tick(FLOOR);
                if (t >= 15) {
                    for (int b = 0; b < 6; b++) {
                        deg[b] += (float) Math.toDegrees(angle(prev[b], rig.bodies[b].rotation));
                    }
                }
                for (int b = 0; b < 6; b++) prev[b].set(rig.bodies[b].rotation);
            }
            require(rig.asleep(), "On-back limit stability trial=" + trial + " never settled");
            require(deg[0] < 120F && deg[2] < 240F && deg[3] < 240F,
                    "On-back limit stability trial=" + trial + " self-excited: torso=" + deg[0]
                            + " armR=" + deg[2] + " armL=" + deg[3]);
        }

        // B. Full seeded NPC collapses (exact SpinProbe stream, including historical spinning trials 574/987/1009).
        Random rng = new Random(1234567);
        Vector3f up = new Vector3f();
        for (int trial = 0; trial < 1100; trial++) {
            int seed = rng.nextInt();
            NpcDeathKind kind = NpcDeathKind.values()[rng.nextInt(NpcDeathKind.values().length)];
            float yaw = rng.nextFloat() * TAU;
            float hAng = rng.nextFloat() * TAU;
            Vector3f hit = new Vector3f((float) Math.sin(hAng), (rng.nextFloat() - 0.5F) * 0.4F, (float) Math.cos(hAng));
            Vector3f move = rng.nextFloat() < 0.5F
                    ? new Vector3f((rng.nextFloat() - 0.5F) * 6F,
                            rng.nextFloat() < 0.2F ? rng.nextFloat() * 3F : 0F,
                            (rng.nextFloat() - 0.5F) * 6F)
                    : new Vector3f();
            float height = rng.nextFloat();
            float lateral = rng.nextFloat() * 2F - 1F;
            float force = rng.nextFloat() * 1.6F;
            // Always run the exact historical spinning trials plus a broad strided sample (fast offline runtime).
            if (trial != 233 && trial != 555 && trial != 574 && trial != 987 && trial != 1009 && trial % 11 != 0) {
                continue;
            }
            DeathImpact impact = new DeathImpact(hit, height, lateral, force,
                    kind == NpcDeathKind.HEADSHOT, kind == NpcDeathKind.BLAST, kind == NpcDeathKind.GENERIC);
            CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1.0F, yaw, move,
                    new NpcCorpseMotion(seed, yaw, move, hit),
                    new NpcCollapseDrive(kind, seed, yaw, hit, move, impact));
            Quaternionf[] prev = new Quaternionf[6];
            float[] after30Deg = new float[6];
            float[] flatDeg = new float[6];
            for (int b = 0; b < 6; b++) prev[b] = new Quaternionf(rig.bodies[b].rotation);
            for (int t = 0; t < 600 && !rig.asleep(); t++) {
                rig.tick(FLOOR);
                up.set(0, 1, 0).rotate(rig.bodies[0].rotation);
                boolean flat = t >= 30 && Math.abs(up.y) < 0.35F;
                if (t >= 30) {
                    for (int b = 0; b < 6; b++) {
                        float d = (float) Math.toDegrees(angle(prev[b], rig.bodies[b].rotation));
                        after30Deg[b] += d;
                        if (flat) flatDeg[b] += d;
                    }
                }
                for (int b = 0; b < 6; b++) prev[b].set(rig.bodies[b].rotation);
            }
            require(rig.asleep(), "Spin regression NPC trial=" + trial + " (" + kind + ") never settled");
            require(after30Deg[0] < 270F, "Spin regression NPC trial=" + trial + " (" + kind
                    + ") torso spun " + after30Deg[0] + " deg after tick 30");
            float maxLimb = Math.max(Math.max(after30Deg[2], after30Deg[3]), Math.max(after30Deg[4], after30Deg[5]));
            require(maxLimb < 540F, "Spin regression NPC trial=" + trial + " (" + kind
                    + ") limb spun " + maxLimb + " deg after tick 30");
            float maxFlatArm = Math.max(flatDeg[2], flatDeg[3]);
            require(maxFlatArm < 180F, "Spin regression NPC trial=" + trial + " (" + kind
                    + ") arm self-oscillated while flat: " + maxFlatArm + " deg");
        }
        System.out.println("No self-exciting spin: 48 on-back limit-corner poses and 105 varied NPC collapses passed.");
    }

    private static CorpseRig rig(CorpseDrive drive, float yaw) {
        NpcCorpseMotion motion = new NpcCorpseMotion(0, yaw, ZERO, new Vector3f(0, 0, 1));
        return new CorpseRig(CorpseSkeleton.NPC, 1, yaw, new Vector3f(), motion, drive);
    }

    private static float dropPeak(NpcDeathKind kind) {
        NpcCollapseDrive drive = drive(kind, 7);
        Vector3f drop = new Vector3f();
        float peak = 0;
        while (drive.active()) {
            drive.advance();
            drop.zero();
            drive.drop(drop);
            peak = Math.min(peak, drop.y);
        }
        return -peak;
    }

    private static float headLag(NpcDeathKind kind) {
        NpcCollapseDrive drive = drive(kind, 7);
        Vector3f torso = new Vector3f(), head = new Vector3f();
        float lag = 0;
        for (int tick = 0; tick < 4 && drive.active(); tick++) {
            drive.advance();
            torso.zero();
            head.zero();
            drive.steer(0, torso);
            drive.steer(1, head);
            lag = Math.max(lag, head.distance(torso));
        }
        return lag;
    }

    private static float maxSteer(NpcDeathKind kind) {
        NpcCollapseDrive drive = drive(kind, 7);
        Vector3f steer = new Vector3f();
        float peak = 0;
        while (drive.active()) {
            drive.advance();
            for (int bone = 0; bone < 6; bone++) {
                steer.zero();
                drive.steer(bone, steer);
                peak = Math.max(peak, steer.length());
            }
        }
        return peak;
    }

    /** Largest distance between a bone pivot and the anchor its parent carries. */
    private static float jointGap(CorpseRig rig) {
        CorpseSkeleton skeleton = rig.skeleton;
        CorpsePose pose = new CorpsePose(skeleton.bones.length);
        rig.pose(pose.positions, pose.rotations);
        Vector3f expected = new Vector3f();
        float gap = 0;
        for (int i = 0; i < skeleton.bones.length; i++) {
            int parent = skeleton.bodyParent[i];
            if (parent < 0) continue;
            expected.set(skeleton.restPosition[i]).sub(skeleton.restPosition[parent])
                    .rotate(new Quaternionf(skeleton.restRotation[parent]).conjugate()).mul(rig.scale)
                    .rotate(pose.rotations[parent]).add(pose.positions[parent]);
            gap = Math.max(gap, expected.distance(pose.positions[i]));
        }
        return gap;
    }

    private static float angle(Quaternionf first, Quaternionf second) {
        return 2 * (float) Math.acos(Math.min(1, Math.abs(first.dot(second))));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Scripted drive: the rig plumbing must not depend on the choreography. */
    private static final class Stub implements CorpseDrive {
        private final int life;
        private final Vector3f steer = new Vector3f();
        private final Quaternionf stance = new Quaternionf();
        private final Quaternionf[] stances = new Quaternionf[6];
        private int steerBone = -1, stanceBone = -1, dropTicks = -1;
        private float dropY;
        private int ticks, advances;

        Stub(int life) {
            this.life = life;
        }

        @Override
        public void stance(int bone, Quaternionf out) {
            if (stances[bone] != null) out.set(stances[bone]);
            if (bone == stanceBone) out.set(stance);
        }

        @Override
        public void steer(int bone, Vector3f out) {
            if (bone == steerBone && ticks <= life) out.set(steer);
        }

        @Override
        public float brace(int bone, boolean contact) {
            return 1;
        }

        @Override
        public void drop(Vector3f out) {
            if (ticks <= life && ticks <= dropTicks) out.y = dropY;
        }

        @Override
        public float tone() {
            return ticks <= life ? 1 : 0;
        }

        @Override
        public boolean active() {
            return ticks <= life;
        }

        @Override
        public void advance() {
            ticks++;
            advances++;
        }
    }
}
