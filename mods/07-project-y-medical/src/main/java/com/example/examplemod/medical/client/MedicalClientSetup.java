package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.slf4j.Logger;

/**
 * Client-only bootstrap for medical visuals.
 *
 * <p>The optional playerAnimator bridge is loaded reflectively so the mod
 * keeps working when {@code playeranimator} is absent: first-person feedback
 * then comes from {@link MedicalFirstPersonAnimator}, which registers
 * through its own event subscriber and needs no playerAnimator. This class
 * itself references no playerAnimator types.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MedicalClientSetup {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ANIMATOR_CLASS =
            "com.example.examplemod.medical.compat.MedicalPlayerAnimator";

    private MedicalClientSetup() {
    }

    @SubscribeEvent
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (String skin : event.getSkins()) {
            PlayerRenderer renderer = event.getSkin(skin);
            if (renderer != null) {
                renderer.addLayer(new TabletPlayerLayer(renderer));
            }
        }
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (!net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
                LOGGER.info("Project Y medical: playeranimator absent, using vanilla use animations");
                return;
            }
            try {
                Class.forName(ANIMATOR_CLASS).getMethod("register").invoke(null);
                LOGGER.info("Project Y medical: playerAnimator third-person pose enabled");
            } catch (ReflectiveOperationException exception) {
                LOGGER.warn("Project Y medical: unable to enable playerAnimator pose", exception);
            }
        });
    }
}
