package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * Client reaction to an anomaly field event: the WINDUP warning plays the
 * ambient sound pitched up with a small flash, the DISCHARGE plays the hit
 * sound with the full active-state visual.
 */
public final class AnomalyTriggerClient {

    private AnomalyTriggerClient() {
    }

    public static void onTrigger(String typeId, double x, double y, double z, boolean windup) {
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        SoundEvent sound = windup ? ambientSound(type) : hitSound(type);
        if (sound != null) {
            float volume = windup ? 0.7F : 1.1F;
            float pitch = windup ? 1.35F : 0.95F + minecraft.level.random.nextFloat() * 0.1F;
            minecraft.level.playLocalSound(x, y, z, sound, SoundSource.AMBIENT, volume, pitch, false);
        }
        int ttl = windup ? Math.max(2, type.windupTicks()) : 20;
        AnomalyClientStore.addTrigger(type, x, y, z, minecraft.level.getGameTime(), ttl, windup);
        // Discharge feedback: fullscreen flash + trauma shake scaled by distance.
        if (!windup && minecraft.player != null) {
            double distanceSqr = minecraft.player.distanceToSqr(x, y, z);
            if (type == AnomalyType.LIGHTER) {
                if (distanceSqr < 12.0D * 12.0D) {
                    AnomalyOverlayRenderer.flashHit(type);
                    double distance = Math.sqrt(distanceSqr);
                    float closeness = (float) (1.0D - distance / 12.0D);
                    AnomalyShakeClient.addTrauma(0.2F + 0.45F * closeness);
                } else if (distanceSqr < 24.0D * 24.0D) {
                    AnomalyShakeClient.addTrauma(0.15F);
                }
            } else if (type == AnomalyType.ELECTRA) {
                if (distanceSqr < 12.0D * 12.0D) {
                    AnomalyOverlayRenderer.flashHit(type);
                    double distance = Math.sqrt(distanceSqr);
                    float closeness = (float) (1.0D - distance / 12.0D);
                    AnomalyShakeClient.addTrauma(0.25F + 0.55F * closeness);
                } else if (distanceSqr < 24.0D * 24.0D) {
                    AnomalyShakeClient.addTrauma(0.18F);
                }
            } else if (type == AnomalyType.CAROUSEL && distanceSqr < 10.0D * 10.0D) {
                AnomalyOverlayRenderer.flashHit(type);
                double distance = Math.sqrt(distanceSqr);
                float closeness = (float) (1.0D - distance / 10.0D);
                AnomalyShakeClient.addTrauma(0.15F + 0.3F * closeness);
            } else if (type == AnomalyType.KISSEL && distanceSqr < 10.0D * 10.0D) {
                AnomalyOverlayRenderer.flashHit(type);
                double distance = Math.sqrt(distanceSqr);
                float closeness = (float) (1.0D - distance / 10.0D);
                AnomalyShakeClient.addTrauma(0.12F + 0.25F * closeness);
            }
        }
    }

    private static SoundEvent ambientSound(AnomalyType type) {
        return com.example.examplemod.anomalies.AnomalySounds.get(type.ambientSoundId());
    }

    private static SoundEvent hitSound(AnomalyType type) {
        return com.example.examplemod.anomalies.AnomalySounds.get(type.hitSoundId());
    }
}
