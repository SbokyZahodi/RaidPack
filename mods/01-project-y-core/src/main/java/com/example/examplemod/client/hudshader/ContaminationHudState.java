package com.example.examplemod.client.hudshader;

import com.example.examplemod.infection.InfectionLevels;

/** Smooth presentation of authoritative levels; never predicts exposure or changes gameplay. */
final class ContaminationHudState {
    static final int BIO = 0;
    static final int THERMAL = 1;
    static final int RADIATION = 2;
    private final float[] previous = new float[3];
    private final float[] current = new float[3];
    private long ticks;
    // Contact must be readable even when a field has not accumulated any persistent dose.
    private static final float CONTACT_INTENSITY = 0.65F;

    void tick(int bio, int thermal, int radiation) {
        tick(bio, thermal, radiation, false, false, false);
    }

    void tick(int bio, int thermal, int radiation, boolean bioContact, boolean thermalContact,
              boolean radiationContact) {
        ticks++;
        update(BIO, bio, bioContact);
        update(THERMAL, thermal, thermalContact);
        update(RADIATION, radiation, radiationContact);
    }

    private void update(int channel, int level, boolean contact) {
        previous[channel] = current[channel];
        float target = Math.max(0, Math.min(InfectionLevels.MAX_VALUE, level))
                / (float) InfectionLevels.MAX_VALUE;
        if (contact) target = Math.max(target, CONTACT_INTENSITY);
        // At most one second for a full rise; treatment clears the visual within 0.6 seconds.
        float step = target > current[channel] ? 1.0F / 20.0F : 1.0F / 12.0F;
        float difference = target - current[channel];
        current[channel] += Math.copySign(Math.min(Math.abs(difference), step), difference);
    }

    float intensity(int channel, float partialTick) {
        float fraction = Math.max(0.0F, Math.min(1.0F, partialTick));
        return previous[channel] + (current[channel] - previous[channel]) * fraction;
    }

    float time(float partialTick) {
        return (ticks + Math.max(0.0F, Math.min(1.0F, partialTick))) / 20.0F;
    }

    void reset() {
        for (int i = 0; i < current.length; i++) previous[i] = current[i] = 0.0F;
        ticks = 0;
    }
}
