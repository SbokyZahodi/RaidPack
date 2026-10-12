package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The Zone holds its breath with the emission: while the precursor or any
 * visible blowout phase runs in the overworld, the AmbientSounds layering
 * (insects, frogs, birds, natural wind) is stopped and its new plays are
 * filtered out, leaving only the blowout soundtrack. AmbientSounds is a
 * modpack companion rather than a compile dependency, so its engine is
 * reached reflectively and every hook no-ops when the mod is absent.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutAmbienceClient {
    /** Resource namespace owned by the AmbientSounds mod. */
    private static final String AMBIENT_NAMESPACE = "ambientsounds";
    /** True while world ambience is being held down by the emission. */
    private static boolean silenced;

    private BlowoutAmbienceClient() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isPaused()) {
            return;
        }
        boolean quiet = blowoutAudible();
        if (quiet != silenced) {
            // Stop on both edges: on entry nothing keeps playing under the
            // blowout, on exit the mod can restart its ambience cleanly.
            stopAmbientSounds();
            silenced = quiet;
        }
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (event.getSound() == null || !blowoutAudible()) {
            return;
        }
        if (event.getSound().getLocation().getNamespace().equals(AMBIENT_NAMESPACE)) {
            event.setSound(null);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        silenced = false;
    }

    /** Precursor plus visible phases, overworld only. */
    private static boolean blowoutAudible() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || !minecraft.level.dimension().equals(Level.OVERWORLD)) {
            return false;
        }
        BlowoutClient.Snapshot state = BlowoutClient.snapshot();
        return state.active() || state.phase() == BlowoutPhase.PRESSURE;
    }

    private static void stopAmbientSounds() {
        try {
            Object handler = Class.forName("team.creative.ambientsounds.AmbientSounds")
                    .getField("TICK_HANDLER").get(null);
            if (handler == null) {
                return;
            }
            Object engine = handler.getClass().getField("soundEngine").get(handler);
            if (engine == null) {
                return;
            }
            engine.getClass().getMethod("stopAll").invoke(engine);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // AmbientSounds absent or changed: the play filter still keeps it quiet.
        }
    }
}
