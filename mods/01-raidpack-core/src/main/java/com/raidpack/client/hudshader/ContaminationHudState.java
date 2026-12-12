package com.raidpack.client.hudshader;

import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.ToxicityRules;

/**
 * Smooth presentation of authoritative contamination levels, separating
 * immediate field contact from internal bodily dose, heartbeat, toxicity
 * distress and cough/groan symptom spasms. Never changes gameplay.
 */
final class ContaminationHudState {
    static final int BIO = 0;
    static final int THERMAL = 1;
    static final int RADIATION = 2;
    static final int PSI = 3;
    private static final int CHANNELS = 4;

    private final float[] previous = new float[CHANNELS];
    private final float[] current = new float[CHANNELS];
    private final float[] dosePrevious = new float[CHANNELS];
    private final float[] doseCurrent = new float[CHANNELS];
    private float toxicityPrevious;
    private float toxicityCurrent;
    private float heartPhasePrevious;
    private float heartPhaseCurrent;
    private float spasmPrevious;
    private float spasmCurrent;
    private int spasmAgeTicks = -1;
    private int spasmDurationTicks;
    private boolean spasmCough;
    private float spasmPeak;
    private long ticks;
    // Contact must be readable even when a field has not accumulated any persistent dose.
    private static final float CONTACT_INTENSITY = 0.65F;

    void tick(int bio, int thermal, int radiation) {
        tick(bio, thermal, radiation, 0, 0, false, false, false, false);
    }

    void tick(int bio, int thermal, int radiation, boolean bioContact, boolean thermalContact,
              boolean radiationContact) {
        tick(bio, thermal, radiation, 0, 0, bioContact, thermalContact, radiationContact, false);
    }

    void tick(int bio, int thermal, int radiation, int psi, int toxicity,
              boolean bioContact, boolean thermalContact, boolean radiationContact, boolean psiContact) {
        ticks++;
        updateChannel(BIO, bio, bioContact);
        updateChannel(THERMAL, thermal, thermalContact);
        updateChannel(RADIATION, radiation, radiationContact);
        updateChannel(PSI, psi, psiContact);
        updateToxicity(toxicity);
        updateHeartbeat();
        updateSpasm();
    }

    void triggerSpasm(boolean cough, float severity) {
        float clamped = clamp01(severity);
        spasmCough = cough;
        spasmDurationTicks = cough ? 18 : 24;
        spasmPeak = 0.42F + 0.58F * clamped;
        spasmAgeTicks = 0;
    }

    private void updateChannel(int channel, int level, boolean contact) {
        previous[channel] = current[channel];
        dosePrevious[channel] = doseCurrent[channel];
        float doseTarget = Math.max(0, Math.min(InfectionLevels.MAX_VALUE, level))
                / (float) InfectionLevels.MAX_VALUE;
        float totalTarget = contact ? Math.max(doseTarget, CONTACT_INTENSITY) : doseTarget;
        current[channel] = approach(current[channel], totalTarget);
        doseCurrent[channel] = approach(doseCurrent[channel], doseTarget);
    }

    private void updateToxicity(int toxicity) {
        toxicityPrevious = toxicityCurrent;
        int clamped = ToxicityRules.clamp(toxicity);
        float target = 0.0F;
        if (clamped >= ToxicityRules.DAMAGE_THRESHOLD) {
            target = (clamped - ToxicityRules.DAMAGE_THRESHOLD)
                    / (float) (ToxicityRules.MAX_VALUE - ToxicityRules.DAMAGE_THRESHOLD);
        } else if (clamped >= ToxicityRules.HEALING_PENALTY_THRESHOLD) {
            target = 0.14F * (clamped - ToxicityRules.HEALING_PENALTY_THRESHOLD)
                    / (float) (ToxicityRules.DAMAGE_THRESHOLD - ToxicityRules.HEALING_PENALTY_THRESHOLD);
        }
        toxicityCurrent = approach(toxicityCurrent, target);
    }

    private void updateHeartbeat() {
        heartPhasePrevious = heartPhaseCurrent;
        float sickness = computeSickness(doseCurrent[BIO], doseCurrent[THERMAL],
                doseCurrent[RADIATION], doseCurrent[PSI], toxicityCurrent);
        // Resting 62 BPM rises smoothly to 138 BPM at critical contamination.
        float bpm = 62.0F + 76.0F * sickness;
        heartPhaseCurrent += (bpm / 60.0F) / 20.0F;
        if (heartPhasePrevious > 1024.0F && heartPhaseCurrent > 1024.0F) {
            heartPhasePrevious -= 1024.0F;
            heartPhaseCurrent -= 1024.0F;
        }
    }

    private void updateSpasm() {
        spasmPrevious = spasmCurrent;
        if (spasmAgeTicks < 0) {
            spasmCurrent = 0.0F;
            return;
        }
        spasmAgeTicks++;
        if (spasmAgeTicks >= spasmDurationTicks) {
            spasmAgeTicks = -1;
            spasmCurrent = 0.0F;
            return;
        }
        float progress = spasmAgeTicks / (float) spasmDurationTicks;
        spasmCurrent = spasmEnvelope(progress, spasmCough) * spasmPeak;
    }

    private static float spasmEnvelope(float progress, boolean cough) {
        if (progress <= 0.0F || progress >= 1.0F) return 0.0F;
        if (cough) {
            // Crisp primary cough heave + quick secondary catch, then recovery.
            float first = (float) Math.exp(-Math.pow((progress - 0.14F) / 0.10F, 2.0D));
            float second = 0.62F * (float) Math.exp(-Math.pow((progress - 0.42F) / 0.13F, 2.0D));
            float fade = 1.0F - smoothstep(0.55F, 1.0F, progress);
            return clamp01(Math.max(first, second) * fade);
        }
        // Heavy groan: fast rise, lingering weary blur and tunnel dip.
        float attack = smoothstep(0.0F, 0.18F, progress);
        float decay = (float) Math.pow(1.0F - progress, 1.65D);
        return clamp01(attack * decay * 1.35F);
    }

    private static float approach(float value, float target) {
        // At most one second for a full rise; treatment clears the visual within 0.6 seconds.
        float step = target > value ? 1.0F / 20.0F : 1.0F / 12.0F;
        float difference = target - value;
        return value + Math.copySign(Math.min(Math.abs(difference), step), difference);
    }

    float intensity(int channel, float partialTick) {
        float fraction = clamp01(partialTick);
        return previous[channel] + (current[channel] - previous[channel]) * fraction;
    }

    float dose(int channel, float partialTick) {
        float fraction = clamp01(partialTick);
        return dosePrevious[channel] + (doseCurrent[channel] - dosePrevious[channel]) * fraction;
    }

    float toxicity(float partialTick) {
        float fraction = clamp01(partialTick);
        return toxicityPrevious + (toxicityCurrent - toxicityPrevious) * fraction;
    }

    float sickness(float partialTick) {
        return sickness(partialTick, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    float sickness(float partialTick, float bioScale, float thermalScale, float radScale, float psiScale) {
        float dBio = clamp01(dose(BIO, partialTick) * Math.min(1.0F, Math.max(0.0F, bioScale)));
        float dTherm = clamp01(dose(THERMAL, partialTick) * Math.min(1.0F, Math.max(0.0F, thermalScale)));
        float dRad = clamp01(dose(RADIATION, partialTick) * Math.min(1.0F, Math.max(0.0F, radScale)));
        float dPsi = clamp01(dose(PSI, partialTick) * Math.min(1.0F, Math.max(0.0F, psiScale)));
        return computeSickness(dBio, dTherm, dRad, dPsi, toxicity(partialTick));
    }

    /** Physiological distress curve (0..1) driven purely by internal bodily load. */
    static float computeSickness(float bioDose, float thermalDose, float radDose, float psiDose, float toxicity) {
        float maxDose = Math.max(Math.max(bioDose, thermalDose), Math.max(radDose, psiDose));
        float secondary = (bioDose + thermalDose + radDose + psiDose) - maxDose;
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
        float toxSickness = clamp01(toxicity) * 0.78F;
        return clamp01(1.0F - (1.0F - infectionSickness) * (1.0F - toxSickness));
    }

    /** Lub-dub cardiac pulse in [0, 1], gated to active physiological distress. */
    float heartbeatPulse(float partialTick, float sickness) {
        if (sickness <= 0.10F) return 0.0F;
        float fraction = clamp01(partialTick);
        float phase = heartPhasePrevious + (heartPhaseCurrent - heartPhasePrevious) * fraction;
        float cycle = phase - (float) Math.floor(phase);
        float lub = (float) Math.exp(-Math.pow((cycle - 0.10F) / 0.052F, 2.0D));
        float dub = 0.62F * (float) Math.exp(-Math.pow((cycle - 0.25F) / 0.062F, 2.0D));
        float gate = smoothstep(0.10F, 0.42F, sickness);
        return clamp01(Math.max(lub, dub) * gate);
    }

    float spasm(float partialTick) {
        float fraction = clamp01(partialTick);
        return spasmPrevious + (spasmCurrent - spasmPrevious) * fraction;
    }

    float time(float partialTick) {
        return (ticks + clamp01(partialTick)) / 20.0F;
    }

    void reset() {
        for (int i = 0; i < CHANNELS; i++) {
            previous[i] = current[i] = 0.0F;
            dosePrevious[i] = doseCurrent[i] = 0.0F;
        }
        toxicityPrevious = toxicityCurrent = 0.0F;
        heartPhasePrevious = heartPhaseCurrent = 0.0F;
        spasmPrevious = spasmCurrent = 0.0F;
        spasmAgeTicks = -1;
        spasmDurationTicks = 0;
        spasmCough = false;
        spasmPeak = 0.0F;
        ticks = 0;
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3.0F - 2.0F * t);
    }
}
