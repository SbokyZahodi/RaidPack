package com.raidpack.anomalies;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;

/** A direct discharge uses the vanilla magic damage rules, with its source kept distinct. */
public final class AnomalyImpactDamage extends DamageSource {
    private final AnomalyType anomalyType;

    public AnomalyImpactDamage(Level level) {
        this(level, null);
    }

    public AnomalyImpactDamage(Level level, AnomalyType anomalyType) {
        super(level.damageSources().magic().typeHolder());
        this.anomalyType = anomalyType;
    }

    public AnomalyType anomalyType() {
        return anomalyType;
    }
}
