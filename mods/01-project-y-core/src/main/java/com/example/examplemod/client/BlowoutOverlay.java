package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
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
 * <p>The red sky itself is painted by {@link BlowoutSkyHandler} through fog
 * color and density, so this class no longer draws any fullscreen GUI tint:
 * the centre and the edges of the screen stay clear, only the world reddens.
 * The server-driven rain still darkens the sky for free underneath.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutOverlay {
    private static float trauma;
    private static float previous;

    private BlowoutOverlay() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || mc.isPaused() || !snapshot.active()) {
            previous = trauma;
            trauma = Math.max(0.0F, trauma - 0.05F);
            return;
        }
        float target;
        if (snapshot.phase() == BlowoutPhase.STRIKE) {
            target = snapshot.sheltered() ? 0.25F : 0.85F;
        } else if (snapshot.phase() == BlowoutPhase.WARNING) {
            target = 0.12F;
        } else {
            target = 0.05F;
        }
        previous = trauma;
        if (trauma < target) {
            trauma = Math.min(target, trauma + 0.2F);
        } else {
            trauma = Math.max(target, trauma - 0.05F);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float amount = (float) Mth.lerp(event.getPartialTick(), previous, trauma);
        if (amount <= 0.001F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float shudder = amount * amount;
        double time = mc.level.getGameTime() + event.getPartialTick();
        event.setPitch(event.getPitch() + shudder * 6.0F * (float) Math.sin(time * 2.9D));
        event.setYaw(event.getYaw() + shudder * 5.0F * (float) Math.cos(time * 2.3D));
        event.setRoll(event.getRoll() + shudder * 7.0F * (float) Math.sin(time * 3.3D + 0.7D));
    }
}
