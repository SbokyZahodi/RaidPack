package com.raidpack.client;

import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.ToxicityRules;

/**
 * Pure-Java model for restrained physical camera reactions to internal
 * contamination: dizzy breathing sway, psi micro-tremors, critical FOV
 * constriction and cough/groan body spasms.
 */
final class ContaminationCameraModel {
    static final Offsets ZERO = new Offsets(0.0F, 0.0F, 0.0F, 0.0F);

    record Offsets(float pitch, float yaw, float roll, float fovDelta) {
        boolean present() {
            return Math.abs(pitch) > 0.0005F || Math.abs(yaw) > 0.0005F
                    || Math.abs(roll) > 0.0005F || Math.abs(fovDelta) > 0.0005F;
        }
    }

    private float sicknessPrev;
    private float sicknessCurr;
    private float psiPrev;
    private float psiCurr;
    private float heartPhasePrev;
    private float heartPhaseCurr;
    private int spasmAgeTicks = -1;
    private int spasmDurationTicks;
    private boolean spasmCough;
    private float spasmPeak;
    private float spasmSide = 1.0F;
    private long ticks;

    void tick(int bio, int thermal, int radiation, int psi, int toxicity) {
        ticks++;
        sicknessPrev = sicknessCurr;
        psiPrev = psiCurr;
        heartPhasePrev = heartPhaseCurr;

        float dBio = norm(bio, InfectionLevels.MAX_VALUE);
        float dTherm = norm(thermal, InfectionLevels.MAX_VALUE);
        float dRad = norm(radiation, InfectionLevels.MAX_VALUE);
        float dPsi = norm(psi, InfectionLevels.MAX_VALUE);
        float tox = toxicityDistress(toxicity);

        float targetSickness = computeSickness(dBio, dTherm, dRad, dPsi, tox);
        sicknessCurr = approach(sicknessCurr, targetSickness);
        psiCurr = approach(psiCurr, dPsi);

        float bpm = 62.0F + 76.0F * sicknessCurr;
        heartPhaseCurr += (bpm / 60.0F) / 20.0F;
        if (heartPhasePrev > 1024.0F && heartPhaseCurr > 1024.0F) {
            heartPhasePrev -= 1024.0F;
            heartPhaseCurr -= 1024.0F;
        }

        if (spasmAgeTicks >= 0) {
            spasmAgeTicks++;
            if (spasmAgeTicks >= spasmDurationTicks) {
                spasmAgeTicks = -1;
            }
        }
    }

    void triggerSymptom(boolean cough, float severity) {
        spasmCough = cough;
        spasmDurationTicks = cough ? 18 : 24;
        spasmPeak = 0.42F + 0.58F * clamp01(severity);
        spasmSide = -spasmSide;
        spasmAgeTicks = 0;
    }

    void reset() {
        sicknessPrev = sicknessCurr = 0.0F;
        psiPrev = psiCurr = 0.0F;
        heartPhasePrev = heartPhaseCurr = 0.0F;
        spasmAgeTicks = -1;
        spasmDurationTicks = 0;
        spasmCough = false;
        spasmPeak = 0.0F;
        ticks = 0;
    }

    Offsets sample(float partialTick) {
        float fraction = clamp01(partialTick);
        float sickness = lerp(sicknessPrev, sicknessCurr, fraction);
        float psi = lerp(psiPrev, psiCurr, fraction);
        boolean hasSpasm = spasmAgeTicks >= 0 && spasmDurationTicks > 0;
        if (sickness <= 0.08F && psi <= 0.22F && !hasSpasm) {
            return ZERO;
        }

        double t = (ticks + fraction) / 20.0D;
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        float fov = 0.0F;

        // Restrained unsteady breathing and heaviness sway above the damage threshold.
        float rawSway = smoothstep(0.12F, 1.0F, sickness);
        float sway = rawSway * (0.42F + 0.58F * rawSway);
        if (sway > 0.0005F) {
            roll += sway * (float) (1.10D * Math.sin(t * 1.18D) + 0.52D * Math.sin(t * 2.03D + 1.4D));
            pitch += sway * (0.42F + (float) (0.50D * Math.sin(t * 1.54D + 0.6D)
                    + 0.22D * Math.cos(t * 2.41D)));
            yaw += sway * (float) (0.36D * Math.sin(t * 0.91D + 2.1D) + 0.18D * Math.cos(t * 1.67D));
        }

        // Brief nervous mental tremor bursts under heavy psi exposure.
        float psiPower = smoothstep(0.22F, 1.0F, psi);
        if (psiPower > 0.0005F) {
            double gateWave = Math.max(0.0D, Math.sin(t * 0.88D + 0.7D * Math.sin(t * 0.37D)));
            float burst = (float) Math.pow(gateWave, 10.0D) * psiPower;
            roll += burst * (float) Math.sin(t * 21.5D) * 0.52F;
            pitch += burst * (float) Math.cos(t * 18.7D) * 0.32F;
            yaw += burst * (float) Math.sin(t * 16.3D + 1.1D) * 0.28F;
        }

        // Physical cough double-heave or weary groan slump synced to the character's voice.
        if (hasSpasm) {
            float progress = clamp01((spasmAgeTicks + fraction) / (float) spasmDurationTicks);
            if (spasmCough) {
                float first = (float) Math.exp(-Math.pow((progress - 0.13F) / 0.095F, 2.0D));
                float second = 0.68F * (float) Math.exp(-Math.pow((progress - 0.40F) / 0.12F, 2.0D));
                float recoil = -0.18F * (float) Math.exp(-Math.pow((progress - 0.26F) / 0.07F, 2.0D));
                float env = clamp01(Math.max(first, second) * (1.0F - smoothstep(0.55F, 1.0F, progress)));
                pitch += (Math.max(first, second) + recoil) * (1.0F - smoothstep(0.60F, 1.0F, progress))
                        * 2.45F * spasmPeak;
                roll += spasmSide * env * 0.78F * spasmPeak;
                fov -= env * 2.2F * spasmPeak;
            } else {
                float env = clamp01(smoothstep(0.0F, 0.20F, progress)
                        * (float) Math.pow(1.0F - progress, 1.6D) * 1.35F);
                pitch += env * 1.85F * spasmPeak;
                roll += spasmSide * env * 1.05F * spasmPeak;
                fov -= env * 1.9F * spasmPeak;
            }
        }

        // Mild tunnel-like FOV tightening & cardiac pulse when severely contaminated.
        float tunnel = smoothstep(0.35F, 1.0F, sickness);
        if (tunnel > 0.0005F) {
            float phase = lerp(heartPhasePrev, heartPhaseCurr, fraction);
            float cycle = phase - (float) Math.floor(phase);
            float lub = (float) Math.exp(-Math.pow((cycle - 0.10F) / 0.055F, 2.0D));
            float dub = 0.60F * (float) Math.exp(-Math.pow((cycle - 0.25F) / 0.065F, 2.0D));
            float beat = Math.max(lub, dub);
            fov -= tunnel * (2.5F + 0.55F * beat);
        }

        return new Offsets(
                clamp(pitch, -3.2F, 4.2F),
                clamp(yaw, -1.5F, 1.5F),
                clamp(roll, -2.8F, 2.8F),
                clamp(fov, -5.5F, 0.5F));
    }

    private static float computeSickness(float dBio, float dTherm, float dRad, float dPsi, float tox) {
        float maxDose = Math.max(Math.max(dBio, dTherm), Math.max(dRad, dPsi));
        float secondary = (dBio + dTherm + dRad + dPsi) - maxDose;
        float combined = clamp01(maxDose + secondary * 0.28F);
        float infectionSickness;
        if (combined <= 0.20F) {
            infectionSickness = (combined / 0.20F) * 0.12F;
        } else if (combined <= 0.40F) {
            infectionSickness = 0.12F + ((combined - 0.20F) / 0.20F) * 0.24F;
        } else if (combined <= 0.65F) {
            infectionSickness = 0.36F + ((combined - 0.40F) / 0.25F) * 0.34F;
        } else {
            infectionSickness = 0.70F + ((combined - 0.65F) / 0.35F) * 0.30F;
        }
        float toxSickness = clamp01(tox) * 0.78F;
        return clamp01(1.0F - (1.0F - infectionSickness) * (1.0F - toxSickness));
    }

    private static float toxicityDistress(int toxicity) {
        int clamped = ToxicityRules.clamp(toxicity);
        if (clamped < ToxicityRules.DAMAGE_THRESHOLD) return 0.0F;
        return (clamped - ToxicityRules.DAMAGE_THRESHOLD)
                / (float) (ToxicityRules.MAX_VALUE - ToxicityRules.DAMAGE_THRESHOLD);
    }

    private static float norm(int value, int max) {
        return Math.max(0, Math.min(max, value)) / (float) max;
    }

    private static float approach(float value, float target) {
        float step = target > value ? 1.0F / 24.0F : 1.0F / 14.0F;
        float diff = target - value;
        return value + Math.copySign(Math.min(Math.abs(diff), step), diff);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float value) {
        return clamp(value, 0.0F, 1.0F);
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3.0F - 2.0F * t);
    }
}
