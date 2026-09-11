package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client half of the probe controls: Shift+LeftClick opens the type picker. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AnomalyWandClientEvents {
    private AnomalyWandClientEvents() {
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide() || !event.getEntity().isShiftKeyDown()) {
            return;
        }
        Player player = event.getEntity();
        if (!player.getMainHandItem().is(ExampleMod.ANOMALY_WAND.get())
                && !player.getOffhandItem().is(ExampleMod.ANOMALY_WAND.get())) {
            return;
        }
        event.setCanceled(true);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null) {
            minecraft.setScreen(new AnomalyWandScreen());
        }
    }
}
