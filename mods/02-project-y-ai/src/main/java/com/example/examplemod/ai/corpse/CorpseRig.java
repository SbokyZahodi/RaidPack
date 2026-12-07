package com.example.examplemod.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;

/** Articulated rigid boxes with positional joints and angular limits.
 * Position-based projection follows Mueller et al., PBDBodies (2020).
 * No Minecraft classes: exercised directly by offline terrain tests.
 */
public final class CorpseRig {
    // Eight smaller substeps keep fast limbs from tunneling and joints from
    // stretching on the first ground impact; ten solver passes per substep keep
    // the star-topology NPC joints (all limbs hang off the torso) rigid without
    // making resting contact chatter. Offline regression still runs in milliseconds.
    private static final int SUBSTEPS = 8, ITERATIONS = 10;
    private static final float H = .05F / SUBSTEPS;
    /** Joints wider than this are visibly detached; the solver welds them hard. */
    private static final float MAX_JOINT_GAP = .05F;
    /** Steering is a muscle reflex, not a launch: keep it under the omega cap. */
    private static final float MAX_STEER = 10;
    /** Losing knee support speeds the trunk up; it must not become a slingshot. */
    private static final float MAX_DROP = 3.0F;
    /** A raised trunk may rest on limbs only after falling at least 60 degrees. */
    private static final float MAX_UNSUPPORTED_NPC_UP = .5F;
    /** Begin releasing the limbs after the torso tilts about 35 degrees. */
    private static final float LIMB_RELEASE_UP = .82F;
    private static final int LIMB_RELEASE_TICKS = 5;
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
        boolean contact, supported;
        Body(CorpseSkeleton.Bone bone, float scale) {
            half = new Vector3f(bone.half()).mul(scale);
            center = new Vector3f(bone.center()).mul(scale);
            float density = bone.density() > 0 && Float.isFinite(bone.density()) ? bone.density() : 1.0F;
            float mass = Math.max(.002F, density * 100 * half.x * half.y * half.z);
            inverseMass = 1 / mass;
            inverseInertia = new Vector3f(3 / (mass * (half.y * half.y + half.z * half.z)),
                    3 / (mass * (half.x * half.x + half.z * half.z)),
                    3 / (mass * (half.x * half.x + half.y * half.y)));
        }
    }
    public final CorpseSkeleton skeleton;
    public final Body[] bodies;
    public final float scale;
    private final int rootBody;
    private final Vector3f rootUp, rootFwd;
    private final Vector3f[] parentAnchor;
    private final Quaternionf[] restRelative;
    private final boolean[][] selfPairs;
    private final float toppleStrength;
    private final Vector3f npcFallDirection;
    /** Muscle tone and reflexes while the body is still dying; null for mutants. */
    private final CorpseDrive drive;
    private final Vector3f steer = new Vector3f(), drop = new Vector3f();
    private final Vector3f a = new Vector3f(), b = new Vector3f(), n = new Vector3f(), r = new Vector3f();
    private final Vector3f torque = new Vector3f(), inertia = new Vector3f(), impulse = new Vector3f();
    private final Vector3f point = new Vector3f(), before = new Vector3f(), correction = new Vector3f();
    private final Quaternionf q = new Quaternionf(), dq = new Quaternionf();
    private final Vector3f sa = new Vector3f(), sb = new Vector3f(), sc = new Vector3f(), sd = new Vector3f();
    private final Vector3f u = new Vector3f(), v = new Vector3f(), w = new Vector3f();
    private final Vector3f closestA = new Vector3f(), closestB = new Vector3f();
    private int quietTicks;
    private int massRest;
    private int groundRest, torsoRest;
    private int releaseTick;
    private float speedAverage;
    private boolean asleep;

    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity) {
        this(skeleton, scale, yaw, velocity, skeleton == CorpseSkeleton.NPC
                ? new NpcCorpseMotion(0, yaw, velocity, new Vector3f()) : null);
    }

    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity,
                     NpcCorpseMotion npcMotion) {
        this(skeleton, scale, yaw, velocity, npcMotion, null);
    }

    /**
     * Humanoids may also carry a collapse drive: the fraction of a second in
     * which the body still has tone, reacts to the hit and tries to keep
     * support. The drive can also bias the swing of loose limbs during the
     * fall. After those impulses, the corpse is a plain ragdoll again.
     */
    public CorpseRig(CorpseSkeleton skeleton, float scale, float yaw, Vector3f velocity,
                     NpcCorpseMotion npcMotion, CorpseDrive drive) {
        if ((skeleton == CorpseSkeleton.NPC) != (npcMotion != null))
            throw new IllegalArgumentException("NPC motion requires the humanoid skeleton");
        if (drive != null && skeleton != CorpseSkeleton.NPC)
            throw new IllegalArgumentException("Collapse drive requires the humanoid skeleton");
        this.drive = drive;
        this.skeleton = skeleton;
        this.scale = scale;
        // NPC direction is chosen once; contacts still determine the resting pose.
        // Mutants retain their existing impulse-driven topple.
        toppleStrength = skeleton == CorpseSkeleton.NPC ? .65F : .1F;
        npcFallDirection = npcMotion == null ? null : new Vector3f(npcMotion.direction);
        bodies = new Body[skeleton.bones.length];
        parentAnchor = new Vector3f[bodies.length];
        restRelative = new Quaternionf[bodies.length];
        selfPairs = new boolean[bodies.length][bodies.length];
        Vector3f fling = new Vector3f(npcMotion == null ? velocity : npcMotion.velocity);
        if (skeleton != CorpseSkeleton.NPC && fling.x * fling.x + fling.z * fling.z < 1F) {
            fling.x += Math.cos(yaw + .9F) * 1.7F;
            fling.z += Math.sin(yaw + .9F) * 1.7F;
        }
        Quaternionf facing = new Quaternionf().rotationY(yaw);
        Quaternionf stance = new Quaternionf();
        int root = -1;
        for (int i = 0; i < bodies.length; i++) {
            if (!skeleton.bones[i].active()) continue;
            if (root < 0) root = i;
            Body body = bodies[i] = new Body(skeleton.bones[i], scale);
            body.velocity.set(fling);
            // The drive supplies its own impulses on the way down.
            if (npcMotion == null) body.omega.set(fling.z, 0, -fling.x).mul(.25F);
            else if (drive == null) body.omega.set(npcMotion.angularVelocity(i));
            stance.identity();
            if (drive != null) drive.stance(i, stance);
            int parent = skeleton.bodyParent[i];
            if (parent >= 0) {
                parentAnchor[i] = new Vector3f(skeleton.restPosition[i]).sub(skeleton.restPosition[parent])
                        .rotate(new Quaternionf(skeleton.restRotation[parent]).conjugate()).mul(scale)
                        .sub(bodies[parent].center);
                restRelative[i] = new Quaternionf(skeleton.restRotation[parent]).conjugate().mul(skeleton.restRotation[i]);
                // Children hang off the posed parent, in the same relation the
                // joint constraint maintains: a stance that bends a joint must
                // carry the whole subtree along or the first tick welds shut a
                // visible gap at the spawn frame.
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
        // Model bones carry arbitrary bind orientations; express "upright" and
        // "forward" in the root bone's own rest frame.
        Quaternionf inverseRest = new Quaternionf(skeleton.restRotation[root]).conjugate();
        rootUp = new Vector3f(0, 1, 0).rotate(inverseRest);
        rootFwd = new Vector3f(0, 0, 1).rotate(inverseRest);
        for (int i = 0; i < bodies.length; i++) for (int j = i + 1; j < bodies.length; j++) {
            if (bodies[i] == null || bodies[j] == null || skeleton.bodyParent[i] == j || skeleton.bodyParent[j] == i) continue;
            // Overlapping skin boxes in the source pose are intentional. Do not
            // create an impossible contact constraint against those joints.
            float radius = capsule(bodies[i], sa, sb) + capsule(bodies[j], sc, sd);
            closestSegments();
            selfPairs[i][j] = closestA.distance(closestB) > radius + .005F;
        }
    }

    public boolean asleep() { return asleep; }
    public void wake() { asleep = false; quietTicks = 0; speedAverage = 0; massRest = 0; groundRest = 0; torsoRest = 0; }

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
                    limit(p, child, restRelative[i], skeleton.bones[i].limit());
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
            // Safety weld: the iterative solver can leave a visible gap when a limb
            // is wedged between ground seams while the torso keeps sliding. Pull the
            // excess beyond 3cm together (mass-weighted) so legs never render detached.
            // Smaller gaps are invisible (3cm is half a pixel) and welding them every
            // substep injects velocity that keeps light mutants jittering forever.
            // Wedged bodies keep 3cm of slack instead of being dragged through blocks.
            for (int i = 0; i < bodies.length; i++) {
                Body child = bodies[i];
                int parent = skeleton.bodyParent[i];
                if (child == null || parent < 0) continue;
                Body p = bodies[parent];
                a.set(parentAnchor[i]).rotate(p.rotation).add(p.position);
                b.set(child.center).negate().rotate(child.rotation).add(child.position);
                n.set(a).sub(b);
                float length = n.length();
                if (length > .03F && length > 1e-6F) {
                    n.div(length);
                    float excess = length - .03F;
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
                body.velocity.mul(body.contact ? .75F : .999F);
                float angularDamping = body.contact ? .7F : npcFallDirection != null ? .995F : .98F;
                // A limb that still has tone stops where it landed instead of
                // rolling on: a hand or a knee takes weight for the body. The
                // drive fades this out with the muscles, so a settled corpse
                // behaves exactly like the plain ragdoll.
                if (body.contact && drive != null && drive.active()) angularDamping *= drive.brace(i, true);
                body.omega.mul(angularDamping);
                cap(body.velocity, 20);
                cap(body.omega, 12);
                supported |= body.contact;
                groundSupported |= body.supported;
                if (i == rootBody) torsoSupported |= body.supported;
                if (!body.position.isFinite() || !body.rotation.isFinite())
                    throw new IllegalStateException("Nonfinite corpse physics");
            }
            // Joint friction damps relative limb motion, including limbs that
            // are held above the floor by the torso and never touch a block.
            for (int i = 0; i < bodies.length; i++) {
                Body child = bodies[i];
                int parent = skeleton.bodyParent[i];
                if (child == null || parent < 0) continue;
                Body p = bodies[parent];
                // At eight substeps, .2 erases almost all relative limb motion
                // within a tick. Humanoids then land with the same straight
                // limbs regardless of their death seed. Let free limbs retain
                // inertia during the fall. Once the torso has support, restore
                // strong damping so wedged limbs settle instead of chattering.
                float friction = npcFallDirection != null && !bodies[rootBody].contact && massRest == 0
                        ? .025F : .2F;
                n.set(child.omega).sub(p.omega).mul(friction);
                float share = p.inverseMass / (p.inverseMass + child.inverseMass);
                p.omega.fma(share, n);
                child.omega.fma(-(1 - share), n);
            }
        }
        // Measure visible motion across the complete tick, not contact impulses
        // within a substep (which include tiny gravity/penetration corrections).
        for (Body body : bodies) if (body != null) {
            float angle = 2 * (float) Math.acos(Math.min(1, Math.abs(body.rotation.dot(body.tickRotation))));
            maxSpeed = Math.max(maxSpeed, body.position.distance(body.tickPosition) + body.half.length() * angle);
        }
        // A body whose heavy parts rest on the ground may sleep; a corpse
        // balanced upright on light limbs never reaches that mass contact, so
        // it keeps leaning until the torso reaches the ground. The window
        // bridges contact flicker of corners resting exactly on a surface.
        float contactMass = 0, totalMass = 0;
        for (Body body : bodies) if (body != null) {
            totalMass += 1 / body.inverseMass;
            if (body.contact) contactMass += 1 / body.inverseMass;
        }
        massRest = contactMass >= totalMass * .5F ? 30 : Math.max(0, massRest - 1);
        if (supported && massRest == 0) {
            n.set(rootUp).rotate(bodies[rootBody].rotation);
            if (n.y > .8F) {
                if (npcFallDirection != null) {
                    n.set(npcFallDirection);
                    bodies[rootBody].omega.add(n.z * toppleStrength, 0, -n.x * toppleStrength);
                } else {
                    n.set(rootFwd).rotate(bodies[rootBody].rotation);
                    if (n.y * n.y > 1 - 1e-6F) n.set(1, 0, 0);
                    else { n.y = 0; n.normalize(); }
                    bodies[rootBody].omega.add(-n.z * toppleStrength, 0, n.x * toppleStrength);
                }
            }
        }
        // Rest is an average: less than about one centimetre of surface motion
        // per tick over the last half second, with a support contact. The
        // average ignores single corner or limit spikes, while the lean above
        // keeps a standing corpse above the threshold until it topples.
        // A stretched joint must never freeze: if bodies are held apart by an
        // obstacle (or a missed contact), the corpse stays awake and keeps
        // pulling itself together instead of sleeping detached in mid-air.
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
        // Bridge corner-contact flicker, but never treat a wall as a floor.
        groundRest = groundSupported ? 30 : Math.max(0, groundRest - 1);
        torsoRest = torsoSupported ? 30 : Math.max(0, torsoRest - 1);
        n.set(rootUp).rotate(bodies[rootBody].rotation);
        boolean raisedNpc = npcFallDirection != null && n.y > MAX_UNSUPPORTED_NPC_UP
                && torsoRest == 0 && !trunkNearGround(terrain);
        if (raisedNpc && supported && speedAverage < .01F && (drive == null || !drive.active())
                && (n.y <= .8F || massRest > 0)) {
            // A limp trunk balanced on stiff limbs must finish falling. Keep
            // the existing lean; if a wall blocks it, tip along that wall.
            n.y = 0;
            if (n.lengthSquared() < .01F) n.set(npcFallDirection);
            else n.normalize();
            Vector3f wall = bodies[rootBody].wallNormal;
            float intoWall = n.dot(wall);
            if (intoWall < 0) {
                n.fma(-intoWall, wall);
                if (n.lengthSquared() < .01F) n.set(-wall.z, 0, wall.x);
                n.normalize();
            }
            bodies[rootBody].omega.add(n.z * toppleStrength, 0, -n.x * toppleStrength);
        }
        boolean resting = supported && (npcFallDirection == null || (groundRest > 0 && !raisedNpc));
        quietTicks = resting && maxGap < MAX_JOINT_GAP && speedAverage < .01F ? quietTicks + 1 : 0;
        if (quietTicks >= 30) asleep = true;
    }

    private static void cap(Vector3f v, float max) { if (v.lengthSquared() > max * max) v.normalize(max); }

    /** A trunk bridging a step may rest on its head/limbs without touching a block itself. */
    private boolean trunkNearGround(List<Box> terrain) {
        Body trunk = bodies[rootBody];
        float reach = trunk.half.length() + .03F * scale;
        for (Box box : terrain) {
            if (trunk.position.x >= box.minX && trunk.position.x <= box.maxX
                    && trunk.position.z >= box.minZ && trunk.position.z <= box.maxZ
                    && box.maxY <= trunk.position.y && trunk.position.y - box.maxY <= reach) return true;
        }
        return false;
    }

    /**
     * Muscle tone for one tick: the drive advances its own clock, pushes the
     * root down while the legs still pretend to carry weight and steers every
     * bone in its own frame. Steering is an angular velocity in rad/s, so it
     * reads the same whether the body is still upright or already halfway to
     * the floor; nothing here touches positions, which keeps contacts valid.
     */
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
            cap(body.omega, 12);
        }
    }

    private void releaseLimbs() {
        if (drive == null || releaseTick >= LIMB_RELEASE_TICKS) return;
        if (torsoRest > 0) {
            releaseTick = LIMB_RELEASE_TICKS;
            return;
        }
        Body torso = bodies[rootBody];
        if (releaseTick == 0 && n.set(rootUp).rotate(torso.rotation).y > LIMB_RELEASE_UP) return;
        float strength = 1F - (float) releaseTick++ / LIMB_RELEASE_TICKS;
        for (int i = rootBody + 1; i < bodies.length; i++) {
            Body body = bodies[i];
            // Contact already stopped this part of the body. Do not push it
            // off the surface that caught it on the previous substep.
            if (body == null || body.contact) continue;
            drive.release(i, steer);
            body.omega.fma(strength, steer.rotate(torso.rotation));
            cap(body.omega, 12);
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

    private void rotate(Body body, Vector3f angle) {
        float length = angle.length();
        if (length > 1e-8F) body.rotation.premul(dq.rotationAxis(Math.min(length, .25F),
                angle.x / length, angle.y / length, angle.z / length)).normalize();
    }

    /** Per-axis angular limit: the rotation-vector component about each joint
     * axis is clamped, so hips can fold 90 degrees flat while twisting stays
     * small (Mueller et al., PBDBodies). */
    private void limit(Body parent, Body child, Quaternionf rest, Vector3f limit) {
        q.set(parent.rotation).mul(rest).conjugate().mul(child.rotation);
        if (q.w < 0) q.mul(-1);
        float angle = 2 * (float) Math.acos(Math.min(1, q.w));
        if (angle < 1e-6F) return;
        // q.xyz is sin(angle/2)*axis: normalize to the joint axis first.
        // The old code divided limits by the unnormalized vector, which both
        // allowed ~20 degrees of excess and scaled the correction by
        // sin(angle/2), so small violations were barely corrected at all.
        n.set(q.x, q.y, q.z);
        float axisLength = n.length();
        if (axisLength < 1e-6F) return;
        n.div(axisLength);
        float allowed = angle;
        if (Math.abs(n.x) > 1e-6F) allowed = Math.min(allowed, limit.x / Math.abs(n.x));
        if (Math.abs(n.y) > 1e-6F) allowed = Math.min(allowed, limit.y / Math.abs(n.y));
        if (Math.abs(n.z) > 1e-6F) allowed = Math.min(allowed, limit.z / Math.abs(n.z));
        // Deadband keeps a limb resting on its limit from chattering.
        if (angle <= allowed + .003F) return;
        float correctionAngle = Math.min(.15F, angle - allowed - .003F);
        n.rotate(dq.set(parent.rotation).mul(rest));
        float fraction = parent.inverseMass / (parent.inverseMass + child.inverseMass);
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
                if (!project(box, before, point, correction)) continue;
                float depth = correction.length();
                if (depth < 1e-7F) continue;
                n.set(correction).div(depth);
                float weight = weight(body, a, n);
                impulse.set(n).mul(depth / weight);
                apply(body, a, impulse);
                body.contact = true;
                body.supported |= n.y > .5F;
                if (Math.abs(n.y) < .5F) body.wallNormal.set(n.x, 0, n.z).normalize();
                a.set(r).rotate(body.rotation);
                point.set(a).add(body.position);
            }
        }
    }

    /** Capsule self contacts avoid unstable box-edge contacts between small bones. */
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
        // One millimetre of slop lets touching capsules rest without chatter.
        if (distance >= radius - .001F) return;
        if (distance > 1e-6F) n.div(distance);
        else {
            n.set(first.position).sub(second.position);
            if (n.lengthSquared() < 1e-8F) n.set(1, 0, 0);
            else n.normalize();
        }
        a.set(closestA).sub(first.position); b.set(closestB).sub(second.position);
        float weight = weight(first, a, n) + weight(second, b, n);
        impulse.set(n).mul((radius - distance) / weight);
        apply(first, a, impulse);
        apply(second, b, impulse.negate());
    }

    /** Swept point vs box; catches thin surfaces crossed between substeps. */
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
        // Tiled ground is many adjacent 1x1 boxes. A foot resting on top near a seam
        // is millimetres from the side face, so smallest-penetration would push it
        // sideways into the next block every substep: legs splay, joints stretch and
        // visibly detach. When the upward exit is shallow, always take it.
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

    /**
     * Adjacent block boxes form invisible seams: a foot resting on flat ground is
     * millimetres from a side face, so the solver pushes it sideways into the next
     * block instead of up. Merge face-touching boxes with identical cross-sections
     * into slabs before solving; the offline single-slab test never sees the seams.
     * Pure geometry, no Minecraft classes, so offline tests can use it directly.
     */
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
