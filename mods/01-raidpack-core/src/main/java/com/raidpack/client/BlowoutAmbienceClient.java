package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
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
 * filtered out, leaving only the blowout soundtrack.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutAmbienceClient {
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
            AmbientSoundsBridge.stopAll();
            silenced = quiet;
        }
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (event.getSound() == null || !blowoutAudible()) {
            return;
        }
        if (event.getSound().getLocation().getNamespace().equals(AmbientSoundsBridge.NAMESPACE)) {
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
}
