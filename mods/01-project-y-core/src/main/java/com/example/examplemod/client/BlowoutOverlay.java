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
            previous = trauma = 0.0F;
            return;
        }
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
