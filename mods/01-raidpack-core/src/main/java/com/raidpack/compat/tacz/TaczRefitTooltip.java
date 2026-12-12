package com.raidpack.compat.tacz;

import com.raidpack.ExampleMod;
import com.raidpack.client.GlassHoverCard;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Glass item card for the attachment slots of the TaCZ refit screen.
 *
 * <p>TaCZ draws its own vanilla item tooltip for both the backpack attachment
 * list and the slots fitted on the gun. The coremod redirects that call here so
 * the hovered attachment reads like every other Project Y card.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class TaczRefitTooltip {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static Screen activeScreen;
    private static boolean renderedThisFrame;

    private TaczRefitTooltip() {
    }

    public static void render(GuiGraphics graphics, ItemStack stack, int mouseX, int mouseY) {
        if (graphics == null || stack == null || stack.isEmpty()) {
            return;
        }
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        float scale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        if (scale <= 0.0F || !Float.isFinite(scale)) {
            return;
        }
        int designWidth = (int) Math.round(width / (double) scale);
        int designHeight = (int) Math.round(height / (double) scale);
        GlassHoverCard.Content content = GlassHoverCard.ofItem(stack);
        activeScreen = Minecraft.getInstance().screen;
        renderedThisFrame = true;
        graphics.pose().pushPose();
        try {
            graphics.pose().scale(scale, scale, 1.0F);
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassHoverCard.draw(graphics, modern, Minecraft.getInstance().font, content,
                    mouseX / (double) scale, mouseY / (double) scale,
                    0, 0, designWidth, designHeight,
                    GlassHoverCard.AMBER, GlassHoverCard.AMBER_SOFT);
        } finally {
            graphics.pose().popPose();
        }
    }

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (activeScreen == null) {
            return;
        }
        if (event.getScreen() != activeScreen) {
            activeScreen = null;
            renderedThisFrame = false;
            return;
        }
        if (renderedThisFrame) {
            renderedThisFrame = false;
            return;
        }
        if (!GlassHoverCard.isAnimating()) {
            activeScreen = null;
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        float scale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        if (scale <= 0.0F || !Float.isFinite(scale)) {
            activeScreen = null;
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().scale(scale, scale, 1.0F);
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassHoverCard.drawIdle(graphics, modern, Minecraft.getInstance().font,
                    event.getMouseX() / (double) scale, event.getMouseY() / (double) scale);
        } finally {
            graphics.pose().popPose();
        }
        if (!GlassHoverCard.isAnimating()) {
            activeScreen = null;
        }
    }
}
