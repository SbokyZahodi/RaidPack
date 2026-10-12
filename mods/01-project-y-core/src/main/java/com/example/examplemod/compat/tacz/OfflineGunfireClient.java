package com.example.examplemod.compat.tacz;

import com.example.examplemod.network.OfflineGunfirePacket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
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
        if (distance >= 384) return;
        ResourceLocation id = ResourceLocation.tryParse(packet.gun());
        if (id == null) return;
        var stack = GunItemBuilder.create().setId(id).build();
        if (stack == null || stack.isEmpty()) return;
        TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
            ResourceLocation sound = display.getSounds(SoundManager.SHOOT_3P_SOUND);
            if (sound == null) sound = display.getSounds(SoundManager.SHOOT_SOUND);
            if (sound == null) return;
            RandomSource random = RandomSource.create(packet.seed());
            float volume = (float) (.85 * (1 - distance / 384));
            mc.getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.HOSTILE, volume,
                    .92F + random.nextFloat() * .12F, random, false, 0,
                    SoundInstance.Attenuation.NONE, packet.x(), packet.y(), packet.z(), false));
        });
    }
}
