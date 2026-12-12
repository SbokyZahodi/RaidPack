package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.combat.PlayerDeathScenario.Frame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Fullscreen 2D post-veil for the player death sequence and smooth post-respawn
 * fade-in, rendered above all HUD and screen layers (same Z=1000 convention as
 * {@link RaidTransitionOverlay}).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class DeathSequenceOverlay {
    private static final int SCARLET_RGB = 0x9C1216;
    private static final int TOXIN_RGB = 0x24361A;

    private DeathSequenceOverlay() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || !PlayerDeathClient.isActive()) {
            return;
        }
        render(event.getGuiGraphics(),
                mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(),
                event.getPartialTick());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!PlayerDeathClient.isActive()) {
            return;
        }
        render(event.getGuiGraphics(), event.getScreen().width, event.getScreen().height, event.getPartialTick());
    }

    private static void render(GuiGraphics graphics, int width, int height, float partialTick) {
        Frame frame = PlayerDeathClient.currentFrame(partialTick);
        float respawnBlack = PlayerDeathClient.respawnFadeAlpha(partialTick);
        if (frame == null && respawnBlack <= 0.002F) {
            return;
        }

        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0.0F, 0.0F, 1000.0F);
            if (frame != null) {
                if (frame.toxinHaze() > 0.01F) {
                    drawEdgeVignette(graphics, width, height, TOXIN_RGB, frame.toxinHaze() * 0.72F);
                }
                if (frame.bloodEdge() > 0.01F) {
                    drawEdgeVignette(graphics, width, height, SCARLET_RGB, frame.bloodEdge() * 0.78F);
                }
                if (frame.flash() > 0.01F) {
                    int a = Math.min(180, Math.round(frame.flash() * 255.0F));
                    graphics.fill(0, 0, width, height, (a << 24) | 0xF5EBE0);
                }
                if (frame.eyelid() > 0.01F && frame.blackout() < 0.99F) {
                    int lid = Math.round(height * 0.52F * frame.eyelid());
                    int feather = Math.max(12, Math.round(height * 0.08F));
                    graphics.fill(0, 0, width, lid, 0xF5000000);
                    graphics.fillGradient(0, lid, width, lid + feather, 0xF5000000, 0x00000000);
                    graphics.fill(0, height - lid, width, height, 0xF5000000);
                    graphics.fillGradient(0, height - lid - feather, width, height - lid, 0x00000000, 0xF5000000);
                }
                if (frame.blackout() > 0.004F) {
                    int a = Math.min(255, Math.round(frame.blackout() * 255.0F));
                    graphics.fill(0, 0, width, height, a << 24);
                }
            } else if (respawnBlack > 0.004F) {
                int a = Math.min(255, Math.round(respawnBlack * 255.0F));
                graphics.fill(0, 0, width, height, a << 24);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawEdgeVignette(GuiGraphics graphics, int width, int height, int rgb, float intensity) {
        int maxAlpha = Math.min(220, Math.round(intensity * 220.0F));
        if (maxAlpha <= 2) {
            return;
        }
        int edgeY = Math.max(8, Math.round(height * 0.34F));
        int edgeX = Math.max(8, Math.round(width * 0.22F));
        int solid = (maxAlpha << 24) | rgb;
        int clear = rgb;
        graphics.fillGradient(0, 0, width, edgeY, solid, clear);
        graphics.fillGradient(0, height - edgeY, width, height, clear, solid);
        // Soft vertical side bands using coarse 4px steps to stay lightweight
        int step = 4;
        for (int x = 0; x < edgeX; x += step) {
            float k = 1.0F - (x / (float) edgeX);
            int a = Math.round(maxAlpha * 0.65F * k * k);
            if (a <= 2) {
                continue;
            }
            int col = (a << 24) | rgb;
            int w = Math.min(step, edgeX - x);
            graphics.fill(x, edgeY, x + w, height - edgeY, col);
            graphics.fill(width - x - w, edgeY, width - x, height - edgeY, col);
        }
    }
}
