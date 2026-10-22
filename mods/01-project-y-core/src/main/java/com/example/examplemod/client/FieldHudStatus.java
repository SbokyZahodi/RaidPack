package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Top-right field HUD column. The minimap and its navigation labels were removed,
 * so only active status effects remain, with the temporary blowout shelter badge
 * above them.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FieldHudStatus {
    private static final int SHELTER_BADGE_SIZE = 24;
    private static final int SHELTER_BADGE_GAP = 8;

    private FieldHudStatus() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null) {
            if (mc.level == null) FieldHudRingCache.release();
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        float scale = FieldHudLayout.scale(width, height);
        graphics.pose().pushPose();
        try {
            graphics.pose().scale(scale, scale, 1);
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
            int canvasWidth = Math.round(width / scale);
            int canvasHeight = Math.round(height / scale);
            int right = canvasWidth - FieldHudLayout.MARGIN;
            int top = FieldHudLayout.MARGIN;
            StalkerHud.drawShelterBadge(graphics, ui, right, top);
            int effectTop = top + (BlowoutClient.snapshot().active()
                    ? SHELTER_BADGE_SIZE + SHELTER_BADGE_GAP : 0);
            StatusEffectHud.draw(graphics, ui, mc, canvasWidth, canvasHeight, effectTop);
        } finally {
            graphics.pose().popPose();
        }
    }
}
