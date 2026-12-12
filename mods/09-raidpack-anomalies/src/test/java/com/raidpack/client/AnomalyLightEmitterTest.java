package com.raidpack.client;

import com.raidpack.anomalies.AnomalyType;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/** Offline regression for deferred anomaly point-light profiles and uniform packing. */
public final class AnomalyLightEmitterTest {
    public static void main(String[] args) {
        // Idle luminous types vs non-luminous physical anomalies.
        AnomalyLightEmitter.Spec electra = AnomalyLightEmitter.idle(AnomalyType.ELECTRA, 1.5F, 1.5F, 120.0, 42L, 1.0F);
        require(electra != null && electra.b() > electra.g() && electra.g() > electra.r(),
                "Electra light must be electric blue-cyan");
        require(electra.radius() >= 6.0F && electra.radius() <= 10.0F && electra.intensity() > 0.8F,
                "Electra idle light must stay localized yet readable");

        AnomalyLightEmitter.Spec kissel = AnomalyLightEmitter.idle(AnomalyType.KISSEL, 1.5F, 1.5F, 120.0, 42L, 1.0F);
        require(kissel != null && kissel.g() > kissel.r() && kissel.g() > kissel.b(),
                "Kissel light must be acid green");

        AnomalyLightEmitter.Spec lighterIdle = AnomalyLightEmitter.idle(AnomalyType.LIGHTER, 1.5F, 1.5F, 120.0, 42L, 1.0F);
        AnomalyLightEmitter.Spec lighterBurst = AnomalyLightEmitter.trigger(AnomalyType.LIGHTER, false, 0.1F, 120.0);
        require(lighterIdle != null && lighterBurst != null
                        && lighterIdle.intensity() < 0.3F && lighterBurst.intensity() > 2.0F,
                "Lighter must stay dim at rest and flare brightly on eruption");
        require(lighterBurst.r() > lighterBurst.g() && lighterBurst.g() > lighterBurst.b(),
                "Lighter eruption must be warm fiery orange");

        AnomalyLightEmitter.Spec electraBurst = AnomalyLightEmitter.trigger(AnomalyType.ELECTRA, false, 0.05F, 120.0);
        require(electraBurst != null && electraBurst.radius() >= 12.0F && electraBurst.intensity() > electra.intensity(),
                "Electra discharge flash must exceed idle light");

        require(AnomalyLightEmitter.idle(AnomalyType.STEAM, 2.0F, 2.0F, 100.0, 1L, 1.0F) == null,
                "Steam must remain non-luminous");
        require(AnomalyLightEmitter.idle(AnomalyType.CAROUSEL, 2.0F, 2.0F, 100.0, 1L, 1.0F) == null,
                "Carousel must remain non-luminous");
        require(AnomalyLightEmitter.idle(AnomalyType.TRAMPOLINE, 2.0F, 2.0F, 100.0, 1L, 1.0F) == null,
                "Trampoline must remain non-luminous");
        require(AnomalyLightEmitter.idle(AnomalyType.ELECTRA, 1.5F, 1.5F, 120.0, 42L, 0.0F) == null,
                "Zero fade must emit no light");

        // Packing order: discharge priority beats closer idle lights, and columns match GLSL layout.
        Matrix4f identity = new Matrix4f();
        List<AnomalyLightEmitter.Light> lights = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            lights.add(AnomalyLightEmitter.build(identity, i + 1.0, 0.0, -5.0 - i, electra, false));
        }
        AnomalyLightEmitter.Light burst = AnomalyLightEmitter.build(identity, 2.0, 1.5, -18.0, electraBurst, true);
        lights.add(burst);

        Matrix4f[] packs = new Matrix4f[AnomalyLightEmitter.PACK_COUNT];
        for (int i = 0; i < packs.length; i++) {
            packs[i] = new Matrix4f();
        }
        int packed = AnomalyLightEmitter.pack(lights, packs);
        require(packed == AnomalyLightEmitter.MAX_LIGHTS, "Pack must cap at MAX_LIGHTS");

        Vector4f col0 = packs[0].getColumn(0, new Vector4f());
        Vector4f col1 = packs[0].getColumn(1, new Vector4f());
        require(Math.abs(col0.x - 2.0F) < 1e-5F && Math.abs(col0.y - 1.5F) < 1e-5F
                        && Math.abs(col0.z - (-18.0F)) < 1e-5F && Math.abs(col0.w - electraBurst.radius()) < 1e-5F,
                "Priority discharge light must pack into slot 0");
        require(col1.z > col1.x && col1.w > 0.0F, "Slot 0 color/scatter column mismatch");

        // Unused packs must be zeroed when fewer lights are active.
        List<AnomalyLightEmitter.Light> single = new ArrayList<>();
        single.add(AnomalyLightEmitter.build(identity, 0.0, 1.0, -4.0, kissel, false));
        require(AnomalyLightEmitter.pack(single, packs) == 1, "Single light count mismatch");
        Vector4f emptySlot = packs[0].getColumn(2, new Vector4f());
        require(emptySlot.lengthSquared() == 0.0F, "Unused column must be zeroed");

        System.out.println("AnomalyLightEmitterTest passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
