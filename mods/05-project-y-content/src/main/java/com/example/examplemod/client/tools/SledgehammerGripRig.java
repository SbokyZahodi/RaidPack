package com.example.examplemod.client.tools;

import com.example.examplemod.content.SledgehammerMotion;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Pure grip geometry, also usable by the offline camera-clearance checks. */
public final class SledgehammerGripRig {
    private SledgehammerGripRig() { }

    public static Vector3f holding(boolean right) {
        return new Vector3f(right ? .065F : -.065F, SledgehammerMotion.HOLD_GRIP_Y, .035F);
    }

    public static Matrix4f scene(SledgehammerMotion.Pose motion, boolean right) {
        var grip = holding(right);
        return new Matrix4f().translation(motion.x(), motion.y(), motion.z())
                .rotateY((float) Math.toRadians(motion.yaw())).rotateX((float) Math.toRadians(motion.pitch()))
                .rotateZ((float) Math.toRadians(motion.roll())).scale(SledgehammerMotion.SCALE)
                .translate(-grip.x, -grip.y, -grip.z);
    }
}
