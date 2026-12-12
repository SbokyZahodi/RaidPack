package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/** Replaces the vanilla death presentation without changing the server's respawn flow. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DeathScreenClient {
    private DeathScreenClient() {
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        // Leave death screens owned by other mods alone, including our replacement.
        if (event.getScreen() != null && event.getScreen().getClass() == DeathScreen.class) {
            DeathScreen original = (DeathScreen) event.getScreen();
            // 1.20.1 SRG fields: preserve the server-supplied cause and hardcore flag.
            Component cause = ObfuscationReflectionHelper.getPrivateValue(
                    DeathScreen.class, original, "f_95907_");
            boolean hardcore = Boolean.TRUE.equals(ObfuscationReflectionHelper.getPrivateValue(
                    DeathScreen.class, original, "f_95908_"));
            event.setNewScreen(hardcore
                    ? new ProjectYDeathScreen(cause, true)
                    : new DeathSequenceScreen(cause));
        }
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        var screen = Minecraft.getInstance().screen;
        if ((screen instanceof ProjectYDeathScreen || screen instanceof DeathSequenceScreen)
                && (event.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())
                || event.getOverlay().id().equals(VanillaGuiOverlay.CHAT_PANEL.id()))) {
            event.setCanceled(true);
        }
    }
}
