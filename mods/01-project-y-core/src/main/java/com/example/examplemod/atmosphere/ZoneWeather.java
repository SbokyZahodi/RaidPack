package com.example.examplemod.atmosphere;

import java.util.Locale;

/**
 * Atmospheric weather states of the Zone, shared by the server director
 * ({@code 04-project-y-zone}) and the Core client presentation. This enum is
 * the cross-module contract, exactly like {@code BlowoutPhase}: the zone
 * module owns the simulation, Core only mirrors the state id through
 * {@code SyncZoneWeatherPacket} and defines no gameplay.
 *
 * <p>Keep ids stable; they travel over the network and into saved data.</p>
 */
public enum ZoneWeather {
    /** Long calm stretches of open sky. */
    CLEAR(0.0F, 0.0F, 0.0F, 0.0F, 0.0F),
    /** Sunless grey lid without precipitation. */
    OVERCAST(0.0F, 0.40F, 0.55F, 0.57F, 0.60F),
    /** Steady light rain. */
    DRIZZLE(0.40F, 0.45F, 0.60F, 0.63F, 0.67F),
    /** Full downpour. */
    RAIN(0.85F, 0.45F, 0.55F, 0.58F, 0.63F);

    public final float rainLevel;
    /** How strongly the grey fog palette replaces the vanilla sky colour. */
    public final float fogColorBlend;
    public final float fogColorR;
    public final float fogColorG;
    public final float fogColorB;

    ZoneWeather(float rainLevel, float fogColorBlend,
                float fogColorR, float fogColorG, float fogColorB) {
        this.rainLevel = rainLevel;
        this.fogColorBlend = fogColorBlend;
        this.fogColorR = fogColorR;
        this.fogColorG = fogColorG;
        this.fogColorB = fogColorB;
    }

    public boolean raining() {
        return rainLevel > 0.0F;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ZoneWeather fromId(String id) {
        if (id == null) {
            return CLEAR;
        }
        for (ZoneWeather state : values()) {
            if (state.id().equals(id.toLowerCase(Locale.ROOT))) {
                return state;
            }
        }
        return CLEAR;
    }
}
