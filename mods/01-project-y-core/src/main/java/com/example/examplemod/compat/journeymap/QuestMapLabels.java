package com.example.examplemod.compat.journeymap;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.GlassTheme;
import com.example.examplemod.client.PdaClient;
import com.example.examplemod.client.QuestMapStyle;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.display.DisplayType;
import journeymap.client.ui.fullscreen.Fullscreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/** Modern UI labels on the optional JourneyMap fullscreen map. No world state is changed. */
final class QuestMapLabels {
    private static final float PIN_RADIUS = QuestMapStyle.DISPLAY_SIZE / 2f;

    private record Pin(float x, float y, QuestMapStyle style, String label, boolean area) { }
    private record Ring(float x, float y, float radius, int color) { }

    static void initialize(IClientAPI api) {
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Render.Post event) -> render(api, event));
    }

    private static void render(IClientAPI api, ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof Fullscreen map)) return;
        boolean markers = api.playerAccepts(ExampleMod.MODID, DisplayType.Marker);
        boolean polygons = api.playerAccepts(ExampleMod.MODID, DisplayType.Polygon);
        if (!markers && !polygons) return;
        var mc = Minecraft.getInstance();
        var state = map.getUiState();
        if (mc.level == null || state == null || !state.active
                || !mc.level.dimension().equals(state.dimension)) return;
        // JourneyMap blockSize is framebuffer pixels/block. The drag-aware center
        // is the same one JourneyMap uses for its own overlay projection.
        double pixelsPerBlock = state.blockSize / map.getScreenScaleFactor();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        List<Pin> pins = new ArrayList<>();
        List<Ring> rings = new ArrayList<>();
        for (var task : PdaClient.activeTasks()) {
            if (task.taskId().isBlank()) continue;
            QuestMapStyle style = QuestMapStyle.of(task);
            for (int i = 0; i < task.points().size(); i++) {
                var point = task.points().get(i);
                float x = (float) (width / 2.0 + (point.x() - map.getCenterBlockX(true)) * pixelsPerBlock);
                float y = (float) (height / 2.0 + (point.z() - map.getCenterBlockZ(true)) * pixelsPerBlock);
                if (polygons && task.targetRadius() > 0 && style.id().equals("artifact_delivery")) {
                    rings.add(new Ring(x, y, (float) (task.targetRadius() * pixelsPerBlock), style.color()));
                }
                if (!markers) continue;
                if (x < 22 || x > width - 22 || y < 48 || y > height - 40) continue;
                pins.add(new Pin(x, y, style, style.label(task, i), task.targetRadius() > 0));
            }
        }
        GuiGraphics graphics = event.getGuiGraphics();
        ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
        // Work in a stable 960x540 design scale, independently of Minecraft GUI scale.
        float scale = Math.min(width / 960f, height / 540f);
        if (scale <= 0) return;
        graphics.pose().pushPose();
        try {
            graphics.enableScissor(0, 48, width, height - 40);
            graphics.pose().translate(0, 0, 300);
            graphics.pose().scale(scale, scale, 1);
            for (Ring ring : rings) {
                float r = ring.radius / scale;
                int dashes = Math.max(24, Math.min(256, Math.round(r * 0.65f)));
                ui.setColor(0xE6000000 | ring.color);
                for (int i = 0; i < dashes; i++) {
                    double angle = Math.PI * 2 * i / dashes;
                    float x = ring.x / scale + (float) Math.cos(angle) * r;
                    float y = ring.y / scale + (float) Math.sin(angle) * r;
                    double end = angle + Math.PI * 2 * 0.6 / dashes;
                    line(ui, graphics, x, y, ring.x / scale + (float) Math.cos(end) * r,
                            ring.y / scale + (float) Math.sin(end) * r);
                }
            }
            graphics.disableScissor();
            List<Rectangle2D.Float> occupied = new ArrayList<>();
            for (Pin pin : pins) {
                occupied.add(new Rectangle2D.Float(pin.x / scale - PIN_RADIUS - 1,
                        pin.y / scale - PIN_RADIUS - 1, PIN_RADIUS * 2 + 2, PIN_RADIUS * 2 + 2));
            }
            // Reserve the map controls, which retain their native input and rendering.
            occupied.add(new Rectangle2D.Float(0, 0, width / scale, 48 / scale));
            occupied.add(new Rectangle2D.Float(0, height / scale - 40 / scale, width / scale, 40 / scale));
            occupied.add(new Rectangle2D.Float(0, height / scale * 0.34f, 48, height / scale * 0.32f));
            for (Pin pin : pins) {
                drawPin(graphics, pin, pin.x / scale, pin.y / scale);
            }
            // Task text and the location hint stay hidden until the pointer reaches a
            // pin, keeping the overview to bare icons.
            Pin hovered = hover(pins, event.getMouseX(), event.getMouseY(), scale);
            if (hovered != null) {
                drawLabel(ui, graphics, hovered, hovered.x / scale, hovered.y / scale,
                        width / scale, height / scale, occupied);
            }
        } finally {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
            graphics.pose().popPose();
        }
    }

    /** Nearest pin within the complete badge, in design coordinates. */
    private static Pin hover(List<Pin> pins, double mouseX, double mouseY, float scale) {
        float mx = (float) (mouseX / scale);
        float my = (float) (mouseY / scale);
        Pin best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Pin pin : pins) {
            double distance = Math.hypot(pin.x / scale - mx, pin.y / scale - my);
            if (distance <= PIN_RADIUS && distance < bestDistance) {
                bestDistance = distance;
                best = pin;
            }
        }
        return best;
    }

    private static void drawPin(GuiGraphics graphics, Pin pin, float x, float y) {
        pin.style.drawIcon(graphics, x, y);
    }

    private static void drawLabel(ExtendedGuiGraphics ui, GuiGraphics graphics, Pin pin,
            float x, float y, float scaledWidth, float scaledHeight, List<Rectangle2D.Float> occupied) {
        int color = 0xFF000000 | pin.style.color();
        float labelWidth = Minecraft.getInstance().font.width(pin.label) * 0.8f + 14;
        float labelHeight = pin.area ? 28 : 18;
        Rectangle2D.Float box = QuestLabelLayout.place(x, y, labelWidth, labelHeight,
                scaledWidth, scaledHeight, occupied);
        if (box == null) {
            // Hovering always shows the card; clamp it instead of leaving nothing.
            box = new Rectangle2D.Float(
                    Math.max(4, Math.min(x + 14, scaledWidth - labelWidth - 4)),
                    Math.max(4, Math.min(y - 9, scaledHeight - labelHeight - 4)),
                    labelWidth, labelHeight);
        }
        occupied.add(box);
        // A functional leader joins displaced labels to their actual quest anchor.
        ui.setColor(color);
        float endX = box.x > x ? box.x : box.x + box.width;
        float endY = Math.max(box.y + 4, Math.min(box.y + box.height - 4, y));
        double leaderAngle = Math.atan2(endY - y, endX - x);
        line(ui, graphics, x + (float) Math.cos(leaderAngle) * PIN_RADIUS,
                y + (float) Math.sin(leaderAngle) * PIN_RADIUS, endX, endY);
        GlassTheme.drawGlassBody(ui, graphics, Math.round(box.x), Math.round(box.y),
                Math.round(box.x + box.width), Math.round(box.y + box.height), 2,
                0xF0141B1E, 0x99626A6C);
        ui.setColor(color);
        ui.fillRoundRect(box.x, box.y + 3, box.x + 2, box.y + box.height - 3, 1);
        text(graphics, pin.label, box.x + 7, box.y + 5, 0.8f, GlassTheme.TEXT);
        if (pin.area) text(graphics,
                net.minecraft.network.chat.Component.translatable("map.examplemod.quest.area").getString(),
                box.x + 7, box.y + 16, 0.65f, GlassTheme.MUTED);
    }

    private static void line(ExtendedGuiGraphics ui, GuiGraphics graphics, float x, float y, float endX, float endY) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(endY - y, endX - x)));
        ui.fillRoundRect(0, -0.35f, (float) Math.hypot(endX - x, endY - y), 0.35f, 0.35f);
        graphics.pose().popPose();
    }

    private static void text(GuiGraphics graphics, String value, float x, float y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(Minecraft.getInstance().font, value, 0, 0, color, false);
        graphics.pose().popPose();
    }
}
