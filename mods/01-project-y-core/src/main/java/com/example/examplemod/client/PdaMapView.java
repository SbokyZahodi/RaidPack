package com.example.examplemod.client;

import com.example.examplemod.hideout.client.HideoutClient;
import com.example.examplemod.network.SyncPdaRatingPacket.PointView;
import com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Full-display native map terrain with Modern UI controls and live server markers. */
final class PdaMapView implements AutoCloseable {
    static final int LEFT = PdaScreenLayout.DISPLAY_LEFT, TOP = PdaScreenLayout.DISPLAY_TOP;
    static final int RIGHT = PdaScreenLayout.DISPLAY_RIGHT, BOTTOM = PdaScreenLayout.DISPLAY_BOTTOM;
    private static final int WIDTH = RIGHT - LEFT, HEIGHT = BOTTOM - TOP;
    private static final float MID_X = (LEFT + RIGHT) * .5f, MID_Y = (TOP + BOTTOM) * .5f;
    private final PdaMapViewport viewport = new PdaMapViewport();
    private ResourceKey<Level> dimension;
    private PdaTaskMap.Terrain terrain;
    private PdaTaskMap.View projection;
    private boolean failed, closed, following = true, dragging;
    private float dragX, dragY;
    private Component hoveredLabel;

    void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (closed || mc.level == null || mc.player == null) return;
        if (!mc.level.dimension().equals(dimension)) {
            releaseTerrain();
            failed = false;
            dimension = mc.level.dimension();
            following = true;
        }
        if (following) viewport.centerOn(mc.player.getX(), mc.player.getZ());
    }

    /** The screen supplies its transformed scissor, shared with the physical PDA display. */
    void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, double mouseX, double mouseY) {
        hoveredLabel = null;
        ui.setColor(0xFF10171A);
        ui.fillRoundRect(LEFT, TOP, RIGHT, BOTTOM, 0);
        projection = new PdaTaskMap.View(viewport.centerX(), viewport.centerZ(), viewport.scale(), WIDTH, HEIGHT);
        boolean rendered = false;
        if (!closed && !failed && dimension != null) {
            graphics.flush();
            try (PdaRenderState ignored = new PdaRenderState()) {
                if (terrain == null) terrain = PdaTaskMap.createTerrain();
                if (terrain != null) {
                    PdaTaskMap.View actual = terrain.render(graphics, dimension, projection, LEFT, TOP);
                    if (actual != null) {
                        projection = actual;
                        rendered = true;
                    }
                }
            } catch (RuntimeException | LinkageError error) {
                failed = true;
                releaseTerrain();
                LogUtils.getLogger().warn("Could not render embedded JourneyMap terrain in the PDA", error);
            }
        }
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 2);
        try {
            drawOverlay(graphics, ui, mouseX, mouseY, rendered);
        } finally { graphics.pose().popPose(); }
    }

    private void drawOverlay(GuiGraphics graphics, ExtendedGuiGraphics ui,
                             double mouseX, double mouseY, boolean rendered) {
        if (!rendered) {
            String key = failed ? "pda.examplemod.map.failed" : "pda.examplemod.journal.map_unavailable";
            text(graphics, Component.translatable(key), LEFT + 14, TOP + 52, GlassTheme.MUTED);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        for (TaskSnapshot task : PdaClient.activeTasks()) {
            if (task.taskId().isBlank()) continue;
            QuestMapStyle style = QuestMapStyle.of(task);
            for (int i = 0; i < task.points().size(); i++) {
                PointView point = task.points().get(i);
                float x = screenX(point.x()), y = screenY(point.z());
                float badgeRadius = QuestMapStyle.DISPLAY_SIZE / 2f;
                if (!markerArea(ui, x, y, task.targetRadius(), badgeRadius)) continue;
                style.drawIcon(graphics, x, y);
                if (Math.hypot(mouseX - x, mouseY - y) <= badgeRadius + 2) {
                    hoveredLabel = Component.literal(style.label(task, i));
                }
            }
        }
        String dimensionId = mc.level.dimension().location().toString();
        if (MapMarkerClient.dimension().equals(dimensionId)) {
            for (var marker : MapMarkerClient.markers()) {
                Component label = Component.literal(marker.label());
                if ("boss".equals(marker.kind())) {
                    bossMarker(graphics, ui, marker.x(), marker.z(), marker.radius(), label, mouseX, mouseY);
                } else {
                    marker(graphics, ui, marker.x(), marker.z(), marker.radius(),
                            PdaGlyphs.Icon.TARGET, label, mouseX, mouseY);
                }
            }
        }
        var raid = RaidHudClient.snapshot();
        for (var region : ZoneRegionClientCache.getRegions()) {
            if (!region.dimensionId().equals(dimensionId)) continue;
            boolean exit = region.type().equals("extraction") && raid.active()
                    && raid.activeExits().contains(region.id());
            if (!exit && !region.type().equals("safe")) continue;
            marker(graphics, ui, (region.min().getX() + region.max().getX()) * .5,
                    (region.min().getZ() + region.max().getZ()) * .5, 0,
                    exit ? PdaGlyphs.Icon.EVACUATION : PdaGlyphs.Icon.FURNITURE,
                    Component.translatable(exit ? "pda.examplemod.map.exit" : "pda.examplemod.map.safe"),
                    mouseX, mouseY);
        }
        var intel = RaidIntelClient.snapshot();
        if (intel.dimension().equals(dimensionId)) {
            for (var cache : intel.caches()) {
                if (!cache.found() && cache.radius() > 0) {
                    marker(graphics, ui, cache.x(), cache.z(), cache.radius(), PdaGlyphs.Icon.CRATE,
                            Component.translatable("ui.examplemod.intel.map_label", cache.level()), mouseX, mouseY);
                }
            }
        }
        for (var shipment : java.util.List.of(HideoutClient.delivery(), HideoutClient.radio())) {
            if (!shipment.active() || !shipment.dimension().equals(dimensionId)) continue;
            marker(graphics, ui, shipment.pos().getX(), shipment.pos().getZ(), 24,
                    shipment.radio() ? PdaGlyphs.Icon.RADIO : PdaGlyphs.Icon.CRATE,
                    Component.translatable(shipment.radio() ? "pda.examplemod.map.radio_cache"
                            : "pda.examplemod.map.shipment"), mouseX, mouseY);
        }
        float x = screenX(mc.player.getX()), y = screenY(mc.player.getZ());
        if (x >= LEFT && x < RIGHT && y >= TOP && y < BOTTOM) {
            ui.setColor(0xF0101518);
            ui.fillCircle(x, y, 14);
            ui.setColor(0x99626A6C);
            ui.strokeCircle(x, y, 14);
            ui.pose().pushPose();
            try {
                ui.pose().translate(x, y, 0);
                // The pointer starts north; yaw 0 faces south on the north-up map.
                ui.pose().mulPose(Axis.ZP.rotationDegrees(mc.player.getYRot() + 180));
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.NAVIGATION, -11, -11, 22, GlassTheme.TEXT);
            } finally { ui.pose().popPose(); }
            if (Math.hypot(mouseX - x, mouseY - y) <= 16) {
                hoveredLabel = Component.translatable("pda.examplemod.map.player");
            }
        }
        ui.setColor(0xED101518);
        ui.fillRoundRect(LEFT + 12, TOP + 12, LEFT + 36, TOP + 36, 4);
        text(graphics, Component.translatable("pda.examplemod.map.north"), LEFT + 21, TOP + 20, GlassTheme.TEXT);
        int blocks = projection.scale() < .5 ? 200 : projection.scale() < 1 ? 100 : projection.scale() < 2 ? 50 : 25;
        float length = (float) (blocks * projection.scale());
        ui.setColor(0xED101518);
        ui.fillRoundRect(LEFT + 8, BOTTOM - 36, LEFT + 22 + length, BOTTOM - 6, 4);
        ui.setColor(GlassTheme.TEXT);
        ui.setStrokeWidth(1);
        ui.fillRoundRect(LEFT + 14, BOTTOM - 12.5f, LEFT + 14 + length, BOTTOM - 11.5f, .5f);
        ui.fillRoundRect(LEFT + 13.5f, BOTTOM - 16, LEFT + 14.5f, BOTTOM - 9, .5f);
        ui.fillRoundRect(LEFT + 13.5f + length, BOTTOM - 16, LEFT + 14.5f + length, BOTTOM - 9, .5f);
        text(graphics, Component.translatable("pda.examplemod.map.scale", blocks), LEFT + 14, BOTTOM - 29, GlassTheme.TEXT);
    }

    private void marker(GuiGraphics graphics, ExtendedGuiGraphics ui, double worldX, double worldZ,
                        int radius, PdaGlyphs.Icon icon, Component label, double mouseX, double mouseY) {
        float x = screenX(worldX), y = screenY(worldZ);
        boolean exit = icon == PdaGlyphs.Icon.EVACUATION;
        float badgeRadius = exit ? 15 : 10;
        if (!markerArea(ui, x, y, radius, badgeRadius)) return;
        boolean hovered = Math.hypot(mouseX - x, mouseY - y) <= badgeRadius + 2;
        ui.setColor(0xF0101518);
        if (exit) {
            ui.fillRoundRect(x - 15, y - 15, x + 15, y + 15, 5);
            ui.setColor(hovered ? 0xFFFFC566 : GlassTheme.ACCENT_SOFT);
            ui.strokeRoundRect(x - 15, y - 15, x + 15, y + 15, 5);
        } else {
            ui.fillCircle(x, y, 10);
        }
        float glyphSize = exit ? 21 : 16;
        PdaGlyphs.draw(ui, icon, x - glyphSize / 2, y - glyphSize / 2, glyphSize,
                hovered ? 0xFFFFC566 : GlassTheme.ACCENT);
        if (hovered) hoveredLabel = label;
    }

    /** Dangerous live contacts read as a red target medallion, distinct from quest badges. */
    private void bossMarker(GuiGraphics graphics, ExtendedGuiGraphics ui, double worldX, double worldZ,
                            int radius, Component label, double mouseX, double mouseY) {
        float x = screenX(worldX), y = screenY(worldZ);
        float badgeRadius = 13;
        if (!markerArea(ui, x, y, radius, badgeRadius)) return;
        boolean hovered = Math.hypot(mouseX - x, mouseY - y) <= badgeRadius + 2;
        ui.setColor(0xF0101518);
        ui.fillCircle(x, y, badgeRadius);
        ui.setColor(hovered ? 0xFFFF9A8A : 0xFF7A6B);
        ui.strokeCircle(x, y, badgeRadius);
        PdaGlyphs.draw(ui, PdaGlyphs.Icon.TARGET, x - 9, y - 9, 18,
                hovered ? 0xFFFFC566 : 0xFF7A6B);
        if (hovered) hoveredLabel = label;
    }

    private boolean markerArea(ExtendedGuiGraphics ui, float x, float y, int radius, float badgeRadius) {
        float r = (float) (radius * projection.scale());
        if (x + Math.max(badgeRadius, r) < LEFT || x - Math.max(badgeRadius, r) > RIGHT
                || y + Math.max(badgeRadius, r) < TOP || y - Math.max(badgeRadius, r) > BOTTOM) return false;
        if (r > 0) {
            ui.setColor(0x28FFAF32);
            ui.fillCircle(x, y, r);
            ui.setColor(GlassTheme.ACCENT_SOFT);
            ui.strokeCircle(x, y, r);
        }
        return x >= LEFT && x < RIGHT && y >= TOP && y < BOTTOM;
    }

    Component status() {
        if (hoveredLabel != null) return hoveredLabel;
        if (failed) return Component.translatable("pda.examplemod.map.failed");
        return Component.literal("X: " + (int) Math.floor(viewport.centerX())
                + "   Z: " + (int) Math.floor(viewport.centerZ()));
    }

    boolean following() { return following; }

    void followPlayer() {
        Minecraft mc = Minecraft.getInstance();
        following = true;
        if (mc.player != null) viewport.centerOn(mc.player.getX(), mc.player.getZ());
    }

    void centerOn(PointView point) {
        following = false;
        viewport.centerOn(point.x(), point.z());
    }

    void zoom(double delta, double x, double y) {
        if (delta == 0) return;
        following = false;
        viewport.zoom(Math.signum(delta), x - MID_X, y - MID_Y);
    }

    void startDrag(float x, float y) { dragging = true; dragX = x; dragY = y; }

    void move(float x, float y) {
        if (!dragging) return;
        if (x != dragX || y != dragY) {
            following = false;
            viewport.pan(x - dragX, y - dragY);
        }
        dragX = x;
        dragY = y;
    }

    void stopDrag() { dragging = false; }
    private float screenX(double x) { return MID_X + (float) ((x - projection.centerX()) * projection.scale()); }
    private float screenY(double z) { return MID_Y + (float) ((z - projection.centerZ()) * projection.scale()); }

    private static void text(GuiGraphics graphics, Component text, float x, float y, int color) {
        graphics.pose().pushPose();
        graphics.pose().scale(8f / 9, 8f / 9, 1);
        graphics.drawString(Minecraft.getInstance().font, text.getString(), x * 9 / 8, y * 9 / 8, color, false);
        graphics.pose().popPose();
    }

    private void releaseTerrain() {
        if (terrain != null) terrain.close();
        terrain = null;
    }

    @Override
    public void close() {
        closed = true;
        stopDrag();
        releaseTerrain();
    }
}
