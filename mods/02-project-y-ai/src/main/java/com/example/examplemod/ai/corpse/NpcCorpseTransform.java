package com.example.examplemod.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Converts world-space physics bones into Minecraft ModelPart coordinates. */
public final class NpcCorpseTransform {
    private NpcCorpseTransform() { }

    public static Vector3f pivot(Vector3f world) {
        return new Vector3f(-world.x, -world.y, world.z).mul(16);
    }

    public static Vector3f angles(Quaternionf world) {
        // S * R * S, where S = diag(-1,-1,1). ModelPart applies Z, Y, X.
        Quaternionf q = new Quaternionf(-world.x, -world.y, world.z, world.w).normalize();
        return new Vector3f(
                (float) Math.atan2(2 * (q.w * q.x + q.y * q.z), 1 - 2 * (q.x * q.x + q.y * q.y)),
                (float) Math.asin(Math.max(-1, Math.min(1, 2 * (q.w * q.y - q.z * q.x)))),
                (float) Math.atan2(2 * (q.w * q.z + q.x * q.y), 1 - 2 * (q.y * q.y + q.z * q.z)));
    }
}
