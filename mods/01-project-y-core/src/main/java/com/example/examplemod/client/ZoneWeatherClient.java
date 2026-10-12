package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.atmosphere.ZoneWeather;
import com.example.examplemod.network.SyncZoneWeatherPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side mirror of the Zone atmosphere director, holding a small
 * smoothed colour/blend value so the fog palette never pops when the server
 * rolls a new weather state.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ZoneWeatherClient {
    private static volatile ZoneWeather state = ZoneWeather.CLEAR;
    private static float blend;
    private static final float[] VISUAL_COLOR = new float[3];

    private ZoneWeatherClient() {
    }

    public static void acceptSync(SyncZoneWeatherPacket packet) {
        state = ZoneWeather.fromId(packet.stateId());
    }

    public static ZoneWeather state() {
        return state;
    }

    /** Smoothed grey-palette strength, ready for per-frame fog colour mixing. */
    public static float blend() {
        return blend;
    }

    /** Smoothed fog palette colour, derived from the state target. */
    public static float color(int channel) {
        return VISUAL_COLOR[channel];
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || Minecraft.getInstance().isPaused()) {
            return;
        }
        ZoneWeather target = state;
        blend = Mth.lerp(0.04F, blend, target.fogColorBlend);
        VISUAL_COLOR[0] = Mth.lerp(0.04F, VISUAL_COLOR[0], target.fogColorR);
        VISUAL_COLOR[1] = Mth.lerp(0.04F, VISUAL_COLOR[1], target.fogColorG);
        VISUAL_COLOR[2] = Mth.lerp(0.04F, VISUAL_COLOR[2], target.fogColorB);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    private static void reset() {
        state = ZoneWeather.CLEAR;
        blend = 0.0F;
        VISUAL_COLOR[0] = VISUAL_COLOR[1] = VISUAL_COLOR[2] = 0.0F;
    }
}
