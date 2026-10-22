package com.example.examplemod.compat.firstperson;

import com.example.examplemod.ExampleMod;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

/**
 * Client-only bootstrap for the First-person Model bridges.
 *
 * <p>The bridges reference First-person Model types, so they are loaded
 * reflectively and only when {@code firstperson} is present; this class must
 * never reference those types. The watch body pass works without TaCZ; the
 * TaCZ view bridge additionally requires {@code tacz}. Without the mods the
 * game keeps its stock first-person view.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FirstPersonModelSetup {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String WATCH_BRIDGE_CLASS =
            "com.example.examplemod.compat.firstperson.FirstPersonWatchBodyBridge";
    private static final String BRIDGE_CLASS =
            "com.example.examplemod.compat.firstperson.FirstPersonModelBridge";

    private FirstPersonModelSetup() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (!ModList.get().isLoaded("firstperson")) {
                LOGGER.info("Project Y first-person bridge: firstperson absent, TaCZ keeps its own view");
                return;
            }
            try {
                Class.forName(WATCH_BRIDGE_CLASS).getMethod("install").invoke(null);
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("Project Y first-person bridge: unable to install the watch body pass", exception);
            }
            if (!ModList.get().isLoaded("tacz")) {
                LOGGER.info("Project Y first-person bridge: tacz absent, TaCZ keeps its own view");
                return;
            }
            try {
                Class.forName(BRIDGE_CLASS).getMethod("install").invoke(null);
                if (ModList.get().isLoaded("playeranimator")) {
                    Class.forName("com.example.examplemod.compat.firstperson.TaczBodyAnimationBridge")
                            .getMethod("install").invoke(null);
                }
                LOGGER.info("Project Y first-person bridge: FPM keeps the body and hides side arms; TaCZ body animations are masked in the FPM pass");
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("Project Y first-person bridge: unable to install", exception);
            }
        });
    }
}
