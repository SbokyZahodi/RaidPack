package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.infection.InfectionLevels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Local detector pulse and psi voices follow the server's contamination snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ContaminationSoundClient {
    private static LocalPlayer owner;
    private static ClientLevel level;
    private static int bioWait;
    private static PsiBed psiBed;
    private static int psiStartGrace;

    private ContaminationSoundClient() { }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != owner || mc.level != level) {
            reset(mc);
            owner = mc.player;
            level = mc.level;
        }
        LocalPlayer player = mc.player;
        if (player == null || level == null || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            reset(mc);
            return;
        }
        if (mc.isPaused()) return;

        RaidHudClient.Snapshot snapshot = RaidHudClient.snapshot();
        int bio = Mth.clamp(snapshot.bio(), 0, InfectionLevels.MAX_VALUE);
        float bioProximity = ContaminationProximity.forLevel(level).bio();
        int bioInterval = ContaminationSoundProfile.bioIntervalTicks(bio, bioProximity);
        if (bioInterval == 0) {
            // Let any remaining interval decay naturally so walking along the warning border cannot spam beeps.
            if (bioWait > 0) bioWait--;
        } else {
            if (bioWait > bioInterval) {
                bioWait = bioInterval;
            }
            if (--bioWait <= 0) {
                float pitch = ContaminationSoundProfile.bioPitch(bio, bioProximity);
                float volume = ContaminationSoundProfile.bioVolume(bio, bioProximity);
                player.playNotifySound(ExampleMod.CONTAMINATION_BIO.get(), SoundSource.AMBIENT,
                        volume, pitch);
                // 2019 detector used 18 to 10 ticks as biological exposure rose; early approach warns slower.
                bioWait = bioInterval;
            }
        }

        int psi = Mth.clamp(snapshot.psi(), 0, InfectionLevels.MAX_VALUE);
        // Blowout strike/precursor already layers the same psi voices; avoid doubling.
        BlowoutPhase blowoutPhase = BlowoutClient.snapshot().phase();
        boolean psiAudible = psi > 0
                && blowoutPhase != BlowoutPhase.PRESSURE
                && blowoutPhase != BlowoutPhase.STRIKE;
        if (psiBed != null && psiBed.finished) psiBed = null;
        if (psiBed != null && psiStartGrace > 0) psiStartGrace--;
        if (psiBed != null && psiStartGrace == 0 && !mc.getSoundManager().isActive(psiBed)) {
            // A sound-resource reload or a disabled sound category may discard it.
            psiBed = null;
        }
        if (psiAudible && psiBed == null) {
            psiBed = new PsiBed();
            mc.getSoundManager().play(psiBed);
            psiStartGrace = 20;
        }
        if (psiBed != null) {
            psiBed.target = psiAudible ? ContaminationSoundProfile.psiVolume(psi) : 0.0F;
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset(Minecraft.getInstance());
        ContaminationProximity.reset();
        owner = null;
        level = null;
    }

    private static void reset(Minecraft mc) {
        if (psiBed != null) mc.getSoundManager().stop(psiBed);
        psiBed = null;
        psiStartGrace = 0;
        bioWait = 0;
    }

    private static final class PsiBed extends AbstractTickableSoundInstance {
        private static final float FADE_IN_RATE = 0.035F;
        private static final float FADE_OUT_RATE = 0.06F;
        private float target;
        private boolean finished;

        private PsiBed() {
            super(ExampleMod.CONTAMINATION_PSI.get(), SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            looping = true;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.0F;
        }

        @Override
        public void tick() {
            float rate = target > volume ? FADE_IN_RATE : FADE_OUT_RATE;
            volume = Mth.lerp(rate, volume, target);
            if (target == 0.0F && volume < 0.002F) {
                finished = true;
                stop();
            }
        }

        @Override
        public boolean canStartSilent() { return true; }
    }
}
