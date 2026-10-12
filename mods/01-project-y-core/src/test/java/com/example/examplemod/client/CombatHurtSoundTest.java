package com.example.examplemod.client;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

/** Regression for the unresolved player fall/hurt sound in Forge PlaySoundEvent. No game is started. */
public final class CombatHurtSoundTest {
    public static void main(String[] args) {
        for (String event : new String[] {"entity.player.hurt", "entity.player.hurt_drown",
                "entity.player.hurt_on_fire", "entity.player.hurt_freeze", "entity.player.small_fall",
                "entity.player.big_fall", "entity.generic.hurt"}) {
            SimpleSoundInstance sound = sound("minecraft", event, SoundSource.PLAYERS, false, -5341, 76.5, 2593);
            require(sound.getSound() == null, "fixture must be unresolved like PlaySoundEvent");
            require(CombatHurtSound.isLocalPlayerHurt(sound, -5341, 76.5, 2593), "local unresolved " + event);
            require(!CombatHurtSound.isLocalPlayerHurt(sound, -5340, 76.5, 2593), "other player's hurt stays audible");
            require(sound.getSound() == null, "matching must not resolve or consume the sound");
        }
        require(CombatHurtSound.isLocalPlayerHurt(sound("minecraft", "entity.player.big_fall",
                SoundSource.PLAYERS, true, 0, 0, 0), -5341, 76.5, 2593), "relative local sound after knockback");
        require(!CombatHurtSound.isLocalPlayerHurt(sound("examplemod", "combat_mutant_hit",
                SoundSource.PLAYERS, true, 0, 0, 0), 0, 0, 0), "replacement mutant hit is not suppressed");
        require(!CombatHurtSound.isLocalPlayerHurt(sound("minecraft", "block.stone.step",
                SoundSource.PLAYERS, false, 0, 0, 0), 0, 0, 0), "landing/footstep sound stays audible");
        require(!CombatHurtSound.isLocalPlayerHurt(sound("minecraft", "entity.player.hurt",
                SoundSource.HOSTILE, false, 0, 0, 0), 0, 0, 0), "different sound category is ignored");
        require(!CombatHurtSound.isLocalPlayerHurt(null, 0, 0, 0), "sound cancelled by another listener");
        System.out.println("Combat hurt audio: unresolved fall/hurt, nearby player isolation, relative audio and replacement passthrough passed (no game started).");
    }

    private static SimpleSoundInstance sound(String namespace, String path, SoundSource source,
                                             boolean relative, double x, double y, double z) {
        return new SimpleSoundInstance(new ResourceLocation(namespace, path), source, 1, 1,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.LINEAR, x, y, z, relative);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
