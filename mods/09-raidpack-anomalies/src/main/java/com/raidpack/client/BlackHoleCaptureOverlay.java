package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Full-screen gameplay fade, independent of HUD visibility and observer field flashes. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlackHoleCaptureOverlay {
    private static ClientLevel level;
    private static LocalPlayer owner;
    private static boolean active;
    private static int age;
    private static float alpha, previous;
    private BlackHoleCaptureOverlay() { }

    public static void setActive(boolean value) {
        Minecraft mc = Minecraft.getInstance();
        if (value) {
            level = mc.level;
            owner = mc.player;
            age = 0;
            alpha = previous = 0;
        }
        active = value;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level || mc.player != owner || owner == null
                || (!owner.isAlive() && !PlayerDeathClient.preserveScreenEffects(owner))) {
            active = false;
            alpha = previous = 0;
            level = null;
            owner = null;
            return;
        }
        if (mc.isPaused()) return;
        previous = alpha;
        if (active && ++age > 80) active = false; // Defensive timeout if completion never arrives.
        alpha = Mth.clamp(alpha + (active ? 1.0F / 30 : -1.0F / 16), 0, 1);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        draw(event.getGuiGraphics(), event.getPartialTick(), mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void renderScreen(ScreenEvent.Render.Post event) {
        draw(event.getGuiGraphics(), event.getPartialTick(), event.getScreen().width, event.getScreen().height);
    }

    private static void draw(GuiGraphics graphics, float partial, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level || mc.player != owner || owner == null
                || (!owner.isAlive() && !PlayerDeathClient.preserveScreenEffects(owner))) return;
        float opacity = Mth.lerp(partial, previous, alpha);
        // Smoothstep reaches complete darkness before the server's damage/transfer tick.
        int a = Math.round(255 * opacity * opacity * (3 - 2 * opacity));
        if (a <= 0) return;
        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0, 0, 1000);
            graphics.fill(0, 0, width, height, a << 24);
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }
}
