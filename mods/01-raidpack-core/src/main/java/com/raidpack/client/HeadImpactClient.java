package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.combat.HeadImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Head-impact tinnitus and camera sway; double vision is drawn by the HUD shader pipeline. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HeadImpactClient {
    private static final HeadImpact IMPACT = new HeadImpact();
    private static LocalPlayer owner;
    private static RingingSound ringing;
    private HeadImpactClient() {}
    public static float strength(float partialTick) { return IMPACT.amount(partialTick); }
    public static float age(float partialTick) { return IMPACT.age(partialTick); }
    public static void addHit(float trauma) {
        IMPACT.hit(trauma);
        if (ringing == null || ringing.isStopped()) {
            ringing = new RingingSound();
            Minecraft.getInstance().getSoundManager().play(ringing);
        }
    }
    public static void reset() {
        IMPACT.reset();
        if (ringing != null) Minecraft.getInstance().getSoundManager().stop(ringing);
        ringing = null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != owner) {
            reset();
            owner = mc.player;
        }
        if (mc.player == null || mc.level == null
                || (!mc.player.isAlive() && !PlayerDeathClient.preserveScreenEffects(mc.player))) {
            reset();
            return;
        }
        if (!mc.isPaused()) IMPACT.tick();
    }

    @SubscribeEvent
    public static void camera(ViewportEvent.ComputeCameraAngles event) {
        if (PlayerDeathClient.isDying()) return;
        float strength = IMPACT.amount((float) event.getPartialTick());
        float age = IMPACT.age((float) event.getPartialTick());
        float settle = (float) Math.sin(age * 0.22F) * strength;
        event.setRoll(event.getRoll() + settle * 0.9F);
        event.setPitch(event.getPitch() + settle * 0.35F);
    }

    private static final class RingingSound extends AbstractTickableSoundInstance {
        RingingSound() {
            super(ExampleMod.COMBAT_EAR_RING.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = Attenuation.NONE;
            volume = 0.22F * IMPACT.amount(0);
        }
        @Override public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || !mc.player.isAlive() || IMPACT.amount(1) <= 0.005F) {
                stop();
                return;
            }
            volume = 0.22F * IMPACT.amount(1);
        }
    }
}
