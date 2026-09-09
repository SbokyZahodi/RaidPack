package com.example.examplemod.ai.corpse;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.Random;

/**
 * Client-side ragdoll root shared by every corpse kind: ballistic
 * centre-of-mass flight with world collision plus a tumbling body-local
 * orientation that settles into a lying pose.
 *
 * <p>The ground clamp is orientation-aware: {@code halfHeight} is the
 * feet-to-centre distance, {@code restClearance} the lying half-thickness,
 * and the required clearance blends between them by how upright the body
 * currently is. An upright corpse therefore rests on its feet and tips over
 * instead of hovering or sinking.</p>
 *
 * <p>The server corpse entity never moves, so each client freely simulates
 * its own copy from the synced kill impulse. Once the body is asleep the rig
 * stops integrating and renderers freeze the last pose.</p>
 */
public final class CorpseRig {
    private static final float DT = 1.0F / 20.0F;
    private static final float GRAVITY = 24.0F;
    private static final float TERMINAL = 16.0F;
    private static final float MAX_SPIN = 2.2F;
    /** Ticks grounded before the rig is forced asleep regardless of residual motion. */
    private static final int FORCE_SLEEP_TICKS = 100;

    /** Body centre in world blocks; {@link #pos} is the current step. */
    public final Vector3f pos = new Vector3f();
    /** Body-local orientation; identity means upright as rendered. */
    public final Quaternionf rot = new Quaternionf();
    /** Terrain height below the body from the last step; {@code -INF} over a void. */
    public float groundY = Float.NEGATIVE_INFINITY;

    private final Vector3f prevPos = new Vector3f();
    private final Quaternionf prevRot = new Quaternionf();
    private final Vector3f velocity = new Vector3f();
    private final Vector3f angVel = new Vector3f();
    private final Quaternionf settle = new Quaternionf();
    private final Vector3f renderPos = new Vector3f();
    private final Quaternionf renderRot = new Quaternionf();
    private final Quaternionf scratch = new Quaternionf();
    private final Vector3f bodyUp = new Vector3f();
    private final float halfHeight;
    private final float restClearance;
    private int groundedTicks;
    private int sleepTicks;
    private boolean asleep;

    /**
     * @param x y z          world position of the body centre at death
     * @param impulseX Y Z   kill impulse in blocks per tick
     * @param halfHeight     upright feet-to-centre distance of the body
     * @param restClearance  centre height above ground once the body lies still
     * @param seed           per-corpse pose randomisation
     */
    public CorpseRig(double x, double y, double z, double impulseX, double impulseY, double impulseZ,
                     float halfHeight, float restClearance, int seed) {
        this.halfHeight = halfHeight;
        this.restClearance = restClearance;
        pos.set((float) x, (float) y, (float) z);
        prevPos.set(pos);
        // Impulses arrive in blocks-per-tick; physics runs in blocks-per-second.
        velocity.set((float) impulseX * 20.0F, (float) impulseY * 20.0F, (float) impulseZ * 20.0F);
        Random random = new Random(seed);
        // Tumble around the horizontal axis perpendicular to the flight direction.
        Vector3f horizontal = new Vector3f(velocity.x, 0.0F, velocity.z);
        if (horizontal.lengthSquared() > 1.0F) {
            angVel.set(-horizontal.z, 0.0F, horizontal.x).normalize();
        } else {
            angVel.set(random.nextFloat() - 0.5F, random.nextFloat() - 0.5F, random.nextFloat() - 0.5F)
                    .normalize();
        }
        angVel.mul(Math.min(MAX_SPIN, 1.4F + random.nextFloat() * 1.0F + horizontal.length() * 0.12F));
        boolean onBack = random.nextBoolean();
        settle.rotationY((random.nextFloat() - 0.5F) * 1.6F)
                .rotateX((onBack ? 1.0F : -1.0F)
                        * ((float) Math.PI * 0.5F + (random.nextFloat() - 0.5F) * 0.45F))
                .rotateZ((random.nextFloat() - 0.5F) * 0.4F);
        prevRot.set(rot);
    }

    /** Rig of a humanoid corpse; the pivot sits at hip height above the feet. */
    public static CorpseRig forNpc(NpcCorpseEntity entity, float pivotY) {
        return new CorpseRig(entity.getX(), entity.getY() + pivotY, entity.getZ(),
                entity.getImpulseX(), entity.getImpulseY(), entity.getImpulseZ(),
                pivotY, 0.16F, entity.getSeed());
    }

    public boolean asleep() {
        return asleep;
    }

    public boolean grounded() {
        return groundedTicks > 0;
    }

    /** Consecutive ticks the body has rested on the ground. */
    public int groundedTicks() {
        return groundedTicks;
    }

    /** Clearance the body needs right now, between lying thickness and upright half-height. */
    private float currentExtent() {
        bodyUp.set(0.0F, 1.0F, 0.0F).rotate(rot);
        return restClearance + (halfHeight - restClearance) * Math.abs(bodyUp.y);
    }

    /** Advances the simulation by one client tick; skipped while asleep. */
    public void tick(ClientLevel level) {
        if (asleep) {
            return;
        }
        prevPos.set(pos);
        prevRot.set(rot);
        velocity.y -= GRAVITY * DT;
        if (velocity.lengthSquared() > TERMINAL * TERMINAL) {
            velocity.normalize(TERMINAL);
        }
        Vec3 from = new Vec3(pos.x, pos.y, pos.z);
        Vec3 to = from.add(velocity.x * DT, velocity.y * DT, velocity.z * DT);
        BlockHitResult wall = level.clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
        if (wall.getType() != BlockHitResult.Type.MISS) {
            Direction normal = wall.getDirection();
            pos.set((float) wall.getLocation().x + normal.getStepX() * 0.04F,
                    (float) wall.getLocation().y + normal.getStepY() * 0.04F,
                    (float) wall.getLocation().z + normal.getStepZ() * 0.04F);
            Vector3f n = new Vector3f(normal.getStepX(), normal.getStepY(), normal.getStepZ());
            float into = velocity.dot(n);
            if (into < 0.0F) {
                velocity.sub(n.mul(into * 1.3F)); // bounce with 0.3 restitution
            }
            velocity.mul(0.65F);
            angVel.mul(0.65F);
        } else {
            pos.add(velocity.x * DT, velocity.y * DT, velocity.z * DT);
        }
        // Terrain contact keeps the body above the ground plane.
        Vec3 down = new Vec3(pos.x, pos.y, pos.z).add(0.0D, -(halfHeight + 0.6D), 0.0D);
        BlockHitResult ground = level.clip(new ClipContext(new Vec3(pos.x, pos.y, pos.z), down,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
        groundY = ground.getType() == BlockHitResult.Type.MISS
                ? Float.NEGATIVE_INFINITY : (float) ground.getLocation().y;
        if (groundY > -1.0E9F && pos.y - currentExtent() < groundY) {
            pos.y = groundY + currentExtent();
            if (velocity.y < 0.0F) velocity.y = -velocity.y * 0.25F;
            velocity.x *= 0.5F;
            velocity.z *= 0.5F;
            angVel.mul(0.5F);
            groundedTicks++;
        } else {
            groundedTicks = 0;
        }
        if (groundedTicks > 3 && groundY > -1.0E9F) {
            // Settle: lean into the lying pose and ease the centre to its rest height.
            rot.slerp(settle, Math.min(0.18F, 0.04F * groundedTicks));
            pos.y += (groundY + restClearance - pos.y) * 0.2F;
        } else {
            float speed = angVel.length();
            if (speed > 1.0E-4F) {
                rot.premul(new Quaternionf().rotationAxis(
                        speed * DT, angVel.x / speed, angVel.y / speed, angVel.z / speed));
            }
            angVel.mul(0.98F);
        }
        boolean groundedLongEnough = groundedTicks > 15;
        if (groundedLongEnough && velocity.lengthSquared() < 0.0025F
                && angVel.lengthSquared() < 0.003F
                && scratch.set(rot).difference(settle).angle() < 0.08F) {
            if (++sleepTicks > 15) {
                fallAsleep();
                return;
            }
        } else {
            sleepTicks = 0;
        }
        if (groundedTicks > FORCE_SLEEP_TICKS) {
            fallAsleep();
        }
        // A NaN anywhere means the simulation diverged; freeze on the lying pose.
        if (!isFinite()) {
            fallAsleep();
        }
    }

    private void fallAsleep() {
        asleep = true;
        rot.set(settle);
        prevRot.set(rot);
        if (groundY > -1.0E9F) {
            pos.y = groundY + restClearance;
        }
        velocity.zero();
        angVel.zero();
        prevPos.set(pos);
    }

    private boolean isFinite() {
        return Float.isFinite(pos.x) && Float.isFinite(pos.y) && Float.isFinite(pos.z)
                && Float.isFinite(rot.x) && Float.isFinite(rot.y)
                && Float.isFinite(rot.z) && Float.isFinite(rot.w);
    }

    /** Interpolated body centre this frame into {@code out}. */
    public Vector3f renderPos(float partialTick, Vector3f out) {
        return out.set(prevPos).lerp(pos, Mth.clamp(partialTick, 0.0F, 1.0F));
    }

    /** Interpolated body-local orientation this frame into {@code out}. */
    public Quaternionf renderRot(float partialTick, Quaternionf out) {
        return out.set(prevRot).nlerp(rot, Mth.clamp(partialTick, 0.0F, 1.0F));
    }
}
