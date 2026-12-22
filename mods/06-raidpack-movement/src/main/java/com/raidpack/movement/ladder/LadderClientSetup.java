package com.raidpack.movement.ladder;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

/** Registers ladder 1P hand ownership and optional First-Person Model offset bridge. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class LadderClientSetup {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FPM_LADDER_BRIDGE = "com.raidpack.client.anim.FirstPersonLadderBridge";

    private LadderClientSetup() {
    }

    @SubscribeEvent
    public static void onLadderClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            FirstPersonItemUseBridge.registerScene(LadderClimbClient::ownsHands);
            if (!ModList.get().isLoaded("firstperson")) {
                return;
            }
            try {
                Class.forName(FPM_LADDER_BRIDGE).getMethod("install").invoke(null);
            } catch (ReflectiveOperationException ex) {
                LOGGER.warn("RaidPack: unable to install First-Person Model ladder offset bridge", ex);
            }
        });
    }
}
