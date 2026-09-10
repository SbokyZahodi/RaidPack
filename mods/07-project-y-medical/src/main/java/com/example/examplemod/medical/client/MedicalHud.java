package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.GlassTheme;
import com.example.examplemod.medical.MedicalItem;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Progress indicator for channeled medical items.
 *
 * <p>Reads the vanilla use state ({@code getUseItem} /
 * {@code getUseItemRemainingTicks}) directly from the local player, so no
 * network packet is needed: the server remains authoritative for the heal
 * itself, the bar is purely visual.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MedicalHud {
    private static final float HUD_SCALE = 0.55F;

    private static final int PANEL = GlassTheme.HUD_PANEL;
    private static final int ACCENT = GlassTheme.ACCENT_HUD;
    private static final int ACCENT_GLOW = GlassTheme.ACCENT_GLOW_HUD;
    private static final int TEXT = GlassTheme.TEXT_HUD;
    private static final int MUTED = GlassTheme.MUTED_HUD;
    private static final int BAR_BACKGROUND = GlassTheme.HUD_BAR_BACKGROUND;
    private static final int BAR_FILL = 0xFF65C178;

    private MedicalHud() {
    }

    @SubscribeEvent
    public static void registerOverlay(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "project_y_medical_hud", MedicalHud::render);
    }

    private static void render(ForgeGui forgeGui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }
        if (!player.isUsingItem() || !(player.getUseItem().getItem() instanceof MedicalItem medical)) {
            return;
        }

        ItemStack useStack = player.getUseItem();
        int duration = useStack.getItem().getUseDuration(useStack);
        if (duration <= 0) {
            return;
        }
        float progress = clamp(1.0F - player.getUseItemRemainingTicks() / (float) duration);

        Font font = minecraft.font;
        graphics.pose().pushPose();
        graphics.pose().scale(HUD_SCALE, HUD_SCALE, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int scaledWidth = Math.round(width / HUD_SCALE);
            int scaledHeight = Math.round(height / HUD_SCALE);

            int panelWidth = 280;
            int panelHeight = 40;
            int left = scaledWidth / 2 - panelWidth / 2;
            // Sit above the StalkerHud slot bar, whose top edge is
            // screenHeight - 50 in the same 0.55-scaled coordinates.
            int bottom = scaledHeight - 62;
            int top = bottom - panelHeight;
            int right = left + panelWidth;

            GlassTheme.drawHudPanel(modern, graphics, left, top, right, bottom, PANEL, ACCENT_GLOW);

            Component label = Component.translatable(medical.statusKey());
            graphics.drawString(font, label, left + 10, top + 7, TEXT, true);
            String percent = Math.round(progress * 100.0F) + "%";
            graphics.drawString(font, percent, right - 10 - font.width(percent), top + 7, MUTED, true);

            int barLeft = left + 10;
            int barRight = right - 10;
            int barTop = top + 24;
            graphics.fill(barLeft, barTop, barRight, barTop + 6, BAR_BACKGROUND);
            int filledRight = barLeft + Math.round((barRight - barLeft) * progress);
            if (filledRight > barLeft) {
                graphics.fill(barLeft, barTop, filledRight, barTop + 6, BAR_FILL);
            }
            modern.setColor(ACCENT);
            modern.fillRoundRect(barLeft, barTop, filledRight, barTop + 1, 1.0F);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
