package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;

/** Offline numerical/asset/network regression checks. No Minecraft bootstrap. */
public final class CorpseRigTest {
    private static final List<CorpseRig.Box> FLOOR = List.of(new CorpseRig.Box(-30, -2, -30, 30, 0, 30));
    public static void main(String[] args) {
        checkNpcRendering();
        checkNpcMotion();
        checkNpcRestingVariety();
        checkNpcFalls();
        checkFleshHeadLock();
        checkMutantCollapseDrives();
        checkSnorkCollapseAndPounce();
        checkNoMutantSpin();
        checkPoseSmoothing();
        simulate("npc", CorpseSkeleton.NPC, 1, FLOOR);
        for (String kind : List.of("boar", "cat", "chimera", "dog", "flesh", "krovosos",
                "pseudodog", "pseudogigant", "snork", "tushkan")) {
            CorpseSkeleton skeleton = CorpseSkeleton.mutant(kind);
            simulate(kind, skeleton, 1.5F / skeleton.height, FLOOR);
        }
        simulate("stairs", CorpseSkeleton.NPC, 1, List.of(FLOOR.get(0),
                new CorpseRig.Box(.5F, 0, -2, 2, .5F, 2), new CorpseRig.Box(1, .5F, -2, 2, 1, 2)));
        // Real ground is tiled 1x1 blocks with seams; the old solver pushed feet
        // sideways into the next block instead of up and the legs splayed until the
        // joints visibly detached. Tiled slabs must behave like the single slab.
        var tiled = new java.util.ArrayList<CorpseRig.Box>();
        for (int x = -4; x < 4; x++) for (int z = -4; z < 4; z++)
            tiled.add(new CorpseRig.Box(x, -2, z, x + 1, 0, z + 1));
        simulate("tiled", CorpseSkeleton.NPC, 1, CorpseRig.mergeTerrain(tiled));
        simulate("tiled-raw", CorpseSkeleton.NPC, 1, List.copyOf(tiled));
        CorpseRig falling = new CorpseRig(CorpseSkeleton.NPC, 1, 0, new Vector3f());
        require(!falling.settled(), "Fresh corpse is not settled at frame 0");
        for (int i = 0; i < 250; i++) falling.tick(List.of());
        require(!falling.asleep() && !falling.settled(), "Long fall froze on a timer");
        CorpseRig statue = new CorpseRig(CorpseSkeleton.NPC, 1, 0, new Vector3f());
        int settledAt = -1;
        for (int i = 0; i < 600; i++) {
            statue.tick(FLOOR);
            if (settledAt < 0 && statue.settled()) settledAt = i;
        }
        require(statue.asleep() && statue.settled() && settledAt >= 0, "Standing corpse never settled into pass-through rest");
        statue.wake();
        require(!statue.asleep() && !statue.settled(), "Waking a corpse clears settled pass-through state");
        for (int i = 0; i < 600 && !statue.asleep(); i++) statue.tick(FLOOR);
        require(statue.asleep() && statue.settled(), "Re-woken corpse never settled back down");
        require(top(statue) < 1, "Standing corpse did not collapse flat: " + top(statue));
        Vector3f correction = new Vector3f();
        require(CorpseRig.project(new CorpseRig.Box(0, -2, -2, .01F, 2, 2),
                new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0), correction) && correction.x < -1,
                "Thin wall tunneling");
        System.out.println("Articulated corpse checks passed: varied NPC falls, 11 rigs, stairs, tiled, topple, long fall, thin wall, pose round trip, flesh head lock.");
    }

    private static void checkNpcMotion() {
        Vector3f movement = new Vector3f(80, 30, -60);
        Vector3f hit = new Vector3f(0, 0, -1);
        NpcCorpseMotion bounded = new NpcCorpseMotion(41, 0, movement, hit);
        require(new Vector3f(bounded.velocity).mul(1, 0, 1).length() <= .80001F,
                "NPC inherited knockback can launch a corpse");
        require(bounded.velocity.y <= 1.6F, "NPC inherited upward speed is unbounded");
        require(movement.equals(new Vector3f(80, 30, -60)) && hit.equals(new Vector3f(0, 0, -1)),
                "NPC motion modified its caller's input");
        NpcCorpseMotion falling = new NpcCorpseMotion(41, 0, new Vector3f(0, -8, 0), hit);
        require(falling.velocity.y == -8, "NPC discarded inherited downward speed");
        for (int seed = 0; seed < 24; seed++) {
            NpcCorpseMotion still = new NpcCorpseMotion(seed, .7F, new Vector3f(), hit);
            require(still.velocity.lengthSquared() == 0, "A hit added a translational death fling");
            require(still.direction.dot(hit) > .9F, "NPC tipped towards its attacker");
            require(Math.abs(still.direction.length() - 1) < 1e-6F, "Invalid NPC fall direction");
            NpcCorpseMotion walking = new NpcCorpseMotion(seed, .7F, new Vector3f(2, 0, 0), new Vector3f());
            require(walking.direction.x > .9F, "Moving NPC ignored its direction of travel");
        }
        CorpseRig first = npcRig(41, .7F, new Vector3f(), hit);
        CorpseRig same = npcRig(41, .7F, new Vector3f(), hit);
        CorpseRig other = npcRig(42, .7F, new Vector3f(), hit);
        CorpsePose a = new CorpsePose(6), b = new CorpsePose(6), c = new CorpsePose(6);
        first.pose(a.positions, a.rotations);
        other.pose(c.positions, c.rotations);
        require(java.util.Arrays.equals(a.encode(), c.encode()), "Seed teleported the initial body pose");
        for (int tick = 0; tick < 80; tick++) {
            first.tick(FLOOR); same.tick(FLOOR); other.tick(FLOOR);
            first.pose(a.positions, a.rotations); same.pose(b.positions, b.rotations);
            require(java.util.Arrays.equals(a.encode(), b.encode()), "NPC seed is not reproducible");
        }
        other.pose(c.positions, c.rotations);
        require(new Vector3f(0, 1, 0).rotate(first.bodies[0].rotation).dot(hit) > .2F,
                "NPC physics fell towards the attacker despite the selected direction");
        require(!java.util.Arrays.equals(a.encode(), c.encode()), "Different seeds produced identical falls");
        require(Math.abs(relativeFrame(a, 0, 2).dot(relativeFrame(c, 0, 2))) < .999F,
                "NPC variation only rotated the whole body; the arms stayed identical");
        System.out.println("NPC motion: bounded inheritance, no added fling, hit/travel direction, initial continuity and seeded asymmetry passed.");
    }

    private static Quaternionf relativeFrame(CorpsePose frame, int parent, int child) {
        return new Quaternionf(frame.rotations[parent]).conjugate().mul(frame.rotations[child]);
    }

    /** A firing line is the common case: same facing, movement, hit and terrain.
     * Compare limbs in the torso frame so a different root yaw cannot pass. */
    private static void checkNpcRestingVariety() {
        var poses = new java.util.ArrayList<CorpsePose>();
        var distinct = new java.util.ArrayList<CorpsePose>();
        java.util.Random seeds = new java.util.Random(19843);
        float armRange = 0, legRange = 0;
        for (int sample = 0; sample < 32; sample++) {
            CorpseRig rig = npcRig(seeds.nextInt(), .7F, new Vector3f(), new Vector3f(0, 0, -1));
            for (int tick = 0; tick < 600 && !rig.asleep(); tick++) rig.tick(FLOOR);
            require(rig.asleep(), "Firing-line corpse never settled: " + sample);
            CorpsePose pose = new CorpsePose(6);
            rig.pose(pose.positions, pose.rotations);
            for (CorpsePose previous : poses) {
                for (int bone = 2; bone < 6; bone++) {
                    float angle = 2 * (float) Math.acos(Math.min(1,
                            Math.abs(relativeFrame(pose, 0, bone).dot(relativeFrame(previous, 0, bone)))));
                    if (bone < 4) armRange = Math.max(armRange, angle);
                    else legRange = Math.max(legRange, angle);
                }
            }
            boolean similar = false;
            for (CorpsePose previous : distinct) {
                float squaredAngles = 0;
                for (int bone = 2; bone < 6; bone++) {
                    float angle = 2 * (float) Math.acos(Math.min(1,
                            Math.abs(relativeFrame(pose, 0, bone).dot(relativeFrame(previous, 0, bone)))));
                    squaredAngles += angle * angle;
                }
                if (Math.sqrt(squaredAngles / 4) < Math.toRadians(10)) similar = true;
            }
            if (!similar) distinct.add(pose);
            poses.add(pose);
        }
        System.out.printf("NPC firing-line resting variety: arms=%.1f degrees, legs=%.1f degrees, distinct=%d/32%n",
                Math.toDegrees(armRange), Math.toDegrees(legRange), distinct.size());
        require(armRange > Math.toRadians(45), "Same-direction deaths left the arms in almost the same pose");
        require(legRange > Math.toRadians(20), "Same-direction deaths left the legs in almost the same pose");
        require(distinct.size() >= 6, "Only a few outliers differed; most same-direction corpses shared one pose");
    }

    private static CorpseRig npcRig(int seed, float yaw, Vector3f movement, Vector3f hit) {
        return new CorpseRig(CorpseSkeleton.NPC, 1, yaw, movement,
                new NpcCorpseMotion(seed, yaw, movement, hit));
    }

    private static void checkNpcFalls() {
        var tiled = new java.util.ArrayList<CorpseRig.Box>();
        for (int x = -4; x < 4; x++) for (int z = -4; z < 4; z++)
            tiled.add(new CorpseRig.Box(x, -2, z, x + 1, 0, z + 1));
        List<List<CorpseRig.Box>> scenes = List.of(FLOOR, List.copyOf(tiled),
                List.of(FLOOR.get(0), new CorpseRig.Box(.5F, 0, -2, 2, .5F, 2),
                        new CorpseRig.Box(1, .5F, -2, 2, 1, 2)),
                List.of(FLOOR.get(0), new CorpseRig.Box(.65F, 0, -3, 1, 3, 3)));
        int directions = 0;
        for (int scene = 0; scene < scenes.size(); scene++) for (int seed = 0; seed < 24; seed++) {
            float angle = seed * (float) (Math.PI / 12);
            Vector3f hit = new Vector3f((float) Math.sin(angle), 0, (float) Math.cos(angle));
            Vector3f movement = seed % 3 == 0 ? new Vector3f(hit).mul(2) : new Vector3f();
            float yaw = seed * .47F;
            CorpseRig rig = npcRig(seed, yaw, movement, seed % 4 == 0 ? new Vector3f() : hit);
            CorpsePose frame = new CorpsePose(6);
            String label = "NPC scene=" + scene + " seed=" + seed;
            for (int tick = 0; tick < 600 && !rig.asleep(); tick++) {
                rig.tick(scenes.get(scene));
                rig.pose(frame.positions, frame.rotations);
                for (int bone = 0; bone < 6; bone++) {
                    require(frame.positions[bone].isFinite() && frame.rotations[bone].isFinite(), label + " nonfinite frame");
                    require(Math.hypot(frame.positions[bone].x, frame.positions[bone].z) < 3,
                            label + " body flew away");
                    int parent = CorpseSkeleton.NPC.bodyParent[bone];
                    if (parent < 0) continue;
                    Vector3f anchor = new Vector3f(CorpseSkeleton.NPC.restPosition[bone])
                            .sub(CorpseSkeleton.NPC.restPosition[parent]).rotate(frame.rotations[parent])
                            .add(frame.positions[parent]);
                    require(anchor.distance(frame.positions[bone]) < .05F, label + " separated joint at tick " + tick);
                }
                require(top(rig) < (scene == 2 ? 3.1F : 2.15F), label + " body launched upwards");
            }
            require(rig.asleep(), label + " never settled");
            Vector3f corner = new Vector3f();
            for (var body : rig.bodies) for (int c = 0; c < 8; c++) {
                corner.set((c & 1) == 0 ? -body.half.x : body.half.x,
                        (c & 2) == 0 ? -body.half.y : body.half.y,
                        (c & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
                require(corner.y > -.035F, label + " settled under the floor");
            }
            if (scene == 0) {
                require(top(rig) < 1, label + " remained upright");
                Vector3f up = new Vector3f(0, 1, 0).rotate(rig.bodies[0].rotation);
                if (Math.abs(up.x) > Math.abs(up.z)) directions |= up.x > 0 ? 1 : 2;
                else directions |= up.z > 0 ? 4 : 8;
            }
        }
        require(directions == 15, "NPCs did not settle in all four fall directions: " + directions);
        System.out.println("NPC falls: 96 seeded rigs on floor, block seams, stairs and near a wall; joints, travel, sleep and four resting directions passed.");
    }
    private static void checkFleshHeadLock() {
        CorpseSkeleton skeleton = CorpseSkeleton.mutant("flesh");
        CorpseRig rig = new CorpseRig(skeleton, 1.5F / skeleton.height, .4F, new Vector3f(1.5F, .2F, .4F));
        CorpsePose pose = new CorpsePose(skeleton.bones.length);
        Quaternionf restHead = relative(skeleton, 0, 11);
        Quaternionf restMuzzle = relative(skeleton, 11, 13);
        Quaternionf restSnout = relative(skeleton, 13, 14);
        Quaternionf actual = new Quaternionf();
        for (int tick = 0; tick < 400; tick++) {
            rig.tick(FLOOR);
            rig.pose(pose.positions, pose.rotations);
            require(aligned(restHead, actual.set(pose.rotations[0]).conjugate().mul(pose.rotations[11])),
                    "flesh head folded at tick " + tick);
            require(aligned(restMuzzle, actual.set(pose.rotations[11]).conjugate().mul(pose.rotations[13])),
                    "flesh muzzle folded at tick " + tick);
            require(aligned(restSnout, actual.set(pose.rotations[13]).conjugate().mul(pose.rotations[14])),
                    "flesh snout folded at tick " + tick);
        }
        System.out.println("Flesh head lock: 400 frames, head/muzzle/snout stayed on the torso.");
    }

    /** All 10 mutants with MutantCollapseDrive: anatomical spine rigidity, variety and weapon knockback. */
    private static void checkMutantCollapseDrives() {
        Vector3f hit = new Vector3f(0, 0, 1);
        DeathImpact rifle = new DeathImpact(hit, 0.65F, 0.35F, 0.85F, false, false, false);
        for (String kind : List.of("boar", "cat", "chimera", "dog", "flesh", "krovosos",
                "pseudodog", "pseudogigant", "snork", "tushkan")) {
            CorpseSkeleton sk = CorpseSkeleton.mutant(kind);
            CorpseRig rig = new CorpseRig(sk, 1.0F, 0.3F, new Vector3f(0.4F, 0, 1.2F),
                    new MutantCollapseDrive(kind, sk, 101, 0.3F, new Vector3f(0.4F, 0, 1.2F), rifle));
            for (int t = 0; t < 400 && !rig.asleep(); t++) rig.tick(FLOOR);
            require(rig.asleep(), "Mutant drive " + kind + " never settled");
            Vector3f restUp = new Vector3f(0, 1, 0).rotate(new Quaternionf(sk.restRotation[0]).conjugate());
            float settledUpY = new Vector3f(restUp).rotate(rig.bodies[0].rotation).y;
            require(settledUpY <= 0.55F, "Mutant drive " + kind + " froze standing upright: upY=" + settledUpY);
            // Verify spine segments hold anatomical structure (never folding > 30° per vertebra like cloth).
            for (int i = 0; i < sk.bones.length; i++) {
                if (!sk.bones[i].active() || !"spine".equals(sk.bones[i].role())) continue;
                int p = sk.bodyParent[i];
                if (p < 0) continue;
                Quaternionf rest = relative(sk, p, i);
                Quaternionf actual = new Quaternionf(rig.bodies[p].rotation).conjugate().mul(rig.bodies[i].rotation);
                float bend = 2 * (float) Math.acos(Math.min(1, Math.abs(rest.dot(actual))));
                require(bend < 0.55F, kind + " spine bone " + i + " folded like cloth: bend=" + bend);
            }
        }
        // Bloodsucker & snork: different seeds produce distinct poses; shotgun pushes further than pistol.
        for (String kind : List.of("krovosos", "snork")) {
            CorpseSkeleton sk = CorpseSkeleton.mutant(kind);
            DeathImpact weak = new DeathImpact(hit, 0.6F, 0F, 0.25F, false, false, false);
            DeathImpact strong = new DeathImpact(hit, 0.6F, 0F, 1.35F, false, false, false);
            CorpseRig a = new CorpseRig(sk, 1.0F, 0F, new Vector3f(),
                    new MutantCollapseDrive(kind, sk, 17, 0F, new Vector3f(), weak));
            CorpseRig b = new CorpseRig(sk, 1.0F, 0F, new Vector3f(),
                    new MutantCollapseDrive(kind, sk, 29, 0F, new Vector3f(), strong));
            for (int t = 0; t < 400 && (!a.asleep() || !b.asleep()); t++) {
                a.tick(FLOOR);
                b.tick(FLOOR);
            }
            require(a.asleep() && b.asleep(), kind + " varied drives never settled");
            require(b.bodies[0].position.z > a.bodies[0].position.z + 0.15F,
                    kind + " shotgun impact did not push further than pistol");
            CorpsePose pa = new CorpsePose(sk.bones.length), pb = new CorpsePose(sk.bones.length);
            a.pose(pa.positions, pa.rotations);
            b.pose(pb.positions, pb.rotations);
            require(!java.util.Arrays.equals(pa.encode(), pb.encode()), kind + " seeds produced identical poses");
        }
        System.out.println("Mutant collapse drives: all 10 species rigid spine, bloodsucker/snork variety & knockback passed.");
    }

    /** Snork standing/pouncing regression: no spawn pop from floor overlap and no ceiling launch mid-leap. */
    private static void checkSnorkCollapseAndPounce() {
        CorpseSkeleton sk = CorpseSkeleton.mutant("snork");
        DeathImpact shotgun = new DeathImpact(new Vector3f(0, 0, -1), 0.6F, 0.1F, 1.35F, false, false, false);
        for (int seed : new int[] {7, 17, 42, 101}) {
            CorpseRig rig = new CorpseRig(sk, 1.0F, 0F, new Vector3f(),
                    new MutantCollapseDrive("snork", sk, seed, 0F, new Vector3f(), shotgun));
            float peakTop = 0;
            for (int t = 0; t < 300 && !rig.asleep(); t++) {
                rig.tick(FLOOR);
                peakTop = Math.max(peakTop, top(rig));
            }
            require(rig.asleep(), "Standing snork never settled for seed " + seed);
            require(peakTop < 1.15F, "Standing snork popped upward on death: peakTop=" + peakTop);
            require(top(rig) < 0.90F, "Standing snork settled sitting upright: top=" + top(rig));
        }

        // Mid-lunge snork killed by an oncoming shotgun blast must keep bounded inertia, not hit the ceiling.
        Vector3f pounceVel = CorpseBalance.scaleMutantVelocity(0.0D, 0.56D, 0.90D).mul(20F);
        require(pounceVel.y <= 1.55F && pounceVel.z <= 4.05F, "Scaled pounce velocity too high: " + pounceVel);
        CorpseRig pounce = new CorpseRig(sk, 1.0F, 0F, pounceVel,
                new MutantCollapseDrive("snork", sk, 17, 0F, pounceVel, shotgun));
        float peakPounceTop = 0;
        for (int t = 0; t < 300 && !pounce.asleep(); t++) {
            pounce.tick(FLOOR);
            peakPounceTop = Math.max(peakPounceTop, top(pounce));
        }
        require(pounce.asleep(), "Pouncing snork never settled");
        require(peakPounceTop < 1.35F, "Pouncing snork launched into the ceiling: peakTop=" + peakPounceTop);
        require(Math.hypot(pounce.bodies[0].position.x, pounce.bodies[0].position.z) < 2.8F,
                "Pouncing snork flew across the room: z=" + pounce.bodies[0].position.z);
        System.out.println("Snork collapse & mid-lunge regression: floor depenetration, seated posture and ceiling-launch checks passed.");
    }

    /** Regression for self-exciting limit() / collidePair() limb & root spinning on mutants. */
    private static void checkNoMutantSpin() {
        for (String kind : List.of("tushkan", "boar", "pseudogigant", "dog", "snork", "chimera")) {
            CorpseSkeleton sk = CorpseSkeleton.mutant(kind);
            var rng = new java.util.Random(kind.hashCode() + 999);
            int root = 0;
            while (root < sk.bones.length && !sk.bones[root].active()) root++;
            for (int trial = 0; trial < 20; trial++) {
                int seed = rng.nextInt();
                float yaw = rng.nextFloat() * (float) (Math.PI * 2);
                float hAng = rng.nextFloat() * (float) (Math.PI * 2);
                Vector3f hit = new Vector3f((float) Math.sin(hAng), 0, (float) Math.cos(hAng));
                Vector3f vel = new Vector3f((rng.nextFloat() - 0.5F) * 4F, rng.nextFloat() * 1.5F,
                        (rng.nextFloat() - 0.5F) * 4F);
                DeathImpact imp = new DeathImpact(hit, rng.nextFloat(), rng.nextFloat() * 2 - 1,
                        rng.nextFloat() * 1.6F, rng.nextBoolean(), rng.nextFloat() < 0.15F, rng.nextFloat() < 0.15F);
                CorpseRig rig = new CorpseRig(sk, 1.0F, yaw, vel,
                        new MutantCollapseDrive(kind, sk, seed, yaw, vel, imp));
                Quaternionf[] prev = new Quaternionf[rig.bodies.length];
                float[] deg = new float[rig.bodies.length];
                for (int b = 0; b < rig.bodies.length; b++) {
                    if (rig.bodies[b] != null) prev[b] = new Quaternionf(rig.bodies[b].rotation);
                }
                for (int t = 0; t < 500 && !rig.asleep(); t++) {
                    rig.tick(FLOOR);
                    if (t >= 35) {
                        for (int b = 0; b < rig.bodies.length; b++) {
                            if (rig.bodies[b] == null) continue;
                            deg[b] += (float) Math.toDegrees(2F * Math.acos(
                                    Math.min(1F, Math.abs(prev[b].dot(rig.bodies[b].rotation)))));
                        }
                    }
                    for (int b = 0; b < rig.bodies.length; b++) {
                        if (rig.bodies[b] != null) prev[b].set(rig.bodies[b].rotation);
                    }
                }
                require(rig.asleep(), "Mutant spin regression: " + kind + " trial=" + trial + " never settled");
                require(deg[root] < 270F, "Mutant spin regression: " + kind + " trial=" + trial
                        + " spun root by " + deg[root] + " deg after tick 35");
                float maxLimb = 0F;
                for (int b = 0; b < deg.length; b++) if (b != root) maxLimb = Math.max(maxLimb, deg[b]);
                require(maxLimb < 540F, "Mutant spin regression: " + kind + " trial=" + trial
                        + " spun limb by " + maxLimb + " deg after tick 35");
            }
        }
        System.out.println("Mutant spin regression: 120 varied mutant deaths settled without root or limb spinning.");
    }

    /** Wall-clock smoother must keep 144 FPS motion continuous across jittery 20 Hz updates. */
    private static void checkPoseSmoothing() {
        CorpsePoseSmoother smoother = new CorpsePoseSmoother();
        CorpsePose initial = new CorpsePose(1);
        initial.positions[0].set(0, 0, 0);
        smoother.reset(initial, 0L);

        // Simulate 20 server updates (1.0 s) arriving with +/-7 ms jitter and a 37 ms phase offset.
        long[] jitterMs = {0, 4, -5, 6, -3, 7, -6, 2, -4, 5, -7, 3, -2, 6, -5, 4, -3, 2, -1, 0};
        long[] arrivals = new long[20];
        for (int i = 0; i < 20; i++) {
            arrivals[i] = (37L + (i + 1) * 50L + jitterMs[i]) * 1_000_000L;
        }
        int nextPacket = 0;
        long frameStep = 6_944_444L; // 144 FPS
        float prevX = 0F;
        int stallFrames = 0;
        float maxStep = 0F;
        CorpsePose incoming = new CorpsePose(1);
        for (long t = 0L; t <= 1_200_000_000L; t += frameStep) {
            while (nextPacket < arrivals.length && arrivals[nextPacket] <= t) {
                incoming.positions[0].set(nextPacket + 1, 0, 0);
                smoother.push(incoming, arrivals[nextPacket]);
                nextPacket++;
            }
            CorpsePose sampled = smoother.sample(t);
            require(sampled != null, "Smoother returned null after reset");
            float x = sampled.positions[0].x;
            float step = x - prevX;
            require(step >= -1e-5F, "Smoother moved backwards: step=" + step);
            if (t > arrivals[0] + 60_000_000L && t < arrivals[arrivals.length - 1] - 20_000_000L) {
                if (step < 0.01F) stallFrames++;
                maxStep = Math.max(maxStep, step);
            }
            prevX = x;
        }
        // Ideal 144 FPS step for 1.0 unit per 50 ms is 0.1389. No frame should teleport (> 0.28) or stall.
        require(maxStep < 0.28F, "Smoother teleported on packet arrival: maxStep=" + maxStep);
        require(stallFrames <= 2, "Smoother stalled between packets (low-FPS stutter): stalls=" + stallFrames);
        // Once packets stop, the pose must converge bit-exact to the last server frame so GPU caching engages.
        CorpsePose settledA = smoother.sample(1_500_000_000L);
        require(Math.abs(settledA.positions[0].x - 20F) < 1e-6F, "Smoother did not reach final pose: " + settledA.positions[0].x);
        float settledX = settledA.positions[0].x;
        CorpsePose settledB = smoother.sample(1_600_000_000L);
        require(settledB.positions[0].x == settledX, "Settled pose kept drifting");
        System.out.printf("Pose smoother (144 FPS + jitter): maxStep=%.3f stalls=%d final=%.1f passed.%n",
                maxStep, stallFrames, settledX);
    }
    private static Quaternionf relative(CorpseSkeleton skeleton, int parent, int child) {
        return new Quaternionf(skeleton.restRotation[parent]).conjugate().mul(skeleton.restRotation[child]);
    }
    private static boolean aligned(Quaternionf rest, Quaternionf actual) {
        return Math.abs(rest.dot(actual)) > .99F;
    }
    private static void checkNpcRendering() {
        CorpseRig rig = new CorpseRig(CorpseSkeleton.NPC, 1, .73F, new Vector3f());
        CorpsePose frame = new CorpsePose(6);
        for (int tick = 0; tick < 400; tick++) {
            rig.tick(FLOOR);
            rig.pose(frame.positions, frame.rotations);
            for (int i = 0; i < 6; i++) {
                Vector3f pivot = NpcCorpseTransform.pivot(frame.positions[i]).div(16);
                Vector3f angles = NpcCorpseTransform.angles(frame.rotations[i]);
                Quaternionf rotation = new Quaternionf().rotationZYX(angles.z, angles.y, angles.x);
                var bone = CorpseSkeleton.NPC.bones[i];
                for (int corner = 0; corner < 8; corner++) {
                    Vector3f local = new Vector3f(bone.center()).add(
                            (corner & 1) == 0 ? -bone.half().x : bone.half().x,
                            (corner & 2) == 0 ? -bone.half().y : bone.half().y,
                            (corner & 4) == 0 ? -bone.half().z : bone.half().z);
                    Vector3f expected = new Vector3f(local).rotate(frame.rotations[i]).add(frame.positions[i]);
                    Vector3f rendered = new Vector3f(local).mul(-1, -1, 1)
                            .rotate(rotation).add(pivot).mul(-1, -1, 1);
                    require(rendered.distance(expected) < .00001F,
                            "NPC rendered corner detached from physics at tick " + tick + ", bone " + i);
                }
            }
        }
        System.out.println("NPC render/physics alignment: 400 frames, all six bones and corners passed.");
    }
    private static void simulate(String name, CorpseSkeleton skeleton, float scale, List<CorpseRig.Box> terrain) {
        CorpseRig rig = new CorpseRig(skeleton, scale, .4F, new Vector3f(1.5F, .2F, .4F));
        CorpsePose pose = new CorpsePose(skeleton.bones.length);
        rig.pose(pose.positions, pose.rotations);
        Quaternionf facing = new Quaternionf().rotationY(.4F);
        for (int i = 0; i < skeleton.bones.length; i++) {
            Vector3f expected = new Vector3f(skeleton.restPosition[i]).add(0, -skeleton.minY, 0).mul(scale).rotate(facing);
            require(expected.distance(pose.positions[i]) < .0001F, name + " initial bone origin differs from idle asset");
            Quaternionf rotation = new Quaternionf(facing).mul(skeleton.restRotation[i]);
            require(Math.abs(rotation.dot(pose.rotations[i])) > .9999F, name + " initial bone rotation differs from idle asset");
        }
        CorpsePose decoded = CorpsePose.decode(pose.encode());
        for (int i = 0; i < skeleton.bones.length; i++)
            require(pose.positions[i].distance(decoded.positions[i]) < 1e-6, name + " frame round trip");
        for (int i = 0; i < 400; i++) rig.tick(terrain);
        rig.pose(pose.positions, pose.rotations);
        float lowest = Float.POSITIVE_INFINITY, highest = -lowest, gap = 0;
        Vector3f point = new Vector3f();
        for (int i = 0; i < rig.bodies.length; i++) {
            var body = rig.bodies[i];
            if (body == null) continue;
            require(body.position.isFinite() && body.position.length() < 30, name + " exploded");
            for (int c = 0; c < 8; c++) {
                point.set((c & 1) == 0 ? -body.half.x : body.half.x,
                        (c & 2) == 0 ? -body.half.y : body.half.y,
                        (c & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
                lowest = Math.min(lowest, point.y); highest = Math.max(highest, point.y);
            }
            int parent = skeleton.bodyParent[i];
            if (parent >= 0) {
                point.set(skeleton.restPosition[i]).sub(skeleton.restPosition[parent])
                        .rotate(new Quaternionf(skeleton.restRotation[parent]).conjugate()).mul(scale)
                        .rotate(pose.rotations[parent]).add(pose.positions[parent]);
                gap = Math.max(gap, point.distance(pose.positions[i]));
            }
        }
        System.out.printf("%s: bottom=%.4f top=%.3f jointGap=%.4f asleep=%s%n", name, lowest, highest, gap, rig.asleep());
        if (!rig.asleep()) for (var body : rig.bodies) if (body != null)
            System.out.printf("  drift=%g rotationDot=%g speed=%g contact=%s%n", body.position.distance(body.tickPosition),
                    body.rotation.dot(body.tickRotation), body.velocity.length(), body.contact);
        require(lowest > -.035F, name + " penetrated floor: " + lowest);
        require(gap < .05F, name + " joint separated: " + gap);
        require(highest < (name.equals("stairs") ? 2.5F : name.equals("npc") ? 1F : 2),
                name + " floated");
        require(rig.asleep(), name + " never settled");
        rig.wake();
        var tracked = java.util.Arrays.stream(rig.bodies).filter(body -> body != null).findFirst().orElseThrow();
        float y = tracked.position.y;
        for (int i = 0; i < 20; i++) rig.tick(List.of());
        require(!rig.asleep(), name + " did not wake when support removed");
        require(tracked.position.y < y - 1, name + " lost support but did not fall");
    }
    private static float top(CorpseRig rig) {
        Vector3f point = new Vector3f();
        float highest = Float.NEGATIVE_INFINITY;
        for (var body : rig.bodies) {
            if (body == null) continue;
            for (int c = 0; c < 8; c++) {
                point.set((c & 1) == 0 ? -body.half.x : body.half.x,
                        (c & 2) == 0 ? -body.half.y : body.half.y,
                        (c & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
                highest = Math.max(highest, point.y);
            }
        }
        return highest;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
