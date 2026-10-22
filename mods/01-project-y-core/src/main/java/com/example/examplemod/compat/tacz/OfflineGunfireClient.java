package com.example.examplemod.compat.tacz;

import com.example.examplemod.network.OfflineGunfirePacket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.init.ModSounds;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Positional distant gunfire; explicit attenuation allows reports beyond materialization range. */
public final class OfflineGunfireClient {
    private OfflineGunfireClient() {}
    public static void play(OfflineGunfirePacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().location().toString().equals(packet.dimension())
                || !Double.isFinite(packet.x()) || !Double.isFinite(packet.y()) || !Double.isFinite(packet.z())) return;
        double distance = mc.player.position().distanceTo(new Vec3(packet.x(), packet.y(), packet.z()));
        float volume = GunfireAcoustics.volume(distance);
        if (volume <= 0) return;
        ResourceLocation id = ResourceLocation.tryParse(packet.gun());
        if (id == null) return;
        var stack = GunItemBuilder.create().setId(id).build();
        if (stack == null || stack.isEmpty()) return;
        TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
            // Keep the shot's attack and tail; distance gain supplies the distant perspective.
            // Switching to some packs' very dry shoot_3p sample makes a battle sound like knocks.
            ResourceLocation sound = display.getSounds(SoundManager.SHOOT_SOUND);
            if (sound == null) sound = display.getSounds(SoundManager.SHOOT_3P_SOUND);
            if (sound == null) return;
            RandomSource random = RandomSource.create(packet.seed());
            mc.getSoundManager().play(new PositionalGunSound(mc.player, sound, volume,
                    .92F + random.nextFloat() * .12F, packet.x(), packet.y(), packet.z()));
        });
    }

    /** TaCZ samples live in tacz_sounds, not the vanilla sounds.json registry. */
    private static final class PositionalGunSound extends GunSoundInstance {
        private PositionalGunSound(LocalPlayer listener, ResourceLocation sample, float gain, float pitch,
                                   double sourceX, double sourceY, double sourceZ) {
            // The constructor requires an entity. Use the listener only as an initial anchor;
            // immediately replace its coordinates and distance gain with the server report.
            super(ModSounds.GUN.get(), SoundSource.PLAYERS, gain, pitch, listener,
                    GunfireAcoustics.HEARING_DISTANCE, sample, false);
            x = sourceX;
            y = sourceY;
            z = sourceZ;
            volume = gain;
        }
    }
}
