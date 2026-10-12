package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Zone atmosphere palette: only a grey mood tint on the fog colour. Deliberately
 * no fog-distance scaling — the Zone never squeezes visibility on its own;
 * the blowout grade keeps its separate, event-only fog. Defers to the blowout
 * while an emission runs.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ZoneWeatherSkyHandler {
    private ZoneWeatherSkyHandler() {
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null
                || !mc.level.dimension().equals(Level.OVERWORLD)
                || event.getCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        if (blowout.active()) {
            return;
        }
        float blend = ZoneWeatherClient.blend() * ZoneWeatherClient.state().fogColorBlend;
        if (blend <= 0.01F) {
            return;
        }
        event.setRed(Mth.lerp(blend, event.getRed(), ZoneWeatherClient.color(0)));
        event.setGreen(Mth.lerp(blend, event.getGreen(), ZoneWeatherClient.color(1)));
        event.setBlue(Mth.lerp(blend, event.getBlue(), ZoneWeatherClient.color(2)));
    }
}
