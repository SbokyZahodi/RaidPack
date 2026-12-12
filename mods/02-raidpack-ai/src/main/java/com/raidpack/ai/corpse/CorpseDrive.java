package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Muscle tone and reflex layer between the death event and the limp ragdoll.
 *
 * <p>A corpse normally starts as a loose stack of boxes: the first frame is the
 * immobile standing pose and the only force is gravity. A body that dies does
 * not behave that way. For a fraction of a second it still has tone: the torso
 * reacts to the hit, the legs try to keep support, one arm reaches for the
 * ground, and only then the joints go slack. This interface is the only thing
 * the solver knows about that behaviour; it never contains choreography itself
 * and never touches Minecraft classes, so the offline rig tests can drive it.</p>
 *
 * <p>All directions are in the solver frame used by {@link CorpseRig}: metres,
 * {@code +Y} up, and the rig's own {@code rotationY(yaw)} facing. Angular rates
 * are radians per second. A drive is created once, ticks once per server tick
 * together with the rig, and is thrown away with the corpse.</p>
 */
public interface CorpseDrive {
    /**
     * Spawn-time rotation relative to the bone's parent, in the bone's local
     * rest frame. Applied once by the rig so the body keeps a death stance
     * instead of snapping to the loose rest pose. Identity when unused.
     */
    void stance(int bone, Quaternionf out);

    /**
     * One-shot spawn impulse in world coordinates (metres/second linear, radians/second
     * angular) applied to each bone after the spawn pose is constructed. Keeps frame 0
     * visually continuous while delivering localized hit impact (headshot whip, shoulder spin,
     * shotgun knockback) on the very first physics tick.
     */
    default void initialImpulse(int bone, Vector3f linearOut, Vector3f angularOut) {
        linearOut.zero();
        angularOut.zero();
    }

    /**
     * Steering angular velocity for one bone, in that bone's <em>own</em>
     * current frame. The solver rotates it into world space and adds it to the
     * body once per tick, so "pitch the torso forward" stays a forward pitch
     * while the body is already falling.
     */
    void steer(int bone, Vector3f out);

    /**
     * Extra angular speed when the trunk first tips into the fall, in the
     * trunk's frame. The solver fades it out over a short window while terrain
     * and joint limits determine where the limb can settle.
     */
    default void release(int bone, Vector3f out) { out.zero(); }

    /**
     * Multiplier for the angular damping of a bone whose box touches terrain.
     * 1 keeps the default behaviour; smaller values make a limb resist a fall
     * under the body (a hand or knee taking weight while tone remains).
     */
    float brace(int bone, boolean contact);

    /**
     * Extra downward velocity for the whole body in metres per second for this
     * tick, applied to the root body while tone remains. A leg that stops
     * holding weight folds under the pelvis and the trunk drops faster than
     * gravity; this six-bone skeleton has no knee, so the drop of the trunk is
     * expressed here instead of emerging from the joint limits. The rig clamps
     * it and never applies it after the drive went inactive.
     */
    default void drop(Vector3f out) { out.zero(); }

    /** Remaining muscle tone: 1 at the instant of death, 0 when fully limp. */
    float tone();

    /** False once active steering and bracing have ended. */
    boolean active();

    /** Advances the drive by one server tick. Called exactly once per rig tick. */
    void advance();
}
