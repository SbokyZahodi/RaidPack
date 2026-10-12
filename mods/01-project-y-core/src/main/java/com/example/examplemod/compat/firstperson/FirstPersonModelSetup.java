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
 * Client-only bootstrap for the First-person Model bridge.
 *
 * <p>The bridge itself references First-person Model types, so it is loaded
 * reflectively and only when both {@code firstperson} and {@code tacz} are
 * present; this class must never reference those types. Without the mod the
 * game keeps TaCZ's stock first-person view.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FirstPersonModelSetup {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String BRIDGE_CLASS =
            "com.example.examplemod.compat.firstperson.FirstPersonModelBridge";

    private FirstPersonModelSetup() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (!ModList.get().isLoaded("firstperson") || !ModList.get().isLoaded("tacz")) {
                LOGGER.info("Project Y first-person bridge: firstperson or tacz absent, TaCZ keeps its own view");
                return;
            }
            try {
                Class.forName(BRIDGE_CLASS).getMethod("install").invoke(null);
                LOGGER.info("Project Y first-person bridge: FPM keeps the body, TaCZ renders gun and hands");
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("Project Y first-person bridge: unable to install", exception);
            }
        });
    }
}
