package com.raidpack.client;

import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;

/** Server packets drive visuals. Positional audio is played once, by the server. */
public final class AnomalyTriggerClient {
    private AnomalyTriggerClient() { }
    public static void onTrigger(String typeId, double x, double y, double z, boolean windup) {
        AnomalyType type = AnomalyType.fromId(typeId);
        Minecraft mc = Minecraft.getInstance();
        if (type == null || mc.level == null) return;
        int ttl = windup ? Math.max(8, type.windupTicks()) : AnomalyPresentation.profile(type).lifetime();
        AnomalyClientStore.addTrigger(type, x, y, z, mc.level.getGameTime(), ttl, windup);
        if (windup || mc.player == null) return;
        float amount = AnomalyPresentation.proximity(Math.sqrt(mc.player.distanceToSqr(x, y, z)), 1.5);
        String dimension = mc.level.dimension().location().toString();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (field.type() == type && field.dimensionId().equals(dimension)
                    && field.bounds().inflate(0.5, AnomalyGround.SEARCH + 3.0, 0.5).contains(x, y, z)
                    && AnomalyGround.touches(field, mc.level, mc.player.getBoundingBox())) {
                amount = 1;
                break;
            }
        }
        AnomalyOverlayRenderer.flashHit(type, amount);
    }
}
