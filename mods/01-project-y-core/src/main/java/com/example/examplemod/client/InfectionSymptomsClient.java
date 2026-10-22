package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.infection.InfectionLevels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Local bodily symptoms from the server's persistent contamination snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class InfectionSymptomsClient {
    private static LocalPlayer owner;
    private static int remainingTicks;
    private static int lastInterval;
    private static SoundInstance voice;

    private InfectionSymptomsClient() { }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player != owner) {
            reset(minecraft);
            owner = player;
        }
        if (player == null || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            reset(minecraft);
            return;
        }
        if (minecraft.isPaused()) return;
        var snapshot = RaidHudClient.snapshot();
        InfectionLevels levels = new InfectionLevels(snapshot.bio(), snapshot.thermal(),
                snapshot.radiation(), snapshot.psi());
        int interval = levels.symptomIntervalTicks();
        if (interval == 0) {
            reset(minecraft);
            return;
        }
        // A rising dose shortens the wait; no chorus when several channels are active.
        if (remainingTicks == 0) remainingTicks = 20 + player.getRandom().nextInt(21);
        if (interval < lastInterval) remainingTicks = Math.min(remainingTicks, interval);
        lastInterval = interval;
        if (--remainingTicks > 0) return;
        boolean cough = Math.max(levels.bio(), levels.radiation()) >= InfectionLevels.DAMAGE_THRESHOLD
                && (Math.max(levels.bio(), levels.radiation()) >= Math.max(levels.thermal(), levels.psi())
                ? player.getRandom().nextFloat() < 0.7F : player.getRandom().nextFloat() < 0.3F);
        float severity = levels.symptomSeverity() / (float) InfectionLevels.MAX_VALUE;
        var sound = cough ? ExampleMod.INFECTION_COUGH.get() : ExampleMod.INFECTION_GROAN.get();
        voice = new SimpleSoundInstance(sound.getLocation(), SoundSource.PLAYERS, 0.35F + severity * 0.3F,
                0.96F + player.getRandom().nextFloat() * 0.08F, player.getRandom(),
                false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true);
        minecraft.getSoundManager().play(voice);
        remainingTicks = interval + player.getRandom().nextInt(interval / 2 + 1);
    }

    private static void reset(Minecraft minecraft) {
        if (voice != null) minecraft.getSoundManager().stop(voice);
        voice = null;
        remainingTicks = 0;
        lastInterval = 0;
    }
}
