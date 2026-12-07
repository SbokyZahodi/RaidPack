package com.example.examplemod.compat.render;

import com.example.examplemod.client.NpcRenderContext;
import dev.kosmx.playerAnim.core.util.Vec3f;

/** Two bounded samples live on each known PlayerAnimator BodyPart. Only exact
 * repeated leaf queries inside an NPC render are reused; modifiers, fades,
 * animator setup and the renderer still execute in their original order. */
public final class NpcAnimationSamples {
    public static final class Sample {
        private long epoch;
        private int tick, delta, x, y, z;
        private boolean loop, passthrough;
        private Vec3f result;
    }

    private NpcAnimationSamples() { }

    public static Vec3f find(Sample sample, int tick, float delta, boolean loop, Vec3f input) {
        long epoch = NpcRenderContext.sampleEpoch();
        if (epoch == 0 || sample == null || sample.epoch != epoch || sample.tick != tick
                || sample.delta != Float.floatToRawIntBits(delta) || sample.loop != loop
                || !known(input) || !same(sample, input)) return null;
        // A missing/disabled part returns its input, including that input's identity.
        return sample.passthrough ? input : sample.result;
    }

    public static Sample remember(Sample sample, int tick, float delta, boolean loop, Vec3f input, Vec3f result) {
        long epoch = NpcRenderContext.sampleEpoch();
        if (epoch == 0 || !known(input) || !known(result)) return sample;
        if (sample == null) sample = new Sample();
        sample.epoch = epoch; sample.tick = tick; sample.delta = Float.floatToRawIntBits(delta); sample.loop = loop;
        sample.x = Float.floatToRawIntBits(input.getX());
        sample.y = Float.floatToRawIntBits(input.getY());
        sample.z = Float.floatToRawIntBits(input.getZ());
        sample.passthrough = result == input;
        sample.result = result;
        return sample;
    }

    private static boolean known(Vec3f v) { return v != null && v.getClass() == Vec3f.class; }
    private static boolean same(Sample a, Vec3f b) {
        return a.x == Float.floatToRawIntBits(b.getX())
                && a.y == Float.floatToRawIntBits(b.getY())
                && a.z == Float.floatToRawIntBits(b.getZ());
    }
}
