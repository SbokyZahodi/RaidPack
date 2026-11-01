package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Brings vanilla screens into the Project Y front end without replacing them.
 *
 * <p>Three Forge hooks are enough:</p>
 * <ul>
 *   <li>{@link ScreenEvent.BackgroundRendered} fires after a screen painted its
 *       own background and before its widgets, so the Project Y still (outside a
 *       world) or glass wash (a small in-world dialog) simply goes on top of
 *       the dirt plain or the blurred level.</li>
 *   <li>{@link ScreenEvent.Render.Pre} lets {@link ProjectYVanillaLoading} draw
 *       the world-loading screens while they keep their vanilla tick, timeout
 *       and close handling.</li>
 *   <li>{@link ScreenEvent.Render.Post} hands the finished screen to
 *       {@link ProjectYWidgetSkin}, which repaints the stock widgets as Project Y
 *       plates without touching their layout, option binding or input.</li>
 * </ul>
 *
 * <p>The settings family is deliberately left alone: {@link ProjectYVanillaTheme}
 * excludes the options screen, its sub screens and the pack selector, so those
 * render as the ordinary Minecraft menu.</p>
 *
 * <p>The maintenance flag {@code config/projecty_vanilla_ui.flag} disables all
 * of it together with the Project Y screen replacements.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ProjectYVanillaUiEvents {
    private ProjectYVanillaUiEvents() {
    }

    @SubscribeEvent
    public static void onBackgroundRendered(ScreenEvent.BackgroundRendered event) {
        if (InventoryClient.vanillaUiRequested()) {
            return;
        }
        Screen screen = event.getScreen();
        if (!ProjectYVanillaTheme.isThemed(screen)) {
            return;
        }
        ProjectYVanillaBackdrop.paint(event.getGuiGraphics(), screen.width, screen.height,
                ProjectYVanillaTheme.wantsStill(screen));
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (InventoryClient.vanillaUiRequested()) {
            return;
        }
        if (ProjectYVanillaLoading.paint(event.getGuiGraphics(), event.getScreen())) {
            event.setCanceled(true);
        }
    }

    /**
     * Repaints the stock widgets after the screen drew them, so lists,
     * confirmation dialogs and the multiplayer browser read as Project Y plates.
     */
    @SubscribeEvent
    public static void onScreenRendered(ScreenEvent.Render.Post event) {
        if (InventoryClient.vanillaUiRequested()) {
            return;
        }
        Screen screen = event.getScreen();
        if (!ProjectYVanillaTheme.isThemed(screen)) {
            return;
        }
        event.getGuiGraphics().flush();
        ProjectYUiProbe.beginFrame();
        ProjectYWidgetSkin.render(event.getGuiGraphics(), screen,
                event.getMouseX(), event.getMouseY());
        ProjectYUiProbe.dump(screen);
    }
}
