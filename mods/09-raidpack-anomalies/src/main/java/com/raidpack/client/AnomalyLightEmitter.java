package com.raidpack.client;

import com.raidpack.anomalies.AnomalyType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.List;

/**
 * Dynamic colored 3D point-light profiles and uniform packing for anomaly fields
 * and discharges. Runs client-side on top of scene color/depth so each anomaly
 * casts true colored, flickering, normal-shaded light regardless of shaderpack.
 */
public final class AnomalyLightEmitter {
    static final int MAX_LIGHTS = 16;
    static final int PACK_COUNT = MAX_LIGHTS / 2;

    public record Light(float viewX, float viewY, float viewZ, float radius,
                 float r, float g, float b, float scatter,
                 double sortScore) { }

    public record Spec(double heightOffset, float radius, float r, float g, float b,
                float intensity, float scatter) { }

    private AnomalyLightEmitter() { }

    /** Idle colored point light for a standing anomaly field, or null if non-luminous. */
    static Spec idle(AnomalyType type, float sx, float sz, double time, long seed, float fade) {
        if (fade <= 0.0F) {
            return null;
        }
        float footprint = Math.max(sx, sz);
        double phase = (seed & 1023L) * 0.017;
        double sec = time / 20.0;
        return switch (type) {
            case ELECTRA -> {
                // Smooth electrical hum + occasional arc surges; kept near the ground arcs so
                // slopes and grass catch a soft cyan glow without washing out overhead canopies.
                double hum = 0.88 + 0.12 * Math.sin(sec * 6.8 + phase);
                double crackle = 0.5 + 0.5 * Math.sin(sec * 21.0 + phase * 2.3)
                        * Math.cos(sec * 33.0 - phase * 1.7);
                double surge = Math.pow(crackle, 5.0) * 0.34;
                float pulse = (float) (hum + surge);
                float radius = Math.max(6.2F, Math.min(14.5F, footprint * 1.95F + 4.1F));
                yield new Spec(0.90D, radius, 0.16F, 0.56F, 1.00F, 1.06F * pulse * fade, 0.0085F);
            }
            case KISSEL -> {
                // Slow organic bubbling bioluminescence hugging the pool and nearby grass.
                double breathe = 0.89 + 0.11 * Math.sin(sec * 2.4 + phase)
                        + 0.05 * Math.sin(sec * 5.7 + phase * 1.9);
                float radius = Math.max(5.4F, Math.min(13.5F, footprint * 1.85F + 3.2F));
                yield new Spec(0.75D, radius, 0.24F, 0.90F, 0.16F, 0.78F * (float) breathe * fade, 0.007F);
            }
            case LIGHTER -> {
                // Stalker Burner stays sneaky at rest: only an intimate ember kiss over scorched cracks.
                double ember = 0.86 + 0.14 * Math.sin(sec * 3.8 + phase);
                float radius = Math.max(2.2F, Math.min(6.8F, footprint * 1.1F + 0.60F));
                yield new Spec(0.28D, radius, 1.00F, 0.34F, 0.05F, 0.16F * (float) ember * fade, 0.0015F);
            }
            case BLACKHOLE -> {
                // Subtle eerie violet accretion rim without breaking the dark singularity silhouette.
                double throb = 0.88 + 0.12 * Math.sin(sec * 2.0 + phase);
                float radius = Math.max(3.6F, Math.min(10.0F, footprint * 1.5F + 1.25F));
                yield new Spec(0.85D, radius, 0.44F, 0.20F, 0.92F, 0.22F * (float) throb * fade, 0.006F);
            }
            case STEAM, CAROUSEL, TRAMPOLINE -> null;
        };
    }

    /** Transient high-intensity discharge or windup flash, or null if non-luminous. */
    static Spec trigger(AnomalyType type, boolean windup, float age, double time) {
        float clamped = Math.max(0.0F, Math.min(1.0F, age));
        float rem = 1.0F - clamped;
        double sec = time / 20.0;
        if (windup) {
            return switch (type) {
                case ELECTRA -> new Spec(0.90D, 8.5F, 0.24F, 0.68F, 1.00F,
                        (0.60F + 1.10F * clamped), 0.015F);
                case LIGHTER -> new Spec(0.80D, 7.5F, 1.00F, 0.44F, 0.08F,
                        (0.50F + 1.20F * clamped), 0.013F);
                default -> null;
            };
        }
        return switch (type) {
            case ELECTRA -> {
                float restrike = (clamped > 0.22F && clamped < 0.50F) ? 1.28F : 1.0F;
                float power = 3.4F * (float) Math.pow(rem, 1.55) * restrike;
                yield new Spec(1.25D, 14.0F, 0.38F, 0.78F, 1.00F, power, 0.024F);
            }
            case LIGHTER -> {
                float flicker = 0.86F + 0.14F * (float) Math.sin(sec * 31.0);
                float power = 3.2F * (float) Math.pow(rem, 1.25) * flicker;
                yield new Spec(1.35D, 14.0F, 1.00F, 0.46F, 0.10F, power, 0.020F);
            }
            case KISSEL -> new Spec(0.75D, 9.5F, 0.36F, 0.98F, 0.18F,
                    1.9F * (float) Math.pow(rem, 1.4), 0.015F);
            case BLACKHOLE -> new Spec(0.90D, 7.5F, 0.50F, 0.24F, 0.96F,
                    1.0F * (float) Math.pow(rem, 1.5), 0.013F);
            case STEAM, CAROUSEL, TRAMPOLINE -> null;
        };
    }

    /** Transforms a camera-relative world point into view space and builds a Light entry. */
    public static Light build(Matrix4f worldView, double relX, double relY, double relZ,
                       Spec spec, boolean priority) {
        Vector3f viewPos = worldView.transformPosition((float) relX, (float) relY, (float) relZ, new Vector3f());
        double distSqr = relX * relX + relY * relY + relZ * relZ;
        // Discharges always win budget slots over distant idle fields.
        double score = priority ? distSqr * 0.05 - 1000.0 : distSqr;
        return new Light(
                viewPos.x, viewPos.y, viewPos.z, spec.radius(),
                spec.r() * spec.intensity(), spec.g() * spec.intensity(), spec.b() * spec.intensity(),
                spec.scatter(), score);
    }

    /** Sorts by priority/distance and packs up to MAX_LIGHTS entries into PACK_COUNT mat4 uniforms. */
    static int pack(List<Light> lights, Matrix4f[] packs) {
        if (lights.isEmpty()) {
            return 0;
        }
        lights.sort(Comparator.comparingDouble(Light::sortScore));
        int count = Math.min(lights.size(), Math.min(MAX_LIGHTS, packs.length * 2));
        for (int p = 0; p < packs.length; p++) {
            packs[p].zero();
        }
        for (int i = 0; i < count; i++) {
            Light light = lights.get(i);
            Matrix4f pack = packs[i >> 1];
            if ((i & 1) == 0) {
                pack.m00(light.viewX()).m01(light.viewY()).m02(light.viewZ()).m03(light.radius());
                pack.m10(light.r()).m11(light.g()).m12(light.b()).m13(light.scatter());
            } else {
                pack.m20(light.viewX()).m21(light.viewY()).m22(light.viewZ()).m23(light.radius());
                pack.m30(light.r()).m31(light.g()).m32(light.b()).m33(light.scatter());
            }
        }
        return count;
    }
}
