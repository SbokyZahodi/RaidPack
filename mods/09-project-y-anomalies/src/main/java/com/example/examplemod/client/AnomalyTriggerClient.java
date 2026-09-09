package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * Client reaction to an anomaly discharge: plays the hit sound at the
 * affected position and queues the transient active-state visual.
 */
public final class AnomalyTriggerClient {

    private AnomalyTriggerClient() {
    }

    public static void onTrigger(String typeId, double x, double y, double z) {
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        SoundEvent hitSound = hitSound(type);
        if (hitSound != null) {
            minecraft.level.playLocalSound(x, y, z, hitSound, SoundSource.AMBIENT, 1.0F, 1.0F, false);
        }
        AnomalyClientStore.addTrigger(type, x, y, z, minecraft.level.getGameTime(), 15);
    }

    private static SoundEvent hitSound(AnomalyType type) {
        return com.example.examplemod.anomalies.AnomalySounds.get(type.hitSoundId());
    }
}
