package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPresentation;
import net.minecraft.world.level.Level;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Blowout trauma camera shake.
 *
 * <p>The world light and sky are graded by {@link BlowoutSkyHandler} before the HUD.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutOverlay {
    private static float trauma;
    private static float previous;
    private static float pulse;
    private static float previousPulse;

    public static void impulse(float strength) {
        pulse = Math.max(pulse, Mth.clamp(strength, 0.0F, 1.0F));
    }

    public static float pulse(double partialTick) {
        return (float) Mth.lerp(partialTick, previousPulse, pulse);
    }

    private BlowoutOverlay() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.isPaused()) return;
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            previous = trauma = previousPulse = pulse = 0.0F;
            return;
        }
        previousPulse = pulse;
        pulse *= snapshot.active() ? 0.84F : 0.60F;
        if (!snapshot.active()) {
            previous = trauma;
            trauma = Math.max(0.0F, trauma - 0.05F);
            return;
        }
        float target = BlowoutPresentation.trauma(snapshot.phase(), snapshot.progress(), snapshot.sheltered());
        previous = trauma;
        if (trauma < target) {
            trauma = Math.min(target, trauma + 0.015F);
        } else {
            trauma = Math.max(target, trauma - 0.05F);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float amount = (float) Mth.lerp(event.getPartialTick(), previous, trauma);
        if (amount + pulse(event.getPartialTick()) <= 0.001F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float shudder = amount * amount + pulse(event.getPartialTick()) * 0.12F;
        double time = mc.level.getGameTime() + event.getPartialTick();
        event.setPitch(event.getPitch() + shudder * 6.0F * (float) Math.sin(time * 1.13D));
        event.setYaw(event.getYaw() + shudder * 5.0F * (float) Math.cos(time * 0.87D));
        event.setRoll(event.getRoll() + shudder * 7.0F * (float) Math.sin(time * 1.37D + 0.7D));
    }
}
