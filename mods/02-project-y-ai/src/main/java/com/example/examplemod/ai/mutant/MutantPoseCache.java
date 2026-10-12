package com.example.examplemod.ai.mutant;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntFunction;

/** Shared, bounded cache of skinned clip frames; fractional poses remain smooth. */
public final class MutantPoseCache {
    public record LoopSample(int steps, int step, float seconds) {}
    private record Key(String clip, int frame) {}
    private final Map<Key, float[][]> frames;

    public MutantPoseCache(int limit) {
        if (limit < 2) throw new IllegalArgumentException("Two frames are needed for interpolation");
        frames = new LinkedHashMap<>(16, .75F, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Key, float[][]> eldest) {
                return size() > limit;
            }
        };
    }

    /** Quantization follows clip phase, keeping GPU keys reusable across full cycles and LOD changes. */
    public static LoopSample loopSample(float seconds, float rate, int count, float hz) {
        float duration = count * rate;
        int steps = Math.max(1, Math.round(duration * hz));
        float frame = MutantMeshWeld.loopedFrame(seconds, rate, count, true);
        int step = Math.round(frame * steps / count) % steps;
        return new LoopSample(steps, step, step * duration / steps);
    }

    /** Baker returns immutable snapshots. Output belongs to the caller, never to the cache. */
    public void sample(String clip, float seconds, float rate, int count, boolean loop,
                       IntFunction<float[][]> baker, float[][] output) {
        float frame = MutantMeshWeld.loopedFrame(seconds, rate, count, loop);
        int first = (int) frame;
        int next = loop ? (first + 1) % count : Math.min(first + 1, count - 1);
        float blend = frame - first;
        float[][] left = frames.computeIfAbsent(new Key(clip, first), key -> baker.apply(key.frame));
        if (blend == 0 || first == next) {
            for (int m = 0; m < output.length; m++)
                System.arraycopy(left[m], 0, output[m], 0, output[m].length);
            return;
        }
        float[][] right = frames.computeIfAbsent(new Key(clip, next), key -> baker.apply(key.frame));
        for (int m = 0; m < output.length; m++) {
            float[] a = left[m], b = right[m], out = output[m];
            for (int i = 0; i < out.length; i += 6) {
                for (int j = 0; j < 6; j++) out[i + j] = a[i + j] + (b[i + j] - a[i + j]) * blend;
                float x = out[i + 3], y = out[i + 4], z = out[i + 5];
                float lengthSquared = x * x + y * y + z * z;
                if (lengthSquared > 0) {
                    float inverse = (float) (1 / Math.sqrt(lengthSquared));
                    out[i + 3] *= inverse; out[i + 4] *= inverse; out[i + 5] *= inverse;
                }
            }
        }
    }
}
