package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.hudshader.HudShaderSystem;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.ToxicityRules;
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
        int toxicity = ToxicityRules.clamp(snapshot.toxicity());
        int infectionInterval = levels.symptomIntervalTicks();
        int toxicityInterval = ToxicityRules.symptomIntervalTicks(toxicity);
        int interval = minPositive(infectionInterval, toxicityInterval);
        if (interval == 0) {
            reset(minecraft);
            return;
        }
        // A rising dose shortens the wait; no chorus when several channels are active.
        if (remainingTicks == 0) remainingTicks = 20 + player.getRandom().nextInt(21);
        if (interval < lastInterval) remainingTicks = Math.min(remainingTicks, interval);
        lastInterval = interval;
        if (--remainingTicks > 0) return;
        int coughSide = Math.max(levels.bio(), levels.radiation());
        int groanSide = Math.max(Math.max(levels.thermal(), levels.psi()), toxicity);
        boolean cough;
        if (coughSide >= InfectionLevels.DAMAGE_THRESHOLD) {
            cough = coughSide >= groanSide
                    ? player.getRandom().nextFloat() < 0.72F
                    : player.getRandom().nextFloat() < 0.30F;
        } else {
            // High drug toxicity mostly causes heavy strained breathing/groans, occasionally a dry cough.
            cough = toxicity >= 700 && player.getRandom().nextFloat() < 0.25F;
        }
        float severity = Math.max(levels.symptomSeverity(), toxicity) / (float) InfectionLevels.MAX_VALUE;
        var sound = cough ? ExampleMod.INFECTION_COUGH.get() : ExampleMod.INFECTION_GROAN.get();
        float volume = cough ? (0.18F + severity * 0.16F) : (0.22F + severity * 0.18F);
        voice = new SimpleSoundInstance(sound.getLocation(), SoundSource.PLAYERS, volume,
                0.96F + player.getRandom().nextFloat() * 0.08F, player.getRandom(),
                false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true);
        minecraft.getSoundManager().play(voice);
        ContaminationCameraClient.triggerSymptom(cough, severity);
        HudShaderSystem.triggerContaminationSymptom(cough, severity);
        remainingTicks = interval + player.getRandom().nextInt(interval / 2 + 1);
    }

    private static int minPositive(int a, int b) {
        if (a <= 0) return b;
        if (b <= 0) return a;
        return Math.min(a, b);
    }

    private static void reset(Minecraft minecraft) {
        if (voice != null) minecraft.getSoundManager().stop(voice);
        voice = null;
        remainingTicks = 0;
        lastInterval = 0;
    }
}
