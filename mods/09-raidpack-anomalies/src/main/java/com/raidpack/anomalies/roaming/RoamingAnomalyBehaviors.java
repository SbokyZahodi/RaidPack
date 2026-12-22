package com.raidpack.anomalies.roaming;

import java.util.EnumMap;
import java.util.Map;

/**
 * Registry mapping each {@link RoamingAnomalyType} to its dedicated server-side behavior.
 */
public final class RoamingAnomalyBehaviors {
    private static final Map<RoamingAnomalyType, RoamingAnomalyBehavior> REGISTRY =
            new EnumMap<>(RoamingAnomalyType.class);

    static {
        register(new KatunBehavior());
        register(new BallLightningBehavior());
        register(new MoleBehavior());
        register(new VortexBehavior());
    }

    private RoamingAnomalyBehaviors() {
    }

    private static void register(RoamingAnomalyBehavior behavior) {
        REGISTRY.put(behavior.type(), behavior);
    }

    public static RoamingAnomalyBehavior get(RoamingAnomalyType type) {
        return REGISTRY.get(type);
    }
}
