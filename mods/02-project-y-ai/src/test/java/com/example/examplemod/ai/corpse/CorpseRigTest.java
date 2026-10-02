package com.example.examplemod.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;

/** Offline numerical/asset/network regression checks. No Minecraft bootstrap. */
public final class CorpseRigTest {
    private static final List<CorpseRig.Box> FLOOR = List.of(new CorpseRig.Box(-30, -2, -30, 30, 0, 30));
    public static void main(String[] args) {
        checkNpcRendering();
        checkFleshHeadLock();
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
        for (int i = 0; i < 250; i++) falling.tick(List.of());
        require(!falling.asleep(), "Long fall froze on a timer");
        CorpseRig statue = new CorpseRig(CorpseSkeleton.NPC, 1, 0, new Vector3f());
        for (int i = 0; i < 600; i++) statue.tick(FLOOR);
        require(statue.asleep(), "Standing corpse never toppled into rest");
        require(top(statue) < 1, "Standing corpse did not collapse flat: " + top(statue));
        Vector3f correction = new Vector3f();
        require(CorpseRig.project(new CorpseRig.Box(0, -2, -2, .01F, 2, 2),
                new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0), correction) && correction.x < -1,
                "Thin wall tunneling");
        System.out.println("Articulated corpse checks passed: 11 rigs, stairs, tiled, topple, long fall, thin wall, pose round trip, flesh head lock.");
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
