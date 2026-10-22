package com.example.examplemod.ai.corpse;

/** Server phase marker: crossing contact emits once, even if an update skips over the marker. */
public final class SkinningContact {
    private boolean emitted;
    public boolean advance(long age) {
        if (emitted || age < SkinningMotion.CONTACT_TICK || age >= SkinningMotion.DURATION) return false;
        emitted = true;
        return true;
    }
}
