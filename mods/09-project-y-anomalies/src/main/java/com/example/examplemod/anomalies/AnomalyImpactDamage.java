package com.example.examplemod.anomalies;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;

/** A direct discharge uses the vanilla magic damage rules, with its source kept distinct. */
public final class AnomalyImpactDamage extends DamageSource {
    public AnomalyImpactDamage(Level level) {
        super(level.damageSources().magic().typeHolder());
    }
}
