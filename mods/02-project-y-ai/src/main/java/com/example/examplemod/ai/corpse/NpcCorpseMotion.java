package com.example.examplemod.ai.corpse;

import org.joml.Vector3f;

import java.util.Random;

/** One server-chosen loss of balance, in world axes and solver units (metres/second). */
public final class NpcCorpseMotion {
    public static final float MAX_HORIZONTAL_SPEED = .8F;
    final Vector3f velocity;
    final Vector3f direction;
    private final Vector3f[] angularVelocity = new Vector3f[6];

    public NpcCorpseMotion(int seed, float yaw, Vector3f movement, Vector3f hitDirection) {
        Random random = new Random(seed);
        velocity = new Vector3f(movement.x, 0, movement.z).mul(.35F);
        if (velocity.lengthSquared() > MAX_HORIZONTAL_SPEED * MAX_HORIZONTAL_SPEED)
            velocity.normalize(MAX_HORIZONTAL_SPEED);
        // Inherit a fall/jump, but never add an upward death kick.
        velocity.y = Math.max(-15, Math.min(1.6F, movement.y));

        Vector3f travel = new Vector3f(movement.x, 0, movement.z);
        float speed = travel.length();
        direction = new Vector3f(hitDirection.x, 0, hitDirection.z);
        if (direction.lengthSquared() > 1e-6F) {
            direction.normalize();
            if (speed > .02F) direction.add(travel.normalize(Math.min(.65F, speed * .4F)));
        } else if (speed > .02F) {
            direction.set(travel).normalize();
        } else {
            // Environmental deaths and quest bodies have no attacker: choose any side.
            direction.set(0, 0, 1).rotateY(yaw + random.nextFloat() * (float) (Math.PI * 2));
        }
        direction.normalize().rotateY((random.nextFloat() - .5F) * .8F);
        Vector3f lean = new Vector3f(direction.z, 0, -direction.x);
        for (int i = 0; i < angularVelocity.length; i++) {
            float variation = i < 2 ? .25F : i < 4 ? 2.4F : 1.2F;
            // The torso loses balance in the hit/travel direction. Released
            // limbs lag and swing independently, rather than all copying that
            // same lean (which made both arms and legs fall in parallel).
            float follow = i < 2 ? 1 : .25F;
            angularVelocity[i] = new Vector3f(lean).mul(follow * (.8F + random.nextFloat() * .4F))
                    .add(new Vector3f(signed(random), signed(random), signed(random))
                            .mul(variation).rotateY(yaw));
        }
        angularVelocity[0].fma(.6F, lean);
    }

    Vector3f angularVelocity(int bone) {
        return angularVelocity[bone];
    }

    private static float signed(Random random) {
        return random.nextFloat() * 2 - 1;
    }
}
