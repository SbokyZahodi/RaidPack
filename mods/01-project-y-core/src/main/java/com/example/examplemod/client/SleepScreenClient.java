package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Keeps the vanilla wake-up action while presenting sleep without the chat.
 * <p>
 * Vanilla paints a screen-wide 200x20 plate with square corners and a shadowed
 * label, and Project Y re-skinned that plate without removing its label, so the
 * text rendered twice. Here the vanilla button is kept for input and only
 * resized to its label; the whole sleep overlay is drawn as one compact glass
 * chip with a single crisp, shadow-free label.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SleepScreenClient {
    private static final int PLATE_HEIGHT = 24;
    private static final int PLATE_BOTTOM_GAP = 18;
    private static final int PLATE_SIDE_PADDING = 16;
    private static final int PLATE_MIN_WIDTH = 108;
    private static final int PLATE_MAX_WIDTH = 240;
    private static final int TEXT_HEIGHT = 8;
    private static final int PLATE_BACKING = 0xF20A1012;
    private static final int SCRIM_CLEAR = 0x0005080A;
    private static final int SCRIM_EDGE = 0x5C05080A;

    private SleepScreenClient() {
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (Minecraft.getInstance().screen instanceof InBedChatScreen
                && event.getOverlay().id().equals(VanillaGuiOverlay.CHAT_PANEL.id())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        fitWakeUpButton(event.getScreen());
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof InBedChatScreen screen)) {
            return;
        }
        // Draw the whole overlay here: vanilla would draw either the chat screen
        // or its own wide plate, and this screen is presented without the chat.
        AbstractButton wakeUp = wakeUpButton(screen);
        if (wakeUp != null && wakeUp.visible) {
            renderWakeUp(event.getGuiGraphics(), screen, wakeUp, event.getMouseX(), event.getMouseY());
        }
        event.setCanceled(true);
    }

    /** Vanilla always spawns the button 200 GUI units wide at the screen edge. */
    private static void fitWakeUpButton(Screen screen) {
        if (!(screen instanceof InBedChatScreen)) {
            return;
        }
        AbstractButton wakeUp = wakeUpButton(screen);
        if (wakeUp == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int plateWidth = Mth.clamp(font.width(wakeUp.getMessage()) + PLATE_SIDE_PADDING * 2,
                PLATE_MIN_WIDTH, PLATE_MAX_WIDTH);
        int centerX = wakeUp.getX() + wakeUp.getWidth() / 2;
        int bottom = screen.height - PLATE_BOTTOM_GAP;
        wakeUp.setX(centerX - plateWidth / 2);
        wakeUp.setY(bottom - PLATE_HEIGHT);
        wakeUp.setWidth(plateWidth);
        wakeUp.setHeight(PLATE_HEIGHT);
    }

    private static AbstractButton wakeUpButton(Screen screen) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractButton button) {
                return button;
            }
        }
        return null;
    }

    private static void renderWakeUp(GuiGraphics graphics, InBedChatScreen screen, AbstractButton wakeUp,
                                     int mouseX, int mouseY) {
        int left = wakeUp.getX();
        int top = wakeUp.getY();
        int right = left + wakeUp.getWidth();
        int bottom = top + wakeUp.getHeight();
        boolean hovered = wakeUp.active && wakeUp.isMouseOver(mouseX, mouseY);

        // Seat the chip on the world instead of letting bright bed sheets cut it out.
        graphics.fillGradient(0, top - 24, screen.width, screen.height, SCRIM_CLEAR, SCRIM_EDGE);
        graphics.flush();

        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(PLATE_BACKING);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        GlassTheme.drawMinimalButton(modern, left, top, right, bottom, hovered, wakeUp.active, false,
                GlassTheme.ACCENT, GlassTheme.ACCENT_SOFT);
        graphics.flush();

        Component label = wakeUp.getMessage();
        Font font = Minecraft.getInstance().font;
        int color = !wakeUp.active ? GlassTheme.DIM : hovered ? GlassTheme.ACCENT : GlassTheme.TEXT;
        float scale = Math.min(1.0F, (right - left - 12.0F) / Math.max(1, font.width(label)));
        int textX = Math.round(left + (right - left - font.width(label) * scale) / 2);
        int textY = top + (bottom - top - TEXT_HEIGHT) / 2;
        if (scale < 1.0F) {
            graphics.pose().pushPose();
            graphics.pose().translate(textX, textY, 0);
            graphics.pose().scale(scale, 1.0F, 1.0F);
            graphics.drawString(font, label, 0, 0, color, false);
            graphics.pose().popPose();
        } else {
            graphics.drawString(font, label, textX, textY, color, false);
        }
        graphics.flush();
    }
}
