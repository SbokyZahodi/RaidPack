package com.raidpack.anomalies;

import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;

/** A direct discharge uses the vanilla magic damage rules, with its source kept distinct. */
public final class AnomalyImpactDamage extends DamageSource {
    private final AnomalyType anomalyType;
    private final RoamingAnomalyType roamingType;

    public AnomalyImpactDamage(Level level) {
        this(level, (AnomalyType) null);
    }

    public AnomalyImpactDamage(Level level, AnomalyType anomalyType) {
        super(level.damageSources().magic().typeHolder());
        this.anomalyType = anomalyType;
        this.roamingType = null;
    }

    public AnomalyImpactDamage(Level level, RoamingAnomalyType roamingType) {
        super(level.damageSources().magic().typeHolder());
        this.anomalyType = null;
        this.roamingType = roamingType;
    }

    public AnomalyType anomalyType() {
        return anomalyType;
    }

    public RoamingAnomalyType roamingType() {
        return roamingType;
    }
}
