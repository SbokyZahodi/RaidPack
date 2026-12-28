package com.raidpack.client;

import com.raidpack.hideout.client.HideoutClient;
import com.raidpack.network.SyncPdaRatingPacket.PointView;
import com.raidpack.network.SyncPdaRatingPacket.TaskSnapshot;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/** Full-display native map terrain with Modern UI controls and live server markers. */
final class PdaMapView implements AutoCloseable {
    static final int LEFT = PdaScreenLayout.DISPLAY_LEFT, TOP = PdaScreenLayout.DISPLAY_TOP;
    static final int RIGHT = PdaScreenLayout.DISPLAY_RIGHT, BOTTOM = PdaScreenLayout.DISPLAY_BOTTOM;
    private static final int WIDTH = RIGHT - LEFT, HEIGHT = BOTTOM - TOP;
    private static final float MID_X = (LEFT + RIGHT) * .5f, MID_Y = (TOP + BOTTOM) * .5f;
    private static final int AMBER = 0xFFD6BD8C, AMBER_BRIGHT = 0xFFE8D3A2, AMBER_SOFT = 0xFF8E7B57;
    private static final int EXIT_LOCKED = 0xFF858D89, EXIT_LOCKED_BRIGHT = 0xFFB5BCB8,
            EXIT_LOCKED_ACCENT = 0xFF9AA19D;
    private final PdaMapViewport viewport = new PdaMapViewport();
    private final PdaEventMap events = new PdaEventMap();
    private ResourceKey<Level> dimension;
    private PdaTaskMap.Terrain terrain;
    private PdaTaskMap.View projection;
    private boolean failed, closed, following = true, dragging;
    private float dragX, dragY;
    private HoveredMarker hoveredMarker;

    private record HoveredMarker(float x, float y, float radius, Component label, int distanceMeters, int accent) {}

    void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (closed || mc.level == null || mc.player == null) return;
        if (!mc.level.dimension().equals(dimension)) {
            releaseTerrain();
            events.closeRadio();
            failed = false;
            dimension = mc.level.dimension();
            following = true;
        }
        if (noSignal()) {
            stopDrag();
            return;
        }
        if (following) viewport.centerOn(mc.player.getX(), mc.player.getZ());
    }

    /** The screen supplies its transformed scissor, shared with the physical PDA display. */
    void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, double mouseX, double mouseY,
              boolean hoverAllowed, PdaEventMap.Bounds assignments, String highlightedTaskId) {
        hoveredMarker = null;
        if (noSignal()) {
            events.beginFrame(null);
            ui.setColor(0xFF0B100E);
            ui.fillRoundRect(LEFT, TOP, RIGHT, BOTTOM, 0);
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 2);
            try {
                drawNoSignalOverlay(graphics, ui);
            } finally { graphics.pose().popPose(); }
            return;
        }
        projection = new PdaTaskMap.View(viewport.centerX(), viewport.centerZ(), viewport.scale(), WIDTH, HEIGHT);
        drawBackgroundGrid(ui);
        boolean rendered = false;
        if (!closed && !failed && dimension != null) {
            graphics.flush();
            try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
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
            drawOverlay(graphics, ui, mouseX, mouseY, hoverAllowed, rendered, assignments, highlightedTaskId);
        } finally { graphics.pose().popPose(); }
    }

    boolean noSignal() {
        return isPlayerInGranitDungeon();
    }

    private void drawNoSignalOverlay(GuiGraphics graphics, ExtendedGuiGraphics ui) {
        float iconSize = 52.0f;
        float iconX = MID_X - iconSize * 0.5f;
        float iconY = MID_Y - 41.0f;
        PdaGlyphs.draw(ui, PdaGlyphs.Icon.NO_SIGNAL, iconX, iconY, iconSize, AMBER);
        Component title = Component.translatable("pda.raidpack.map.no_signal");
        float titleSize = 13.0f;
        float titleW = Minecraft.getInstance().font.width(title.getString()) * (titleSize / 9f);
        text(graphics, title, MID_X - titleW * 0.5f, MID_Y + 22.0f, PdaPalette.TEXT, titleSize);
    }

    private static boolean isPlayerInGranitDungeon() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null
                && mc.level.dimension().equals(Level.OVERWORLD)
                && com.raidpack.extraction.granit.GranitDungeonLayout.isInsideDungeon(
                        mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private void drawBackgroundGrid(ExtendedGuiGraphics ui) {
        ui.setColor(0xFF0B100E);
        ui.fillRoundRect(LEFT, TOP, RIGHT, BOTTOM, 0);
        drawGridLines(ui, 0xFF131B17, 0.35f);
    }

    private void drawTacticalGrid(ExtendedGuiGraphics ui) {
        // Subtle hairline recon grid over the aerial map (keeps crisp screen-pixel thickness at every zoom).
        drawGridLines(ui, 0x16E8ECEA, 0.30f);
    }

    private void drawGridLines(ExtendedGuiGraphics ui, int color, float halfThickness) {
        double scale = projection.scale();
        int step = scale < 0.5 ? 256 : scale < 1.2 ? 128 : 64;
        double minX = projection.centerX() - WIDTH * 0.5 / scale;
        double maxX = projection.centerX() + WIDTH * 0.5 / scale;
        double minZ = projection.centerZ() - HEIGHT * 0.5 / scale;
        double maxZ = projection.centerZ() + HEIGHT * 0.5 / scale;
        ui.setColor(color);
        double firstX = Math.floor(minX / step) * step;
        for (double wx = firstX; wx <= maxX; wx += step) {
            float sx = screenX(wx);
            if (sx > LEFT && sx < RIGHT) ui.fillRoundRect(sx - halfThickness, TOP, sx + halfThickness, BOTTOM, 0);
        }
        double firstZ = Math.floor(minZ / step) * step;
        for (double wz = firstZ; wz <= maxZ; wz += step) {
            float sy = screenY(wz);
            if (sy > TOP && sy < BOTTOM) ui.fillRoundRect(LEFT, sy - halfThickness, RIGHT, sy + halfThickness, 0);
        }
    }

    private void drawOverlay(GuiGraphics graphics, ExtendedGuiGraphics ui,
                             double mouseX, double mouseY, boolean hoverAllowed, boolean rendered,
                             PdaEventMap.Bounds assignments, String highlightedTaskId) {
        boolean interactiveHover = hoverAllowed && !dragging;
        events.beginFrame(assignments);
        if (rendered) {
            drawTacticalGrid(ui);
        } else {
            String key = failed ? "pda.raidpack.map.failed" : "pda.raidpack.journal.map_unavailable";
            text(graphics, Component.translatable(key), LEFT + 16, TOP + 52, GlassTheme.MUTED, 8.5f);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        double playerX = mc.player.getX(), playerZ = mc.player.getZ();
        String dimensionId = mc.level.dimension().location().toString();
        for (var marker : MapMarkerClient.markers(dimensionId)) {
            if (!events.drawMark(graphics, ui, marker, screenX(marker.x()), screenY(marker.z()), projection.scale())) {
                marker(ui, marker.x(), marker.z(), marker.radius(), PdaGlyphs.Icon.TARGET,
                        false, Component.literal(MapMarkerClient.displayLabel(marker)), mouseX, mouseY, interactiveHover, playerX, playerZ);
            }
        }
        for (TaskSnapshot task : PdaClient.activeTasks()) {
            if (task.taskId().isBlank()) continue;
            QuestMapStyle style = QuestMapStyle.of(task);
            boolean highlighted = highlightedTaskId != null && highlightedTaskId.equals(task.taskId());
            for (int i = 0; i < task.points().size(); i++) {
                PointView point = task.points().get(i);
                float x = screenX(point.x()), y = screenY(point.z());
                float badgeRadius = QuestMapStyle.DISPLAY_SIZE / 2f;
                if (!markerArea(ui, x, y, task.targetRadius(), badgeRadius, style.color())) continue;
                events.reservePoint(x, y, badgeRadius);
                boolean hovered = interactiveHover && Math.hypot(mouseX - x, mouseY - y) <= badgeRadius + 2;
                if (highlighted || hovered) {
                    ui.setColor(withAlpha(style.color(), highlighted ? 48 : 34));
                    ui.fillCircle(x, y, badgeRadius + 5);
                    ui.setColor(highlighted ? AMBER_BRIGHT : withAlpha(style.color(), 225));
                    ui.setStrokeWidth(highlighted ? 1.4f : 1.0f);
                    ui.strokeCircle(x, y, badgeRadius + 2.5f);
                    ui.setStrokeWidth(1f);
                }
                style.drawIcon(graphics, x, y);
                if (hovered) {
                    hoveredMarker = new HoveredMarker(x, y, badgeRadius,
                            Component.literal(style.label(task, i)),
                            distanceMeters(playerX, playerZ, point.x(), point.z()),
                            0xFF000000 | style.color());
                }
            }
        }
        var raid = RaidHudClient.snapshot();
        for (var region : ZoneRegionClientCache.getRegions()) {
            if (!region.dimensionId().equals(dimensionId)) continue;
            boolean exit = region.type().equals("extraction") && raid.active()
                    && raid.activeExits().contains(region.id());
            boolean lockedExit = region.type().equals("extraction") && raid.active()
                    && raid.lockedExits().contains(region.id());
            if (!exit && !lockedExit && !region.type().equals("safe")) continue;
            marker(ui, (region.min().getX() + region.max().getX()) * .5,
                    (region.min().getZ() + region.max().getZ()) * .5, 0,
                    exit || lockedExit ? PdaGlyphs.Icon.EVACUATION : PdaGlyphs.Icon.FURNITURE,
                    lockedExit,
                    Component.translatable(exit ? "pda.raidpack.map.exit"
                            : lockedExit ? "pda.raidpack.map.exit_locked"
                            : "pda.raidpack.map.safe"),
                    mouseX, mouseY, interactiveHover, playerX, playerZ);
        }
        var intel = RaidIntelClient.snapshot();
        if (intel.dimension().equals(dimensionId)) {
            for (var cache : intel.caches()) {
                if (!cache.found() && cache.radius() > 0) {
                    marker(ui, cache.x(), cache.z(), cache.radius(), PdaGlyphs.Icon.CRATE,
                            false, Component.translatable("ui.raidpack.intel.map_label", cache.level()),
                            mouseX, mouseY, interactiveHover, playerX, playerZ);
                }
            }
        }
        var shipment = HideoutClient.delivery();
        if (shipment.active() && shipment.dimension().equals(dimensionId)) {
            marker(ui, shipment.pos().getX(), shipment.pos().getZ(), 24,
                    PdaGlyphs.Icon.CRATE, false,
                    Component.translatable("pda.raidpack.map.shipment"),
                    mouseX, mouseY, interactiveHover, playerX, playerZ);
        }
        float x = screenX(playerX), y = screenY(playerZ);
        if (x >= LEFT && x < RIGHT && y >= TOP && y < BOTTOM) {
            events.reservePoint(x, y, 16);
            boolean hovered = interactiveHover && Math.hypot(mouseX - x, mouseY - y) <= 15;
            ui.setColor(0x26D6BD8C);
            ui.fillCircle(x, y, 17);
            ui.setColor(0xF20D1411);
            ui.fillCircle(x, y, 13);
            ui.setColor(hovered ? AMBER_BRIGHT : AMBER);
            ui.setStrokeWidth(1.15f);
            ui.strokeCircle(x, y, 13);
            ui.setStrokeWidth(1f);
            ui.pose().pushPose();
            try {
                ui.pose().translate(x, y, 0);
                // The pointer starts north; yaw 0 faces south on the north-up map.
                ui.pose().mulPose(Axis.ZP.rotationDegrees(mc.player.getYRot() + 180));
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.NAVIGATION, -10, -10, 20, 0xFFF0EEE6);
            } finally { ui.pose().popPose(); }
            if (hovered) {
                hoveredMarker = new HoveredMarker(x, y, 14,
                        Component.translatable("pda.raidpack.map.player"), -1, AMBER);
            }
        }
        events.drawCards(graphics, ui, mouseX, mouseY, interactiveHover);
        if (interactiveHover && hoveredMarker != null && !events.blocksHover(mouseX, mouseY)) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 1);
            try {
                drawMarkerTooltip(graphics, ui, hoveredMarker);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    private void marker(ExtendedGuiGraphics ui, double worldX, double worldZ,
                        int radius, PdaGlyphs.Icon icon, boolean locked, Component label,
                        double mouseX, double mouseY, boolean hoverAllowed,
                        double playerX, double playerZ) {
        float x = screenX(worldX), y = screenY(worldZ);
        boolean exit = icon == PdaGlyphs.Icon.EVACUATION;
        float badgeRadius = exit ? 15 : 11.5f;
        if (!markerArea(ui, x, y, radius, badgeRadius, AMBER)) return;
        events.reservePoint(x, y, badgeRadius);
        boolean hovered = hoverAllowed && Math.hypot(mouseX - x, mouseY - y) <= badgeRadius + 2;
        if (exit) {
            ui.setColor(hovered ? 0xF51A241F : 0xF2111815);
            ui.fillRoundRect(x - 15, y - 15, x + 15, y + 15, 5);
            ui.setColor(locked ? (hovered ? EXIT_LOCKED_BRIGHT : EXIT_LOCKED)
                    : (hovered ? 0xFFF2DFB0 : AMBER));
            ui.setStrokeWidth(1.1f);
            ui.strokeRoundRect(x - 15, y - 15, x + 15, y + 15, 5);
            ui.setStrokeWidth(1f);
        } else {
            ui.setColor(hovered ? 0xF51A241F : 0xF2111815);
            ui.fillCircle(x, y, badgeRadius);
            ui.setColor(hovered ? AMBER_BRIGHT : 0xB08E7B57);
            ui.setStrokeWidth(.9f);
            ui.strokeCircle(x, y, badgeRadius);
            ui.setStrokeWidth(1f);
        }
        float glyphSize = exit ? 20 : 14;
        int glyphColor = locked ? (hovered ? EXIT_LOCKED_BRIGHT : EXIT_LOCKED)
                : (hovered ? AMBER_BRIGHT : AMBER);
        PdaGlyphs.draw(ui, icon, x - glyphSize / 2, y - glyphSize / 2, glyphSize, glyphColor);
        if (hovered) {
            hoveredMarker = new HoveredMarker(x, y, badgeRadius, label,
                    distanceMeters(playerX, playerZ, worldX, worldZ),
                    locked ? EXIT_LOCKED_ACCENT : AMBER);
        }
    }

    private boolean markerArea(ExtendedGuiGraphics ui, float x, float y, int radius, float badgeRadius, int color) {
        float r = (float) (radius * projection.scale());
        if (x + Math.max(badgeRadius, r) < LEFT || x - Math.max(badgeRadius, r) > RIGHT
                || y + Math.max(badgeRadius, r) < TOP || y - Math.max(badgeRadius, r) > BOTTOM) return false;
        if (r > 0) {
            ui.setColor(withAlpha(color, 34));
            ui.fillCircle(x, y, r);
            ui.setColor(withAlpha(color, 175));
            ui.setStrokeWidth(.9f);
            ui.strokeCircle(x, y, r);
            ui.setStrokeWidth(1f);
        }
        return x >= LEFT && x < RIGHT && y >= TOP && y < BOTTOM;
    }

    private static void drawMarkerTooltip(GuiGraphics graphics, ExtendedGuiGraphics ui, HoveredMarker marker) {
        Font font = Minecraft.getInstance().font;
        String label = marker.label.getString();
        String dist = marker.distanceMeters >= 0
                ? " · " + Component.translatable("pda.raidpack.map.scale", marker.distanceMeters).getString()
                : "";
        float size = 8f;
        float labelW = font.width(label) * (size / 9f);
        float distW = dist.isEmpty() ? 0 : font.width(dist) * (size / 9f);
        float width = labelW + distW + 16;
        float height = 20;
        float left = Mth.clamp(marker.x - width * 0.5f, LEFT + 12, RIGHT - 12 - width);
        float top = marker.y - marker.radius - height - 7;
        if (top < TOP + 42) top = Math.min(BOTTOM - 44 - height, marker.y + marker.radius + 7);
        ui.setColor(0xF40D1411);
        ui.fillRoundRect(left, top, left + width, top + height, 4);
        ui.setColor(withAlpha(marker.accent, 190));
        ui.setStrokeWidth(.7f);
        ui.strokeRoundRect(left + .5f, top + .5f, left + width - .5f, top + height - .5f, 4);
        ui.setStrokeWidth(1f);
        float textY = top + (height - size) * 0.5f;
        text(graphics, Component.literal(label), left + 8, textY, 0xFFF0EEE6, size);
        if (!dist.isEmpty()) {
            text(graphics, Component.literal(dist), left + 8 + labelW, textY, AMBER, size);
        }
    }

    private static int distanceMeters(double ax, double az, double bx, double bz) {
        return (int) Math.round(Math.hypot(bx - ax, bz - az));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0xFFFFFF) | (alpha << 24);
    }

    boolean failed() { return failed; }
    boolean canZoomIn() { return viewport.canZoomIn(); }
    boolean canZoomOut() { return viewport.canZoomOut(); }
    int scaleBlocks() {
        double scale = projection == null ? viewport.scale() : projection.scale();
        return scale < .5 ? 200 : scale < 1 ? 100 : scale < 2 ? 50 : 25;
    }
    float scaleLengthPx() {
        double scale = projection == null ? viewport.scale() : projection.scale();
        return (float) (scaleBlocks() * scale);
    }

    double pointerWorldX(double mouseX, boolean overMap) {
        if (!overMap || projection == null) return viewport.centerX();
        return projection.centerX() + (mouseX - MID_X) / projection.scale();
    }

    double pointerWorldZ(double mouseY, boolean overMap) {
        if (!overMap || projection == null) return viewport.centerZ();
        return projection.centerZ() + (mouseY - MID_Y) / projection.scale();
    }

    boolean following() { return following; }

    boolean clickEvent(double x, double y) { return events.click(x, y); }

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
            if (terrain instanceof PdaAtlasTerrain atlasTerrain) {
                PdaMapAtlas.Sector active = atlasTerrain.activeSector();
                if (active != null) {
                    PdaMapAtlas.Bounds clamp = active.panClampBounds();
                    viewport.clamp(clamp.minX(), clamp.maxX(), clamp.minZ(), clamp.maxZ());
                }
            }
        }
        dragX = x;
        dragY = y;
    }

    void stopDrag() { dragging = false; }
    private float screenX(double x) { return MID_X + (float) ((x - projection.centerX()) * projection.scale()); }
    private float screenY(double z) { return MID_Y + (float) ((z - projection.centerZ()) * projection.scale()); }

    private static void text(GuiGraphics graphics, Component text, float x, float y, int color, float size) {
        graphics.pose().pushPose();
        float scale = size / 9f;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(Minecraft.getInstance().font, text.getString(), 0, 0, color, false);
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

