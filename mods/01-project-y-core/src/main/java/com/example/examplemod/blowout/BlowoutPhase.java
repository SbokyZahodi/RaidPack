package com.example.examplemod.blowout;

import java.util.Locale;

/**
 * Global blowout (emission) lifecycle shared by the server director
 * ({@code 04-project-y-zone}) and the Core client presentation.
 *
 * <p>This enum is the cross-module contract: the zone module owns the
 * simulation, Core only mirrors the phase id through
 * {@code SyncBlowoutPacket}. Keep ids stable; they travel over the network
 * and into saved data.</p>
 */
public enum BlowoutPhase {
    IDLE,
    /** Legacy saved phase; the server immediately advances it to WARNING. Keep its id stable. */
    PRESSURE,
    WARNING,
    STRIKE,
    FADING;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static BlowoutPhase fromId(String id) {
        if (id == null) {
            return IDLE;
        }
        for (BlowoutPhase phase : values()) {
            if (phase.id().equals(id.toLowerCase(Locale.ROOT))) {
                return phase;
            }
        }
        return IDLE;
    }

    /** True while the event is visible to players (siren, overlay, danger). */
    public boolean active() {
        return this == WARNING || this == STRIKE || this == FADING;
    }
}
