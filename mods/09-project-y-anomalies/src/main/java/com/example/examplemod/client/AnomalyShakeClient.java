package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Trauma-based camera shake for anomaly discharges.
 * Electra is the first user: a close strike kicks trauma to 1,
 * distant ones scale down so the field reads at range without nausea.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AnomalyShakeClient {
    private static float trauma;
    private static float previous;

    private AnomalyShakeClient() {
    }

    public static void addTrauma(float amount) {
        trauma = Mth.clamp(trauma + amount, 0.0F, 1.0F);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            trauma = 0.0F;
            previous = 0.0F;
            return;
        }
        previous = trauma;
        trauma = Math.max(0.0F, trauma - 0.09F);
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
        event.setPitch(event.getPitch() + shudder * 5.0F * (float) Math.sin(time * 3.1D));
        event.setYaw(event.getYaw() + shudder * 4.0F * (float) Math.cos(time * 2.7D));
        event.setRoll(event.getRoll() + shudder * 6.0F * (float) Math.sin(time * 3.7D + 1.3D));
    }
}
