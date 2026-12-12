package com.raidpack.compat.firstperson;

import com.raidpack.ExampleMod;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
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
            "com.raidpack.compat.firstperson.FirstPersonWatchBodyBridge";
    private static final String DETECTOR_BRIDGE_CLASS =
            "com.raidpack.compat.firstperson.FirstPersonDetectorBodyBridge";
    private static final String DEATH_BRIDGE_CLASS =
            "com.raidpack.compat.firstperson.FirstPersonDeathBridge";
    private static final String BRIDGE_CLASS =
            "com.raidpack.compat.firstperson.FirstPersonModelBridge";
    private static boolean watchBridgeInstalled;
    private static boolean detectorBridgeInstalled;

    private FirstPersonModelSetup() {
    }

    /**
     * Shared body-pose pass for the bridges: called after model animation and FPM's arm hiding,
     * before the skin and layers draw.
     */
    public static void applyWatchBodyPose(LivingEntityRenderer<?, ?> renderer, LivingEntity entity) {
        if (watchBridgeInstalled) FirstPersonWatchBodyBridge.apply(renderer, entity);
        if (detectorBridgeInstalled) FirstPersonDetectorBodyBridge.apply(renderer, entity);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (!ModList.get().isLoaded("firstperson")) {
                LOGGER.info("RaidPack first-person bridge: firstperson absent, TaCZ keeps its own view");
                return;
            }
            try {
                Class.forName(WATCH_BRIDGE_CLASS).getMethod("install").invoke(null);
                watchBridgeInstalled = true;
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("RaidPack first-person bridge: unable to install the watch body pass", exception);
            }
            try {
                Class.forName(DETECTOR_BRIDGE_CLASS).getMethod("install").invoke(null);
                detectorBridgeInstalled = true;
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("RaidPack first-person bridge: unable to install the detector body pass", exception);
            }
            try {
                Class.forName(DEATH_BRIDGE_CLASS).getMethod("install").invoke(null);
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("RaidPack first-person bridge: unable to install the death body guard", exception);
            }
            if (!ModList.get().isLoaded("tacz")) {
                LOGGER.info("RaidPack first-person bridge: tacz absent, TaCZ keeps its own view");
                return;
            }
            try {
                Class.forName(BRIDGE_CLASS).getMethod("install").invoke(null);
                if (ModList.get().isLoaded("playeranimator")) {
                    Class.forName("com.raidpack.compat.firstperson.TaczBodyAnimationBridge")
                            .getMethod("install").invoke(null);
                }
                LOGGER.info("RaidPack first-person bridge: FPM keeps the body and hides side arms; TaCZ body animations are masked in the FPM pass");
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("RaidPack first-person bridge: unable to install", exception);
            }
        });
    }
}
