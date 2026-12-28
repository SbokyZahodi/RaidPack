package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;

/**
 * Articulated rigid boxes with positional joints, asymmetric anatomical angular
 * limits, ligament viscosity and anti-statue topple protection.
 * Position-based projection follows Mueller et al., PBDBodies (2020).
 * No Minecraft classes: exercised directly by offline terrain tests.
 */
public final class CorpseRig {
    private static final int SUBSTEPS = 8, ITERATIONS = 10;
    private static final float H = .05F / SUBSTEPS;
    /** Joints wider than this are visibly detached; the solver keeps waking to weld them. */
    private static final float MAX_JOINT_GAP = .05F;
    /** Steering is a muscle reflex, not a launch: keep it under the omega cap. */
    private static final float MAX_STEER = 10;
    /** Losing knee support speeds the trunk up; it must not become a slingshot. */
    private static final float MAX_DROP = 3.2F;
    /** A raised human torso cannot sleep while steeper than ~30° above horizontal (60° from vertical). */
    private static final float MAX_UNSUPPORTED_NPC_UP = .50F;
    /** Begin releasing loose NPC limbs after the torso tilts about 30 degrees. */
    private static final float LIMB_RELEASE_UP = .86F;
    private static final int LIMB_RELEASE_TICKS = 6;
    /** Hard cap on humanoid anti-statue kicks so wedged corpses cannot spin forever. */
    private static final int MAX_NPC_RAISED_TICKS = 45;

    public record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        public boolean contains(Vector3f p) {
            return p.x > minX && p.x < maxX && p.y > minY && p.y < maxY && p.z > minZ && p.z < maxZ;
        }
    }

    public static final class Body {
        public final Vector3f position = new Vector3f(), half, center;
        public final Quaternionf rotation = new Quaternionf();
        final Vector3f old = new Vector3f(), velocity = new Vector3f(), omega = new Vector3f(), inverseInertia;
        final Quaternionf oldRotation = new Quaternionf();
        final Vector3f tickPosition = new Vector3f();
        final Vector3f wallNormal = new Vector3f();
        final Quaternionf tickRotation = new Quaternionf();
        final float inverseMass;
        final float stiffness;
        boolean contact, supported;

        Body(CorpseSkeleton.Bone bone, float scale) {
            half = new Vector3f(bone.half()).mul(scale);
            center = new Vector3f(bone.center()).mul(scale);
            float density = bone.density() > 0 && Float.isFinite(bone.density()) ? bone.density() : 1.0F;
            float mass = Math.max(.004F, density * 100 * half.x * half.y * half.z);
            inverseMass = 1 / mass;
            stiffness = Math.max(0F, Math.min(1F, bone.stiffness()));
            inverseInertia = new Vector3f(
                    3 / (mass * (half.y * half.y + half.z * half.z)),
                    3 / (mass * (half.x * half.x + half.z * half.z)),
                    3 / (mass * (half.x * half.x + half.y * half.y)));
        }
    }

    public final CorpseSkeleton skeleton;
    public final Body[] bodies;
    public final float scale;
    private final int rootBody;
    private final boolean humanoid;
    private final float mutantRollSign;
    private final Vector3f rootUp, rootFwd;
    private final Vector3f[] parentAnchor;
    private final Quaternionf[] restRelative;
    private final boolean[][] selfPairs;
    private final boolean[] limbFloating;
    private final float toppleStrength;
    private final Vector3f npcFallDirection;
    private final Vector3f npcToppleDir = new Vector3f();
    /** Muscle tone, impact and collapse choreography; supported for both NPCs and mutants. */
    private final CorpseDrive drive;
    private final Vector3f steer = new Vector3f(), drop = new Vector3f();
    private final Vector3f a = new Vector3f(), b = new Vector3f(), n = new Vector3f(), r = new Vector3f();
    private final Vector3f torque = new Vector3f(), inertia = new Vector3f(), impulse = new Vector3f();
    private final Vector3f point = new Vector3f(), before = new Vector3f(), correction = new Vector3f();
    private final Vector3f cand = new Vector3f(), bestDir = new Vector3f();
    private final Quaternionf q = new Quaternionf(), dq = new Quaternionf();
    private final Vector3f sa = new Vector3f(), sb = new Vector3f(), sc = new Vector3f(), sd = new Vector3f();
    private final Vector3f u = new Vector3f(), v = new Vector3f(), w = new Vector3f();
    private final Vector3f closestA = new Vector3f(), closestB = new Vector3f();
    private int quietTicks;
    private int ticksRun;
    private int massRest;
    private int groundRest, torsoRest;
    private int releaseTick;
    private int raisedTicks, mutantSideTicks;
    private boolean npcToppled, mutantToppleActive, mutantToppled;
    private int floatingLimbTicks;
    private float lastUpY = 1F;
    private float speedAverage;
    private boolean asleep;

    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity) {
        this(skeleton, scale, yaw, velocity, skeleton == CorpseSkeleton.NPC
                ? new NpcCorpseMotion(0, yaw, velocity, new Vector3f()) : null, null);
    }

    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity,
                     NpcCorpseMotion npcMotion) {
        this(skeleton, scale, yaw, velocity, npcMotion, null);
    }

    /** Mutant rig with an optional collapse/impact drive. */
    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity,
                     CorpseDrive drive) {
        this(skeleton, scale, yaw, velocity, skeleton == CorpseSkeleton.NPC
                ? new NpcCorpseMotion(0, yaw, velocity, new Vector3f()) : null, drive);
    }

    /**
     * Full rig constructor: humanoids pair {@link NpcCorpseMotion} with a collapse drive;
     * mutants pass {@code npcMotion == null} and may also attach a {@link CorpseDrive}.
     */
    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity,
                     NpcCorpseMotion npcMotion, CorpseDrive drive) {
        if ((skeleton == CorpseSkeleton.NPC) != (npcMotion != null))
            throw new IllegalArgumentException("NPC motion requires the humanoid skeleton");
        this.drive = drive;
        this.skeleton = skeleton;
        this.scale = scale;
        this.humanoid = skeleton == CorpseSkeleton.NPC;
        this.mutantRollSign = Math.sin(yaw * 3.7F + 0.5F) >= 0 ? 1F : -1F;
        toppleStrength = humanoid ? .85F : .65F;
        npcFallDirection = npcMotion == null ? null : new Vector3f(npcMotion.direction);
        bodies = new Body[skeleton.bones.length];
        parentAnchor = new Vector3f[bodies.length];
        restRelative = new Quaternionf[bodies.length];
        selfPairs = new boolean[bodies.length][bodies.length];
        limbFloating = new boolean[bodies.length];

        Vector3f fling = new Vector3f(npcMotion == null ? velocity : npcMotion.velocity);
        if (!humanoid && drive == null && fling.x * fling.x + fling.z * fling.z < 1F) {
            fling.x += Math.cos(yaw + .9F) * 1.7F;
            fling.z += Math.sin(yaw + .9F) * 1.7F;
        }
        Quaternionf facing = new Quaternionf().rotationY(yaw);
        Quaternionf stance = new Quaternionf();
        Vector3f linImp = new Vector3f(), angImp = new Vector3f();
        int root = -1;
        for (int i = 0; i < bodies.length; i++) {
            if (!skeleton.bones[i].active()) continue;
            if (root < 0) root = i;
            Body body = bodies[i] = new Body(skeleton.bones[i], scale);
            body.velocity.set(fling);
            if (!humanoid && drive == null) {
                body.omega.set(fling.z, 0, -fling.x).mul(.25F);
            } else if (humanoid && drive == null) {
                body.omega.set(npcMotion.angularVelocity(i));
            }
            if (drive != null) {
                linImp.zero();
                angImp.zero();
                drive.initialImpulse(i, linImp, angImp);
                if (linImp.isFinite()) body.velocity.add(linImp);
                if (angImp.isFinite()) body.omega.add(angImp);
                cap(body.velocity, 18);
                cap(body.omega, 14);
            }
            stance.identity();
            if (drive != null) drive.stance(i, stance);
            int parent = skeleton.bodyParent[i];
            if (parent >= 0) {
                parentAnchor[i] = new Vector3f(skeleton.restPosition[i]).sub(skeleton.restPosition[parent])
                        .rotate(new Quaternionf(skeleton.restRotation[parent]).conjugate()).mul(scale)
                        .sub(bodies[parent].center);
                restRelative[i] = new Quaternionf(skeleton.restRotation[parent]).conjugate().mul(skeleton.restRotation[i]);
                Body p = bodies[parent];
                body.rotation.set(p.rotation).mul(restRelative[i]).mul(stance).normalize();
                a.set(parentAnchor[i]).rotate(p.rotation).add(p.position);
                body.position.set(a).add(n.set(body.center).rotate(body.rotation));
            } else {
                body.rotation.set(facing).mul(skeleton.restRotation[i]).mul(stance).normalize();
                body.position.set(skeleton.restPosition[i]).add(0, -skeleton.minY, 0).mul(scale).rotate(facing);
                body.position.add(n.set(body.center).rotate(body.rotation));
            }
        }
        if (root < 0) throw new IllegalArgumentException("Skeleton has no bodies");
        rootBody = root;
        Quaternionf inverseRest = new Quaternionf(skeleton.restRotation[root]).conjugate();
        rootUp = new Vector3f(0, 1, 0).rotate(inverseRest);
        rootFwd = new Vector3f(0, 0, 1).rotate(inverseRest);
        for (int i = 0; i < bodies.length; i++) for (int j = i + 1; j < bodies.length; j++) {
            if (bodies[i] == null || bodies[j] == null || skeleton.bodyParent[i] == j || skeleton.bodyParent[j] == i) continue;
            float radius = capsule(bodies[i], sa, sb) + capsule(bodies[j], sc, sd);
            closestSegments();
            selfPairs[i][j] = closestA.distance(closestB) > radius + .005F;
        }
    }

    public boolean asleep() { return asleep; }

    /**
     * True once the ragdoll has visibly come to rest on terrain (a brief beat before
     * full physics sleep), so living creatures and players can walk straight over it
     * instead of getting blocked by piles of bodies.
     */
    public boolean settled() { return asleep || quietTicks >= 6; }

    public void wake() {
        asleep = false;
        quietTicks = 0;
        speedAverage = 0;
        massRest = 0;
        groundRest = 0;
        torsoRest = 0;
        raisedTicks = 0;
        mutantSideTicks = 0;
        npcToppled = false;
        npcToppleDir.zero();
        mutantToppleActive = false;
        mutantToppled = false;
        floatingLimbTicks = 0;
        lastUpY = 1F;
    }

    public void tick(List<Box> terrain) {
        if (asleep) return;
        float maxSpeed = 0;
        boolean supported = false;
        boolean groundSupported = false, torsoSupported = false;
        for (Body body : bodies) if (body != null) {
            body.tickPosition.set(body.position);
            body.tickRotation.set(body.rotation);
            body.wallNormal.zero();
        }
        applyDrive();
        releaseLimbs();
        float preUpY = n.set(rootUp).rotate(bodies[rootBody].rotation).y;
        boolean npcRaising = humanoid && !npcToppled && raisedTicks >= 4 && raisedTicks < MAX_NPC_RAISED_TICKS;
        boolean mutantToppling = !humanoid && !mutantToppled && preUpY > (mutantToppleActive ? .28F : .52F) && raisedTicks < 45;
        boolean grounding = humanoid
                ? (!npcRaising && (torsoRest > 0 || (groundRest > 0 && (preUpY <= MAX_UNSUPPORTED_NPC_UP || npcToppled) && speedAverage < .05F)))
                : (!mutantToppling && (torsoRest > 0 || massRest > 0 || (groundRest > 0 && speedAverage < .18F)));
        for (int step = 0; step < SUBSTEPS; step++) {
            for (Body body : bodies) {
                if (body == null) continue;
                body.old.set(body.position);
                body.oldRotation.set(body.rotation);
                body.contact = false;
                body.supported = false;
                body.velocity.y -= 9.81F * H;
                body.position.fma(H, body.velocity);
                rotate(body, r.set(body.omega).mul(H));
            }
            for (int iteration = 0; iteration < ITERATIONS; iteration++) {
                for (int i = 0; i < bodies.length; i++) {
                    Body child = bodies[i];
                    int parent = skeleton.bodyParent[i];
                    if (child == null || parent < 0) continue;
                    Body p = bodies[parent];
                    CorpseSkeleton.Bone bone = skeleton.bones[i];
                    limit(p, child, restRelative[i], bone.minLimit(), bone.maxLimit());
                    a.set(parentAnchor[i]).rotate(p.rotation);
                    b.set(child.center).negate().rotate(child.rotation);
                    n.set(child.position).add(b).sub(p.position).sub(a);
                    float length = n.length();
                    if (length > 1e-6F) {
                        n.div(length);
                        float weight = weight(p, a, n) + weight(child, b, n);
                        impulse.set(n).mul(length / weight);
                        apply(p, a, impulse);
                        apply(child, b, impulse.negate());
                    }
                }
                for (int i = 0; i < bodies.length; i++) for (int j = i + 1; j < bodies.length; j++) {
                    if (!selfPairs[i][j]) continue;
                    Body first = bodies[i], second = bodies[j];
                    float range = first.half.length() + second.half.length();
                    if (first.position.distanceSquared(second.position) >= range * range) continue;
                    collidePair(first, second);
                }
                for (Body body : bodies) if (body != null) collide(body, terrain);
            }
            // Safety weld for wedged limbs: clamp gaps beyond 2.5cm mass-weighted.
            for (int i = 0; i < bodies.length; i++) {
                Body child = bodies[i];
                int parent = skeleton.bodyParent[i];
                if (child == null || parent < 0) continue;
                Body p = bodies[parent];
                a.set(parentAnchor[i]).rotate(p.rotation).add(p.position);
                b.set(child.center).negate().rotate(child.rotation).add(child.position);
                n.set(a).sub(b);
                float length = n.length();
                if (length > .025F && length > 1e-6F) {
                    n.div(length);
                    float excess = length - .025F;
                    float total = p.inverseMass + child.inverseMass;
                    if (total > 1e-9F) {
                        p.position.fma(-p.inverseMass / total * excess, n);
                        child.position.fma(child.inverseMass / total * excess, n);
                    }
                }
            }
            for (int i = 0; i < bodies.length; i++) {
                Body body = bodies[i];
                if (body == null) continue;
                body.velocity.set(body.position).sub(body.old).div(H);
                q.set(body.rotation).mul(dq.set(body.oldRotation).conjugate());
                if (q.w < 0) q.mul(-1);
                body.omega.set(q.x, q.y, q.z).mul(2 / H);

                // Substep-calibrated friction: keeps impacts & slides natural without
                // gluing feet to the floor (the old .7^8 = .057 froze upright legs solid),
                // while ramping up at low speed so settled bodies come to a crisp rest.
                if (body.contact) {
                    float vSq = body.velocity.lengthSquared();
                    float linDamp = grounding
                            ? (vSq < .04F ? .44F : (vSq < .22F ? .58F : .74F))
                            : (mutantToppling && massRest > 0 ? .88F : (vSq < .03F ? .84F : .945F));
                    body.velocity.mul(linDamp);

                    float wSq = body.omega.lengthSquared();
                    float angDamp = (grounding && !limbFloating[i])
                            ? (wSq < .16F ? .44F : (wSq < .50F ? .58F : .68F))
                            : (wSq < .20F ? .82F : .935F);
                    if (drive != null && drive.active()) {
                        float brace = Math.max(.15F, Math.min(1F, drive.brace(i, true)));
                        angDamp *= (float) Math.pow(brace, 1.0 / SUBSTEPS);
                    }
                    body.omega.mul(angDamp);
                } else if (grounding && !limbFloating[i] && body.velocity.lengthSquared() < 1.2F
                        && (body.omega.lengthSquared() < 6.0F || (!humanoid && speedAverage < .08F))) {
                    // Damp pendulum swing / self-contact chatter of resting/hanging limbs,
                    // but never honey-freeze a limb that is still sticking up into the air.
                    boolean nearlyStill = speedAverage < .04F;
                    if (humanoid) {
                        body.velocity.mul(nearlyStill ? .80F : .92F);
                        body.omega.mul(nearlyStill ? .72F : .86F);
                    } else {
                        body.velocity.mul(nearlyStill ? .54F : .86F);
                        body.omega.mul(nearlyStill ? .48F : .80F);
                    }
                } else {
                    body.velocity.mul(.999F);
                    body.omega.mul(humanoid ? .995F : .990F);
                }
                cap(body.velocity, 20);
                cap(body.omega, 14);
                supported |= body.contact;
                groundSupported |= body.supported;
                if (i == rootBody) torsoSupported |= body.supported;
                if (!body.position.isFinite() || !body.rotation.isFinite())
                    throw new IllegalStateException("Nonfinite corpse physics");
            }
            // Joint viscosity / ligament damping: gives spines and mutant limbs flesh-and-bone
            // weight instead of rag-like floppiness, while letting falling NPC limbs swing freely
            // until the torso lands.
            for (int i = 0; i < bodies.length; i++) {
                Body child = bodies[i];
                int parent = skeleton.bodyParent[i];
                if (child == null || parent < 0) continue;
                Body p = bodies[parent];
                float baseFriction;
                if (humanoid) {
                    baseFriction = ((!bodies[rootBody].contact && !grounding) || limbFloating[i]) ? .018F : .22F;
                } else {
                    baseFriction = (!grounding ? .045F : .20F) + child.stiffness * .22F;
                }
                float friction = Math.min(.38F, baseFriction);
                n.set(child.omega).sub(p.omega);
                float relLen = n.length();
                if (relLen > 1e-6F) {
                    r.set(n).div(relLen);
                    float wp = r.dot(inverseInertia(p, r, inertia));
                    float wc = r.dot(inverseInertia(child, r, torque));
                    float total = wp + wc;
                    if (total > 1e-9F) {
                        n.mul(friction);
                        float share = wp / total;
                        p.omega.fma(share, n);
                        child.omega.fma(-(1 - share), n);
                    }
                }
            }
        }

        // Measure visible motion across the full tick and lowest body elevation.
        float lowestY = Float.POSITIVE_INFINITY;
        for (Body body : bodies) if (body != null) {
            float angle = 2 * (float) Math.acos(Math.min(1, Math.abs(body.rotation.dot(body.tickRotation))));
            maxSpeed = Math.max(maxSpeed, body.position.distance(body.tickPosition) + body.half.length() * angle);
            for (int corner = 0; corner < 8; corner++) {
                point.set((corner & 1) == 0 ? -body.half.x : body.half.x,
                        (corner & 2) == 0 ? -body.half.y : body.half.y,
                        (corner & 4) == 0 ? -body.half.z : body.half.z)
                        .rotate(body.rotation).add(body.position);
                if (point.y < lowestY) lowestY = point.y;
            }
        }

        float contactMass = 0, totalMass = 0;
        for (Body body : bodies) if (body != null) {
            totalMass += 1 / body.inverseMass;
            if (body.contact) contactMass += 1 / body.inverseMass;
        }
        massRest = contactMass >= totalMass * .5F ? 30 : Math.max(0, massRest - 1);

        if (supported && massRest == 0) {
            n.set(rootUp).rotate(bodies[rootBody].rotation);
            if (n.y > .75F) {
                if (humanoid && !npcToppled) {
                    chooseClearFallDirection(terrain, lowestY, npcFallDirection, bestDir);
                    bodies[rootBody].omega.add(bestDir.z * toppleStrength, 0, -bestDir.x * toppleStrength);
                } else if (!humanoid && !mutantToppled && raisedTicks < 45) {
                    // Roll quadrupeds and crouched mutants sideways (about their forward axis)
                    // instead of pitching forward into their own front legs.
                    n.set(rootFwd).rotate(bodies[rootBody].rotation);
                    if (n.y * n.y > 1 - 1e-6F) n.set(1, 0, 0);
                    else { n.y = 0; n.normalize(); }
                    bodies[rootBody].omega.add(n.x * toppleStrength * mutantRollSign, 0, n.z * toppleStrength * mutantRollSign);
                }
            }
        }

        float maxGap = 0;
        for (int i = 0; i < bodies.length; i++) {
            Body child = bodies[i];
            int parent = skeleton.bodyParent[i];
            if (child == null || parent < 0) continue;
            Body p = bodies[parent];
            a.set(parentAnchor[i]).rotate(p.rotation).add(p.position);
            b.set(child.center).negate().rotate(child.rotation).add(child.position);
            maxGap = Math.max(maxGap, a.distance(b));
        }

        speedAverage += (maxSpeed - speedAverage) * .08F;
        groundRest = groundSupported ? 30 : Math.max(0, groundRest - 1);
        torsoRest = torsoSupported ? 30 : Math.max(0, torsoRest - 1);

        // Anti-"statue" guard: neither humanoids nor mutants (quadrupeds, snorks, tushkans,
        // bloodsuckers) may freeze upright on their legs instead of falling onto their side.
        n.set(rootUp).rotate(bodies[rootBody].rotation);
        float currentUpY = n.y;
        float torsoElevation = bodies[rootBody].position.y - lowestY;
        float torsoMove = bodies[rootBody].position.distance(bodies[rootBody].tickPosition);
        boolean raisedNpc = humanoid && !npcToppled && (
                (currentUpY > MAX_UNSUPPORTED_NPC_UP && torsoRest == 0)
                || (currentUpY > .60F && torsoElevation > .55F));
        if (raisedNpc && raisedTicks >= MAX_NPC_RAISED_TICKS) {
            npcToppled = true;
            raisedNpc = false;
        }
        if (!humanoid && !mutantToppled && (drive == null || !drive.active()) && supported) {
            if (currentUpY <= .28F) mutantSideTicks++;
            else mutantSideTicks = 0;
            if (currentUpY <= .15F || mutantSideTicks >= 8 || raisedTicks >= 45) {
                mutantToppleActive = false;
                mutantToppled = true;
            } else if (currentUpY > .52F) {
                mutantToppleActive = true;
            }
        }
        boolean raisedMutant = !humanoid && !mutantToppled && currentUpY > (mutantToppleActive ? .28F : .52F) && raisedTicks < 45;
        boolean raisedBody = raisedNpc || raisedMutant;

        if (raisedBody && supported && (drive == null || !drive.active())) {
            if (humanoid) {
                boolean torsoFalling = currentUpY < lastUpY - .018F;
                if (torsoFalling) {
                    raisedTicks = Math.max(0, raisedTicks - 2);
                } else if (torsoMove < .08F) {
                    raisedTicks++;
                    if (raisedTicks >= 4) {
                        // Commit to a FIXED world-space tipping direction instead of recomputing
                        // a body-following 90-deg tangent every tick (which created a perpetual
                        // Y-precession spin motor with d(up.y)/dt == 0).
                        if (raisedTicks == 4 || npcToppleDir.lengthSquared() < 1e-4F) {
                            n.set(rootUp).rotate(bodies[rootBody].rotation);
                            n.y = 0;
                            Vector3f preferred = n.lengthSquared() > .015F ? n.normalize()
                                    : (npcFallDirection != null ? npcFallDirection : cand.set(1, 0, 0));
                            chooseClearFallDirection(terrain, lowestY, preferred, npcToppleDir);
                        } else if (raisedTicks == 16 || raisedTicks == 28) {
                            // Still propped after 12 ticks in the same direction: switch ONCE to a
                            // clear sideways/opposite world direction rather than chasing up in circles.
                            float bx = npcToppleDir.x, bz = npcToppleDir.z;
                            float side = ((npcFallDirection == null || npcFallDirection.x + npcFallDirection.z >= 0F) ? 1F : -1F)
                                    * (raisedTicks == 16 ? 1F : -1F);
                            cand.set(-bz * side, 0, bx * side);
                            chooseClearFallDirection(terrain, lowestY, cand, npcToppleDir);
                        }
                        bestDir.set(npcToppleDir);
                        float kick = toppleStrength * (1.25F + Math.min(2.0F, (raisedTicks - 3) * .18F));
                        bodies[rootBody].omega.add(bestDir.z * kick, 0, -bestDir.x * kick);
                        cap(bodies[rootBody].omega, 8.5F);
                        if (bodies.length >= 6 && raisedTicks >= 6) {
                            // Splay propped limbs outward from the torso center so a 4-point
                            // bridge collapses in place instead of skating sideways like a table.
                            float slip = Math.min(.90F, .30F + (raisedTicks - 5) * .05F);
                            Body trunk = bodies[rootBody];
                            for (int limb = 2; limb <= 5; limb++) {
                                Body limbBody = bodies[limb];
                                if (limbBody != null && limbBody.contact) {
                                    cand.set(limbBody.position.x - trunk.position.x, 0,
                                            limbBody.position.z - trunk.position.z);
                                    if (cand.lengthSquared() > 1e-4F) {
                                        cand.normalize();
                                        limbBody.velocity.fma(slip, cand);
                                    }
                                }
                            }
                            if (torsoRest == 0 && raisedTicks >= 8) {
                                trunk.velocity.y -= .65F;
                            }
                        }
                    }
                }
            } else {
                // Roll standing/crouched mutant cleanly onto its side by sweeping planted limbs
                // opposite the roll side (pulling the rug out rather than splaying into a wide crutch).
                boolean torsoFalling = currentUpY < lastUpY - .035F;
                if (!torsoFalling) {
                    raisedTicks++;
                    if (raisedTicks >= 3) {
                        n.set(rootFwd).rotate(bodies[rootBody].rotation);
                        n.y = 0;
                        if (n.lengthSquared() < 1e-4F) n.set(1, 0, 0);
                        else n.normalize();
                        a.set(rootUp).rotate(bodies[rootBody].rotation);
                        float sideDot = a.x * (-n.z) + a.z * n.x;
                        float rollDir = Math.abs(sideDot) > .12F ? Math.signum(sideDot) : mutantRollSign;
                        // rollSide = rollDir * (n x up) = direction the top of the torso falls toward.
                        bestDir.set(-n.z * rollDir, 0, n.x * rollDir);
                        float kick = 1.9F + Math.min(3.0F, (raisedTicks - 2) * .26F);
                        float sweep = Math.min(1.0F, .38F + (raisedTicks - 2) * .06F);
                        for (int i = 0; i < bodies.length; i++) {
                            Body bPart = bodies[i];
                            if (bPart == null) continue;
                            String role = skeleton.bones[i].role();
                            if (i == rootBody || "spine".equals(role)) {
                                bPart.omega.fma(rollDir * kick, n);
                                if (raisedTicks >= 5 && currentUpY > .28F) {
                                    bPart.velocity.fma(.16F, bestDir);
                                }
                                cap(bPart.omega, 9.5F);
                            } else {
                                float limbShare = ("thigh".equals(role) || "upperarm".equals(role) || "head".equals(role)) ? .70F : .40F;
                                bPart.omega.fma(rollDir * kick * limbShare, n);
                                cap(bPart.omega, 9.5F);
                                if (bPart.contact) {
                                    bPart.velocity.fma(-sweep, bestDir);
                                }
                            }
                        }
                    }
                }
            }
        } else if (humanoid && !raisedNpc) {
            raisedTicks = 0;
            npcToppleDir.zero();
        }
        lastUpY = currentUpY;

        // Anti-floating-limb guard: on a grounded NPC, any unsupported arm or leg sticking
        // up into the air above its joint stays free of resting honey-damping and drops
        // onto the ground before sleep. A single unified check drives both substeps and sleep.
        for (int i = 0; i < limbFloating.length; i++) limbFloating[i] = false;
        boolean floatingLimb = false;
        if (humanoid && !raisedBody && groundRest > 0 && (drive == null || !drive.active()) && floatingLimbTicks < 60) {
            Body trunk = bodies[rootBody];
            for (int limb = 2; limb <= 5 && limb < bodies.length; limb++) {
                Body bLimb = bodies[limb];
                if (bLimb == null) continue;
                a.set(bLimb.center).negate().rotate(bLimb.rotation).add(bLimb.position);
                b.set(0, -bLimb.half.y, 0).rotate(bLimb.rotation).add(bLimb.position);
                if (b.y > a.y + .08F && b.y > lowestY + .34F
                        && !tipSupported(terrain, b)
                        && (!bLimb.contact || b.y >= a.y + .28F)) {
                    limbFloating[limb] = true;
                    floatingLimb = true;
                    // Only nudge if the limb stalled in mid-air (e.g. balanced vertically or pinned on an overhead stop).
                    if (bLimb.position.distance(bLimb.tickPosition) < .015F) {
                        r.set(b).sub(a);
                        torque.set(r.z, 0, -r.x);
                        // If leaning into a joint stop (e.g. arm pinned at minLimit.x = -1.60 while on back),
                        // pushing along r jams it harder into the stop; tip it back toward the feet/side instead.
                        if (floatingLimbTicks >= 4 || torque.lengthSquared() < .01F) {
                            float sideSign = (limb == 2 || limb == 4) ? 1F : -1F;
                            cand.set(sideSign * .35F, -1F, 0).rotate(trunk.rotation);
                            cand.y = 0;
                            if (cand.lengthSquared() < 1e-4F) cand.set(sideSign, 0, 0);
                            else cand.normalize();
                            torque.set(cand.z, 0, -cand.x);
                            bLimb.omega.fma(2.6F, torque);
                        } else {
                            torque.normalize();
                            bLimb.omega.fma(1.35F, torque);
                        }
                        cap(bLimb.omega, 7.5F);
                    }
                }
            }
            if (floatingLimb || floatingLimbTicks > 0) floatingLimbTicks++;
        }

        boolean resting = supported && (!humanoid || groundRest > 0) && !raisedBody && !floatingLimb;
        quietTicks = resting && maxGap < MAX_JOINT_GAP && speedAverage < .012F ? quietTicks + 1 : 0;
        if (quietTicks >= 26) asleep = true;
        ticksRun++;
    }

    /**
     * Picks a horizontal collapse direction that is not blocked by a wall or an uphill
     * slope directly behind the torso (the exact failure mode that froze leaning NPCs).
     */
    private void chooseClearFallDirection(List<Box> terrain, float lowestY, Vector3f preferred, Vector3f out) {
        out.set(preferred.x, 0, preferred.z);
        if (out.lengthSquared() < 1e-4F) out.set(1, 0, 0);
        else out.normalize();

        Vector3f wall = bodies[rootBody].wallNormal;
        float intoWall = out.dot(wall);
        if (intoWall < -.05F) {
            out.fma(-intoWall, wall);
            if (out.lengthSquared() < .01F) out.set(-wall.z, 0, wall.x);
            out.normalize();
        }
        // Check if a raised step/slope sits immediately in the preferred fall direction.
        float prefBlock = obstacleHeightInDirection(terrain, lowestY, out);
        if (prefBlock <= .28F) return;

        // Evaluate opposite (downhill) first, then right-tangent and left-tangent directions.
        float bestHeight = prefBlock;
        float ox = out.x, oz = out.z;
        float[][] alts = {
                {-ox, -oz},
                {-oz, ox},
                {oz, -ox}
        };
        for (float[] alt : alts) {
            cand.set(alt[0], 0, alt[1]);
            if (cand.dot(wall) < -.3F) continue;
            float h = obstacleHeightInDirection(terrain, lowestY, cand);
            if (h < bestHeight - .05F) {
                bestHeight = h;
                out.set(cand);
            }
        }
    }

    private float obstacleHeightInDirection(List<Box> terrain, float lowestY, Vector3f dir) {
        Body trunk = bodies[rootBody];
        float maxObstacle = 0F;
        for (float dist : new float[] {.35F, .65F}) {
            float sx = trunk.position.x + dir.x * dist;
            float sz = trunk.position.z + dir.z * dist;
            for (Box box : terrain) {
                if (sx >= box.minX - .08F && sx <= box.maxX + .08F
                        && sz >= box.minZ - .08F && sz <= box.maxZ + .08F
                        && box.minY < trunk.position.y + .4F) {
                    float rise = box.maxY - lowestY;
                    if (rise > maxObstacle) maxObstacle = rise;
                }
            }
        }
        return maxObstacle;
    }

    private static boolean tipSupported(List<Box> terrain, Vector3f tip) {
        for (Box box : terrain) {
            if (tip.x >= box.minX - .14F && tip.x <= box.maxX + .14F
                    && tip.z >= box.minZ - .14F && tip.z <= box.maxZ + .14F
                    && tip.y >= box.minY - .05F && tip.y <= box.maxY + .18F) {
                return true;
            }
        }
        return false;
    }

    private static void cap(Vector3f v, float max) {
        if (v.lengthSquared() > max * max) v.normalize(max);
    }

    private void applyDrive() {
        if (drive == null) return;
        drive.advance();
        if (!drive.active()) return;
        drop.zero();
        drive.drop(drop);
        if (drop.y < 0) {
            bodies[rootBody].velocity.y += Math.max(drop.y, -MAX_DROP);
        }
        for (int i = 0; i < bodies.length; i++) {
            Body body = bodies[i];
            if (body == null) continue;
            steer.zero();
            drive.steer(i, steer);
            if (steer.lengthSquared() > MAX_STEER * MAX_STEER) steer.normalize(MAX_STEER);
            body.omega.add(steer.rotate(body.rotation));
            cap(body.omega, 14);
        }
    }

    private void releaseLimbs() {
        if (drive == null || !humanoid || releaseTick >= LIMB_RELEASE_TICKS) return;
        if (torsoRest > 0) {
            releaseTick = LIMB_RELEASE_TICKS;
            return;
        }
        Body torso = bodies[rootBody];
        if (releaseTick == 0 && n.set(rootUp).rotate(torso.rotation).y > LIMB_RELEASE_UP) return;
        float strength = 1F - (float) releaseTick++ / LIMB_RELEASE_TICKS;
        for (int i = rootBody + 1; i < bodies.length; i++) {
            Body body = bodies[i];
            if (body == null || body.contact) continue;
            drive.release(i, steer);
            body.omega.fma(strength, steer.rotate(torso.rotation));
            cap(body.omega, 14);
        }
    }

    private Vector3f inverseInertia(Body body, Vector3f value, Vector3f out) {
        return body.rotation.transformInverse(value, out).mul(body.inverseInertia).rotate(body.rotation);
    }

    private float weight(Body body, Vector3f lever, Vector3f normal) {
        torque.set(lever).cross(normal);
        return body.inverseMass + torque.dot(inverseInertia(body, torque, inertia));
    }

    private void apply(Body body, Vector3f lever, Vector3f force) {
        body.position.fma(body.inverseMass, force);
        torque.set(lever).cross(force);
        inverseInertia(body, torque, inertia);
        rotate(body, inertia);
    }

    private void applyOld(Body body, Vector3f lever, Vector3f force) {
        body.old.fma(body.inverseMass, force);
        torque.set(lever).cross(force);
        inverseInertia(body, torque, inertia);
        float length = inertia.length();
        if (length > 1e-8F) body.oldRotation.premul(dq.rotationAxis(Math.min(length, .28F),
                inertia.x / length, inertia.y / length, inertia.z / length)).normalize();
    }

    private void rotate(Body body, Vector3f angle) {
        float length = angle.length();
        if (length > 1e-8F) body.rotation.premul(dq.rotationAxis(Math.min(length, .28F),
                angle.x / length, angle.y / length, angle.z / length)).normalize();
    }

    /**
     * Asymmetric per-axis angular limit in the joint's local rest frame using quaternion log-map.
     * Lets knees/elbows/hips bend naturally in their anatomical direction while strictly preventing
     * hyperextension, rag-like spine folding, or limbs clipping through the torso.
     */
    private void limit(Body parent, Body child, Quaternionf rest, Vector3f minLimit, Vector3f maxLimit) {
        dq.set(parent.rotation).mul(rest);
        q.set(dq).conjugate().mul(child.rotation);
        if (q.w < 0) q.mul(-1);
        float sinHalf = (float) Math.sqrt(q.x * q.x + q.y * q.y + q.z * q.z);
        if (sinHalf < 1e-6F) return;
        float angle = 2 * (float) Math.atan2(sinHalf, q.w);
        float scaleFactor = angle / sinHalf;
        float rx = q.x * scaleFactor;
        float ry = q.y * scaleFactor;
        float rz = q.z * scaleFactor;

        float cx = rx < minLimit.x ? minLimit.x : (rx > maxLimit.x ? maxLimit.x : rx);
        float cy = ry < minLimit.y ? minLimit.y : (ry > maxLimit.y ? maxLimit.y : ry);
        float cz = rz < minLimit.z ? minLimit.z : (rz > maxLimit.z ? maxLimit.z : rz);
        if (cx == rx && cy == ry && cz == rz) return;

        // Exact shortest-arc geodesic error deltaQ = q * exp(-c / 2) in the parent-rest frame.
        // Applying raw (r - c) as a left-multiplied axis-angle adds a -0.5*(e x r) BCH cross-product
        // torque at large joint angles, which self-excites limbs into swinging/spinning on flat floors.
        float cLen = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
        float tx, ty, tz, tw;
        if (cLen < 1e-6F) {
            tx = 0F; ty = 0F; tz = 0F; tw = 1F;
        } else {
            float s = (float) Math.sin(cLen * .5F) / cLen;
            tx = cx * s; ty = cy * s; tz = cz * s; tw = (float) Math.cos(cLen * .5F);
        }
        float dx = -q.w * tx + q.x * tw - q.y * tz + q.z * ty;
        float dy = -q.w * ty + q.x * tz + q.y * tw - q.z * tx;
        float dz = -q.w * tz - q.x * ty + q.y * tx + q.z * tw;
        float dw = q.w * tw + q.x * tx + q.y * ty + q.z * tz;
        if (dw < 0F) { dx = -dx; dy = -dy; dz = -dz; dw = -dw; }
        float dSin = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dSin < 1e-6F) return;
        float errAngle = 2 * (float) Math.atan2(dSin, dw);
        if (errAngle <= .003F) return;

        float correctionAngle = Math.min(.28F, errAngle - .003F);
        n.set(dx / dSin, dy / dSin, dz / dSin).rotate(dq);
        float wp = n.dot(inverseInertia(parent, n, inertia));
        float wc = n.dot(inverseInertia(child, n, torque));
        float total = wp + wc;
        if (total <= 1e-9F) return;
        float fraction = wp / total;
        rotate(parent, r.set(n).mul(correctionAngle * fraction));
        rotate(child, r.set(n).mul(-correctionAngle * (1 - fraction)));
    }

    private void collide(Body body, List<Box> boxes) {
        for (int corner = 0; corner < 8; corner++) {
            r.set((corner & 1) == 0 ? -body.half.x : body.half.x,
                    (corner & 2) == 0 ? -body.half.y : body.half.y,
                    (corner & 4) == 0 ? -body.half.z : body.half.z);
            before.set(r).rotate(body.oldRotation).add(body.old);
            a.set(r).rotate(body.rotation);
            point.set(a).add(body.position);
            for (Box box : boxes) {
                boolean wasInside = box.contains(before);
                if (!project(box, before, point, correction)) continue;
                float depth = correction.length();
                if (depth < 1e-7F) continue;
                n.set(correction).div(depth);
                float weight = weight(body, a, n);
                impulse.set(n).mul(depth / weight);
                apply(body, a, impulse);
                if (!humanoid && ticksRun == 0 && wasInside && depth > .005F) {
                    // Initial spawn overlap (an idle-pose mutant limb OBB starting below the floor):
                    // depenetrate cleanly without turning depth/H into a launch impulse.
                    applyOld(body, a, impulse);
                    before.set(r).rotate(body.oldRotation).add(body.old);
                }
                body.contact = true;
                body.supported |= n.y > .5F;
                if (Math.abs(n.y) < .5F) {
                    float wl = (float) Math.sqrt(n.x * n.x + n.z * n.z);
                    if (wl > 1e-4F) body.wallNormal.set(n.x / wl, 0, n.z / wl);
                }
                a.set(r).rotate(body.rotation);
                point.set(a).add(body.position);
            }
        }
    }

    private float capsule(Body body, Vector3f start, Vector3f end) {
        int axis = body.half.x > body.half.y ? 0 : 1;
        if (body.half.z > body.half.get(axis)) axis = 2;
        float radius = Math.min(body.half.get((axis + 1) % 3), body.half.get((axis + 2) % 3));
        start.zero().setComponent(axis, Math.max(0, body.half.get(axis) - radius)).rotate(body.rotation);
        end.set(body.position).sub(start);
        start.add(body.position);
        return radius;
    }

    private void closestSegments() {
        u.set(sb).sub(sa); v.set(sd).sub(sc); w.set(sa).sub(sc);
        float aa = u.dot(u), bb = u.dot(v), cc = v.dot(v), dd = u.dot(w), ee = v.dot(w);
        float s = 0, t = 0, denominator = aa * cc - bb * bb;
        if (aa < 1e-8F) t = cc < 1e-8F ? 0 : clamp(ee / cc);
        else if (cc < 1e-8F) s = clamp(-dd / aa);
        else {
            s = denominator > 1e-8F ? clamp((bb * ee - cc * dd) / denominator) : 0;
            t = (bb * s + ee) / cc;
            if (t < 0) { t = 0; s = clamp(-dd / aa); }
            else if (t > 1) { t = 1; s = clamp((bb - dd) / aa); }
        }
        closestA.set(sa).fma(s, u); closestB.set(sc).fma(t, v);
    }

    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }

    private void collidePair(Body first, Body second) {
        float radius = capsule(first, sa, sb) + capsule(second, sc, sd);
        closestSegments();
        n.set(closestA).sub(closestB);
        float distance = n.length();
        float pen = radius - .001F - distance;
        if (pen <= 0F) return;
        if (distance > 1e-6F) n.div(distance);
        else {
            n.set(first.position).sub(second.position);
            if (n.lengthSquared() < 1e-8F) n.set(1, 0, 0);
            else n.normalize();
        }
        a.set(closestA).sub(first.position); b.set(closestB).sub(second.position);
        float weight = weight(first, a, n) + weight(second, b, n);
        impulse.set(n).mul(pen / weight);
        apply(first, a, impulse);
        apply(second, b, impulse.negate());
    }

    static boolean project(Box box, Vector3f from, Vector3f to, Vector3f out) {
        out.zero();
        float enter = 0, leave = 1;
        int axis = -1;
        float sign = 0;
        for (int i = 0; i < 3; i++) {
            float lo = i == 0 ? box.minX : i == 1 ? box.minY : box.minZ;
            float hi = i == 0 ? box.maxX : i == 1 ? box.maxY : box.maxZ;
            float start = from.get(i), delta = to.get(i) - start;
            if (Math.abs(delta) < 1e-8F) {
                if (start < lo || start > hi) return false;
                continue;
            }
            float near = (lo - start) / delta, far = (hi - start) / delta;
            float normal = -1;
            if (near > far) { float swap = near; near = far; far = swap; normal = 1; }
            if (near >= enter) { enter = near; axis = i; sign = normal; }
            leave = Math.min(leave, far);
            if (enter > leave) return false;
        }
        if (axis >= 0 && enter >= 0 && enter <= 1 && !box.contains(from)) {
            float delta = to.get(axis) - from.get(axis);
            out.setComponent(axis, from.get(axis) + delta * enter + sign * .002F - to.get(axis));
            return true;
        }
        if (!box.contains(to)) return false;
        float upMove = box.maxY - to.y + .002F;
        if (upMove > 0 && upMove < .035F) {
            out.zero().setComponent(1, upMove);
            return true;
        }
        float best = Float.POSITIVE_INFINITY;
        for (int i = 0; i < 3; i++) {
            float lo = i == 0 ? box.minX : i == 1 ? box.minY : box.minZ;
            float hi = i == 0 ? box.maxX : i == 1 ? box.maxY : box.maxZ;
            float lower = lo - to.get(i) - .002F, upper = hi - to.get(i) + .002F;
            float move = Math.abs(lower) < Math.abs(upper) ? lower : upper;
            if (Math.abs(move) < best) { best = Math.abs(move); out.zero().setComponent(i, move); }
        }
        return true;
    }

    public static java.util.List<Box> mergeTerrain(java.util.List<Box> boxes) {
        var merged = new java.util.ArrayList<>(boxes);
        merged.sort((a, b) -> {
            int c = Float.compare(a.minX(), b.minX());
            if (c != 0) return c;
            c = Float.compare(a.minY(), b.minY());
            if (c != 0) return c;
            c = Float.compare(a.minZ(), b.minZ());
            if (c != 0) return c;
            c = Float.compare(a.maxX(), b.maxX());
            if (c != 0) return c;
            c = Float.compare(a.maxY(), b.maxY());
            if (c != 0) return c;
            return Float.compare(a.maxZ(), b.maxZ());
        });
        boolean changed = true;
        while (changed) {
            changed = false;
            outer:
            for (int i = 0; i < merged.size(); i++) {
                for (int j = i + 1; j < merged.size(); j++) {
                    var a = merged.get(i);
                    var b = merged.get(j);
                    Box joined = null;
                    if (a.minY() == b.minY() && a.maxY() == b.maxY()
                            && a.minZ() == b.minZ() && a.maxZ() == b.maxZ()
                            && (a.maxX() == b.minX() || b.maxX() == a.minX())) {
                        joined = new Box(Math.min(a.minX(), b.minX()), a.minY(), a.minZ(),
                                Math.max(a.maxX(), b.maxX()), a.maxY(), a.maxZ());
                    } else if (a.minY() == b.minY() && a.maxY() == b.maxY()
                            && a.minX() == b.minX() && a.maxX() == b.maxX()
                            && (a.maxZ() == b.minZ() || b.maxZ() == a.minZ())) {
                        joined = new Box(a.minX(), a.minY(), Math.min(a.minZ(), b.minZ()),
                                a.maxX(), a.maxY(), Math.max(a.maxZ(), b.maxZ()));
                    }
                    if (joined != null) {
                        merged.set(i, joined);
                        merged.remove(j);
                        changed = true;
                        break outer;
                    }
                }
            }
        }
        return merged;
    }

    /** Reconstruct bone origins from rigid centers and fixed helper bones. */
    public void pose(Vector3f[] positions, Quaternionf[] rotations) {
        for (int i = 0; i < bodies.length; i++) {
            Body body = bodies[i];
            if (body != null) {
                rotations[i].set(body.rotation);
                positions[i].set(body.center).negate().rotate(body.rotation).add(body.position);
            } else {
                int anchor = skeleton.bodyParent[i];
                if (anchor < 0) {
                    anchor = 0;
                    while (bodies[anchor] == null) anchor++;
                }
                Body attached = bodies[anchor];
                q.set(skeleton.restRotation[anchor]).conjugate();
                positions[i].set(skeleton.restPosition[i]).sub(skeleton.restPosition[anchor])
                        .rotate(q).mul(scale).sub(attached.center).rotate(attached.rotation).add(attached.position);
                rotations[i].set(attached.rotation).mul(q).mul(skeleton.restRotation[i]);
            }
        }
    }
}
