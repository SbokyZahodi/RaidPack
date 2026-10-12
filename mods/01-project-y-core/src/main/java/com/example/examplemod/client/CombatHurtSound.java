package com.example.examplemod.client;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** Hurt-audio matching for PlaySoundEvent, which runs before SoundInstance.resolve. */
final class CombatHurtSound {
    // Vanilla player hurt/fall events use unit volume. Our fallback is slightly quieter;
    // the PLAYERS volume slider still applies when the replacement is played.
    static final float FALLBACK_VOLUME = .7F;

    private CombatHurtSound() {}

    static boolean isLocalPlayerHurt(SoundInstance sound, double playerX, double playerY, double playerZ) {
        if (sound == null || !"minecraft".equals(sound.getLocation().getNamespace())
                || sound.getSource() != SoundSource.PLAYERS) return false;
        String path = sound.getLocation().getPath();
        if (!("entity.player.hurt".equals(path)
                || "entity.player.hurt_drown".equals(path)
                || "entity.player.hurt_on_fire".equals(path)
                || "entity.player.hurt_freeze".equals(path)
                || "entity.player.small_fall".equals(path)
                || "entity.player.big_fall".equals(path)
                || "entity.generic.hurt".equals(path))) return false;
        if (sound.isRelative()) return true;
        double dx = sound.getX() - playerX, dy = sound.getY() - playerY, dz = sound.getZ() - playerZ;
        // Only raw instance properties are safe here: getVolume/getPitch require a resolved sound.
        return dx * dx + dy * dy + dz * dz <= .0625D;
    }
}
