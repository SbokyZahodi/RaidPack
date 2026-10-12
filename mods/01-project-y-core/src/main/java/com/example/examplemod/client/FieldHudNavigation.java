package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;
import java.util.function.Supplier;

/** Navigation instruments drawn after the optional live map. No JourneyMap types enter the core HUD. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FieldHudNavigation {
    /** The live minimap texture's on-screen bounds in framebuffer pixels, before GUI scaling. */
    public record MapBounds(double left, double top, double width, double height) {
    }

    private static Supplier<MapBounds> boundsProvider = () -> null;

    private FieldHudNavigation() {
    }

    public static void install(Supplier<MapBounds> provider) {
        boundsProvider = provider;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null) {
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
            MapBounds bounds = mc.options.renderDebug ? null : boundsProvider.get();
            int shelterRight = Math.round(width / scale) - FieldHudLayout.MARGIN;
            int shelterTop = FieldHudLayout.MARGIN;
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                double pixelsPerUnit = mc.getWindow().getGuiScale() * scale;
                float left = (float) (bounds.left() / pixelsPerUnit);
                float top = (float) (bounds.top() / pixelsPerUnit);
                float mapWidth = (float) (bounds.width() / pixelsPerUnit);
                float mapHeight = (float) (bounds.height() / pixelsPerUnit);
                drawNavigation(ui, graphics, mc, left, top, mapWidth, mapHeight);
                shelterRight = Math.round(left + mapWidth);
                shelterTop = Math.round(top + mapHeight + 22);
            }
            // Always retain blowout feedback, including with JourneyMap disabled or absent.
            StalkerHud.drawShelterMapIndicator(graphics, ui, shelterRight, shelterTop);
            int effectTop = shelterTop + (BlowoutClient.snapshot().active() ? 32 : 4);
            StatusEffectHud.draw(graphics, ui, mc,
                    Math.round(width / scale), Math.round(height / scale), effectTop);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawNavigation(ExtendedGuiGraphics ui, GuiGraphics graphics, Minecraft mc,
                                       float left, float top, float width, float height) {
        float cx = left + width / 2;
        float cy = top + height / 2;
        float radius = Math.min(width, height) / 2;
        ui.setStrokeWidth(0.6F);
        ui.setColor(0xC5BAB8AD);
        if (Math.abs(width - height) < 1) {
            ui.strokeCircle(cx, cy, radius);
            for (int tick = 0; tick < 60; tick++) {
                double angle = Math.PI * 2 * tick / 60 - Math.PI / 2;
                boolean cardinal = tick % 15 == 0;
                float start = radius + 3;
                float end = start + (cardinal ? 3 : tick % 5 == 0 ? 2 : 1);
                FieldHudArt.line(ui, cx + (float) Math.cos(angle) * start,
                        cy + (float) Math.sin(angle) * start,
                        cx + (float) Math.cos(angle) * end,
                        cy + (float) Math.sin(angle) * end,
                        cardinal ? 0.8F : 0.45F, cardinal ? FieldHudArt.AMBER : FieldHudArt.MUTED);
            }
        } else {
            // Rectangular alternative presets retain their correct live bounds.
            ui.strokeRoundRect(left, top, left + width, top + height, 1);
        }
        ui.setStrokeWidth(1);
        Font font = mc.font;
        centeredText(graphics, font, "С", cx, top + 4, 0.65F);
        centeredText(graphics, font, "Ю", cx, top + height - 10, 0.65F);
        centeredText(graphics, font, "З", left + 7, cy - 3, 0.65F);
        centeredText(graphics, font, "В", left + width - 7, cy - 3, 0.65F);

        long ticks = Math.floorMod(mc.level.getDayTime() + 6000L, 24000L);
        String time = String.format(Locale.ROOT, "%02d:%02d", ticks / 1000, ticks % 1000 * 60 / 1000);
        String biome = mc.level.getBiome(mc.player.blockPosition()).unwrapKey()
                .map(key -> Component.translatable("biome." + key.location().getNamespace() + "."
                        + key.location().getPath().replace('/', '.')).getString())
                .orElse("").toUpperCase(Locale.ROOT);
        float headerScale = 0.75F;
        int biomeWidth = Math.max(0, Math.round(width / headerScale) - font.width(time) - 12);
        biome = NotificationPresentation.fit(font, biome, biomeWidth);
        drawText(graphics, font, biome, left, Math.max(3, top - 15), headerScale, FieldHudArt.TEXT);
        drawText(graphics, font, time, left + width - font.width(time) * headerScale,
                Math.max(3, top - 15), headerScale, FieldHudArt.TEXT);
        String coordinates = "X: " + mc.player.blockPosition().getX()
                + "   Z: " + mc.player.blockPosition().getZ() + "   Y: " + mc.player.blockPosition().getY();
        float coordinateScale = Math.min(0.6F, width / Math.max(1, font.width(coordinates)));
        centeredText(graphics, font, coordinates, cx, top + height + 11, coordinateScale);
    }

    private static void centeredText(GuiGraphics graphics, Font font, String text, float x,
                                      float y, float scale) {
        drawText(graphics, font, text, x - font.width(text) * scale / 2, y, scale, FieldHudArt.MUTED);
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, float x, float y,
                                  float scale, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(font, text, 0, 0, color, true);
        } finally {
            graphics.pose().popPose();
        }
    }
}
