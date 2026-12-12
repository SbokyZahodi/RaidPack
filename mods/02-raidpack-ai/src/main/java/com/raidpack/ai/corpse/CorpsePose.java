package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A complete skeleton frame. Every corpse owns its arrays; living models never own them. */
public final class CorpsePose {
    public final Vector3f[] positions;
    public final Quaternionf[] rotations;

    public CorpsePose(int bones) {
        positions = new Vector3f[bones];
        rotations = new Quaternionf[bones];
        for (int i = 0; i < bones; i++) {
            positions[i] = new Vector3f();
            rotations[i] = new Quaternionf();
        }
    }

    public int[] encode() {
        int[] data = new int[positions.length * 7];
        for (int i = 0; i < positions.length; i++) {
            for (int j = 0; j < 3; j++) data[i * 7 + j] = Float.floatToIntBits(positions[i].get(j));
            Quaternionf q = rotations[i];
            data[i * 7 + 3] = Float.floatToIntBits(q.x);
            data[i * 7 + 4] = Float.floatToIntBits(q.y);
            data[i * 7 + 5] = Float.floatToIntBits(q.z);
            data[i * 7 + 6] = Float.floatToIntBits(q.w);
        }
        return data;
    }

    public static CorpsePose decode(int[] data) {
        if (data.length == 0 || data.length % 7 != 0 || data.length > 256 * 7)
            throw new IllegalArgumentException("Invalid corpse frame length");
        CorpsePose frame = new CorpsePose(data.length / 7);
        for (int i = 0; i < frame.positions.length; i++) {
            for (int j = 0; j < 3; j++) frame.positions[i].setComponent(j, Float.intBitsToFloat(data[i * 7 + j]));
            frame.rotations[i].set(Float.intBitsToFloat(data[i * 7 + 3]), Float.intBitsToFloat(data[i * 7 + 4]),
                    Float.intBitsToFloat(data[i * 7 + 5]), Float.intBitsToFloat(data[i * 7 + 6]));
            if (!frame.positions[i].isFinite() || !frame.rotations[i].isFinite()
                    || frame.rotations[i].lengthSquared() < .5F)
                throw new IllegalArgumentException("Invalid corpse transform");
            frame.rotations[i].normalize();
        }
        return frame;
    }

    public void copyFrom(CorpsePose source) {
        int count = Math.min(positions.length, source.positions.length);
        for (int i = 0; i < count; i++) {
            positions[i].set(source.positions[i]);
            rotations[i].set(source.rotations[i]);
        }
    }

    public void interpolate(CorpsePose previous, CorpsePose next, float alpha) {
        alpha = Math.max(0, Math.min(1, alpha));
        for (int i = 0; i < positions.length; i++) {
            positions[i].set(previous.positions[i]).lerp(next.positions[i], alpha);
            rotations[i].set(previous.rotations[i]).slerp(next.rotations[i], alpha);
        }
    }
}
