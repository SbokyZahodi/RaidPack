package com.raidpack.client;

import com.raidpack.network.DeleteZoneObjectPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.RequestZoneEditorDataPacket;
import com.raidpack.network.SaveZoneObjectPacket;
import com.raidpack.region.ZoneMarker;
import com.raidpack.region.ZonePoint;
import com.raidpack.region.ZoneRegion;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Native Project Y authoring workspace; it does not depend on JourneyMap. */
public final class ZoneEditorScreen extends Screen {
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");

    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final int LEFT_WIDTH = 226;
    private static final int RIGHT_WIDTH = 292;
    private static final int TOP_BAR = 58;
    private static final int BOTTOM_BAR = 28;
    private static final int LIST_TOP = 188;
    private static final int ROW_HEIGHT = 24;

    // GLASS: dev workspace in the same dark glass material, amber kept.
    private static final int COLOR_BACKGROUND = GlassTheme.EDITOR_BACKGROUND;
    private static final int COLOR_TOP = GlassTheme.EDITOR_TOP;
    private static final int COLOR_PANEL = GlassTheme.EDITOR_PANEL;
    private static final int COLOR_PANEL_ALT = GlassTheme.EDITOR_PANEL_ALT;
    private static final int COLOR_MAP = GlassTheme.EDITOR_MAP;
    private static final int COLOR_GRID = 0x442D424D;
    private static final int COLOR_GRID_MAJOR = 0x663E5662;
    private static final int COLOR_TEXT = 0xFFF1F2ED;
    private static final int COLOR_MUTED = 0xFF9EABB0;
    private static final int COLOR_DIM = 0xFF66767E;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_DARK = 0xFF805B2F;

    private final Screen parent;
    private final List<ZoneRegion> regions = new ArrayList<>();
    private final List<ZonePoint> points = new ArrayList<>();
    private final List<ZoneMarker> markers = new ArrayList<>();

    private EditBox searchBox;
    private EditBox idBox;
    private EditBox typeBox;
    private EditBox labelBox;
    private EditBox x1Box;
    private EditBox y1Box;
    private EditBox z1Box;
    private EditBox x2Box;
    private EditBox y2Box;
    private EditBox z2Box;
    private EditBox radiusBox;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;

    private Tool tool = Tool.SELECT;
    private ObjectKind selectedKind;
    private String selectedId;
    private BlockPos draftFirst;
    private BlockPos draftSecond;
    private final List<BlockPos> draftPolygon = new ArrayList<>();
    private double centerX;
    private double centerZ;
    private float zoom = 0.45F;
    private boolean panning;
    private double lastMouseX;
    private double lastMouseY;
    private String status = "";

    public ZoneEditorScreen(Screen parent) {
        super(Component.translatable("g1.zone_editor.title"));
        this.parent = parent;
        status = tr("g1.zone_editor.loading");
        if (Minecraft.getInstance().player != null) {
            centerX = Minecraft.getInstance().player.getX();
            centerZ = Minecraft.getInstance().player.getZ();
        }
    }

    private static String tr(String key, Object... args) { return I18n.get(key, args); }

    @Override
    protected void init() {
        updateLayout();
        int inspectorLeft = DESIGN_WIDTH - RIGHT_WIDTH;

        searchBox = addField(12, 158, LEFT_WIDTH - 24, 20, tr("g1.zone_editor.search_objects"));
        idBox = addField(inspectorLeft + 16, 112, RIGHT_WIDTH - 32, 20, tr("g1.zone_editor.id_object"));
        typeBox = addField(inspectorLeft + 16, 162, RIGHT_WIDTH - 32, 20, tr("g1.zone_editor.type_hint"));
        labelBox = addField(inspectorLeft + 16, 212, RIGHT_WIDTH - 32, 20, tr("g1.zone_editor.label_hint"));

        int coordinateWidth = 74;
        x1Box = addField(inspectorLeft + 16, 282, coordinateWidth, 20, "X");
        y1Box = addField(inspectorLeft + 104, 282, coordinateWidth, 20, "Y");
        z1Box = addField(inspectorLeft + 192, 282, coordinateWidth, 20, "Z");
        x2Box = addField(inspectorLeft + 16, 332, coordinateWidth, 20, "X2");
        y2Box = addField(inspectorLeft + 104, 332, coordinateWidth, 20, "Y2");
        z2Box = addField(inspectorLeft + 192, 332, coordinateWidth, 20, "Z2");
        radiusBox = addField(inspectorLeft + 16, 382, coordinateWidth, 20, tr("g1.zone_editor.radius_hint"));

        searchBox.setMaxLength(48);
        idBox.setMaxLength(32);
        typeBox.setMaxLength(ZoneRegion.MAX_TYPE_LENGTH);
        labelBox.setMaxLength(96);
        for (EditBox box : List.of(x1Box, y1Box, z1Box, x2Box, y2Box, z2Box, radiusBox)) {
            box.setMaxLength(12);
        }

        updateEditorState();
        ModNetworking.sendToServer(new RequestZoneEditorDataPacket());
    }

    private EditBox addField(int x, int y, int fieldWidth, int fieldHeight, String hint) {
        return addRenderableWidget(new EditBox(font, widgetX(x), widgetY(y),
                widgetSize(fieldWidth), widgetSize(fieldHeight), Component.literal(hint)));
    }

    public void applyServerData(List<ZoneRegion> serverRegions, List<ZonePoint> serverPoints,
                                List<ZoneMarker> serverMarkers) {
        regions.clear();
        regions.addAll(serverRegions);
        points.clear();
        points.addAll(serverPoints);
        markers.clear();
        markers.addAll(serverMarkers);
        status = tr("g1.zone_editor.synced", regions.size() + points.size() + markers.size());
        updateEditorState();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        graphics.fill(0, 0, width, height, COLOR_BACKGROUND);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawWorkspace(graphics, modern,
                    (int) Math.round(toDesignX(mouseX)), (int) Math.round(toDesignY(mouseY)));
        } finally {
            graphics.pose().popPose();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawWorkspace(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int inspectorLeft = DESIGN_WIDTH - RIGHT_WIDTH;
        int mapLeft = LEFT_WIDTH;
        int mapTop = TOP_BAR;
        int mapRight = inspectorLeft;
        int mapBottom = DESIGN_HEIGHT - BOTTOM_BAR;

        graphics.fill(0, 0, DESIGN_WIDTH, TOP_BAR, COLOR_TOP);
        graphics.fill(0, TOP_BAR, LEFT_WIDTH, mapBottom, COLOR_PANEL);
        graphics.fill(inspectorLeft, TOP_BAR, DESIGN_WIDTH, mapBottom, COLOR_PANEL);
        graphics.fill(mapLeft, mapTop, mapRight, mapBottom, COLOR_MAP);

        drawPanel(modern, 8, 6, LEFT_WIDTH - 6, mapBottom - 6, COLOR_PANEL, 8.0F);
        drawPanel(modern, mapLeft + 6, mapTop + 6, mapRight - 6, mapBottom - 6, COLOR_MAP, 8.0F);
        drawPanel(modern, inspectorLeft + 6, TOP_BAR + 6, DESIGN_WIDTH - 8, mapBottom - 6,
                COLOR_PANEL, 8.0F);

        drawHeader(graphics);
        drawMap(graphics, mapLeft, mapTop, mapRight, mapBottom, mouseX, mouseY);
        drawSidebar(graphics, mouseX, mouseY);
        drawInspector(graphics, inspectorLeft);
        drawControls(graphics, modern, mouseX, mouseY, inspectorLeft, mapBottom);
        graphics.fill(0, mapBottom, DESIGN_WIDTH, DESIGN_HEIGHT, COLOR_TOP);
        drawFooter(graphics, mapLeft, mapBottom);
    }

    private void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                           int color, float radius) {
        roundRect(modern, left, top, right, bottom, color, radius);
    }

    private void drawControls(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              int mouseX, int mouseY, int inspectorLeft, int mapBottom) {
        drawControlButton(graphics, modern, tr("g1.zone_editor.new_region"), 12, 76, LEFT_WIDTH - 24, 22,
                true, selectedKind == ObjectKind.REGION && selectedId == null,
                mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.new_point"), 12, 104, LEFT_WIDTH - 24, 22,
                true, selectedKind == ObjectKind.POINT && selectedId == null,
                mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.new_marker"), 12, 132, LEFT_WIDTH - 24, 22,
                true, selectedKind == ObjectKind.MARKER && selectedId == null,
                mouseX, mouseY);

        drawControlButton(graphics, modern, tr("g1.zone_editor.center_player"), 244, 18, 110, 24,
                true, false, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.region"), 360, 18, 76, 24,
                true, tool == Tool.REGION, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.point"), 442, 18, 66, 24,
                true, tool == Tool.POINT, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.marker"), 514, 18, 66, 24,
                true, tool == Tool.MARKER, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.save"), DESIGN_WIDTH - 210, 18, 86, 24,
                selectedKind != null, false, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.close"), DESIGN_WIDTH - 112, 18, 96, 24,
                true, false, mouseX, mouseY);

        int actionTop = mapBottom - 28;
        drawControlButton(graphics, modern, tr("g1.zone_editor.delete"), inspectorLeft + 16, actionTop, 110, 24,
                selectedKind != null && selectedId != null, false, mouseX, mouseY);
        drawControlButton(graphics, modern, tr("g1.zone_editor.reset_draft"), inspectorLeft + 138, actionTop,
                RIGHT_WIDTH - 154, 24, true, false, mouseX, mouseY);
    }

    private void drawControlButton(GuiGraphics graphics, ExtendedGuiGraphics modern, String label,
                                   int x, int y, int buttonWidth, int buttonHeight, boolean enabled,
                                   boolean selected, int mouseX, int mouseY) {
        boolean hovered = enabled && inside(mouseX, mouseY, x, y, x + buttonWidth, y + buttonHeight);
        int background = !enabled ? 0xB3202A30
                : selected ? 0xB35A432A
                : hovered ? 0xB3354650
                : 0xB327333A;
        drawPanel(modern, x, y, x + buttonWidth, y + buttonHeight, background, 5.0F);
        int accent = !enabled ? 0xFF273239 : selected ? COLOR_ACCENT : hovered ? 0xFF73858D : 0xFF3B4A52;
        modern.setColor(accent);
        modern.fillRoundRect(x + 5, y + buttonHeight - 3, x + buttonWidth - 5,
                y + buttonHeight - 1, 1.5F);
        int textWidth = font.width(label);
        drawText(graphics, label, x + Math.max(5, (buttonWidth - textWidth) / 2),
                y + Math.max(3, (buttonHeight - font.lineHeight) / 2),
                enabled ? COLOR_TEXT : COLOR_DIM);
    }

    private void drawHeader(GuiGraphics graphics) {
        drawText(graphics, tr("g1.zone_editor.header"), 16, 12, COLOR_TEXT);
        drawText(graphics, currentDimensionLabel(), 16, 31, COLOR_MUTED);
        drawText(graphics, tr("g1.zone_editor.tools_hint"), 598, 26, COLOR_DIM);
    }

    private void drawSidebar(GuiGraphics graphics, int mouseX, int mouseY) {
        drawText(graphics, tr("g1.zone_editor.objects_label"), 16, 64, COLOR_TEXT);
        drawText(graphics, objectCountLabel(), LEFT_WIDTH - 82, 64, COLOR_DIM);
        drawText(graphics, tr("g1.zone_editor.filter_label"), 12, 150, COLOR_DIM);
        drawText(graphics, tr("g1.zone_editor.kinds_label"), 12, 178, COLOR_MUTED);

        List<ObjectRef> entries = filteredEntries();
        for (int index = 0; index < entries.size(); index++) {
            int rowTop = LIST_TOP + index * ROW_HEIGHT;
            if (rowTop + ROW_HEIGHT > DESIGN_HEIGHT - BOTTOM_BAR) {
                break;
            }
            ObjectRef entry = entries.get(index);
            boolean selected = entry.kind == selectedKind
                    && entry.id.equalsIgnoreCase(selectedId == null ? "" : selectedId);
            boolean hovered = mouseX >= 8 && mouseX < LEFT_WIDTH - 8
                    && mouseY >= rowTop && mouseY < rowTop + ROW_HEIGHT;
            int background = selected ? 0xFF394752 : hovered ? COLOR_PANEL_ALT : 0x00111111;
            if (background != 0) {
                graphics.fill(8, rowTop, LEFT_WIDTH - 8, rowTop + ROW_HEIGHT - 2, background);
            }
            graphics.fill(12, rowTop + 7, 16, rowTop + 15, colorFor(entry.type));
            drawText(graphics, trim(entry.label(), 23), 23, rowTop + 5,
                    selected ? COLOR_TEXT : COLOR_MUTED);
            drawText(graphics, entry.kind.shortLabel, LEFT_WIDTH - 53, rowTop + 5, COLOR_DIM);
        }
        if (entries.isEmpty()) {
            drawText(graphics, tr("g1.zone_editor.no_objects"), 16, LIST_TOP + 8, COLOR_DIM);
        }
    }

    private void drawMap(GuiGraphics graphics, int left, int top, int right, int bottom,
                         int mouseX, int mouseY) {
        double mapWidth = right - left;
        double mapHeight = bottom - top;
        int gridBlocks = gridStep();
        int firstX = (int) Math.floor((centerX - mapWidth / (2.0 * zoom)) / gridBlocks) * gridBlocks;
        int firstZ = (int) Math.floor((centerZ - mapHeight / (2.0 * zoom)) / gridBlocks) * gridBlocks;

        for (int worldX = firstX; ; worldX += gridBlocks) {
            int screenX = worldToScreenX(worldX, left, right);
            if (screenX > right) break;
            if (screenX >= left) {
                boolean major = Math.floorMod(worldX, 256) == 0;
                graphics.fill(screenX, top, screenX + 1, bottom, major ? COLOR_GRID_MAJOR : COLOR_GRID);
            }
        }
        for (int worldZ = firstZ; ; worldZ += gridBlocks) {
            int screenZ = worldToScreenZ(worldZ, top, bottom);
            if (screenZ > bottom) break;
            if (screenZ >= top) {
                boolean major = Math.floorMod(worldZ, 256) == 0;
                graphics.fill(left, screenZ, right, screenZ + 1, major ? COLOR_GRID_MAJOR : COLOR_GRID);
            }
        }

        drawAxes(graphics, left, top, right, bottom);
        String hoveredCoordinates = mapCoordinatesAt(mouseX, mouseY, left, top, right, bottom);
        if (!hoveredCoordinates.isEmpty()) {
            drawText(graphics, hoveredCoordinates, left + 12, top + 10, COLOR_MUTED);
        }

        for (ZoneRegion region : regions) {
            if (isCurrentDimension(region.dimensionId())) {
                drawRegion(graphics, region, left, top, right, bottom,
                        region.id().equalsIgnoreCase(selectedId) && selectedKind == ObjectKind.REGION);
            }
        }
        for (ZonePoint point : points) {
            if (isCurrentDimension(point.dimensionId())) {
                drawPoint(graphics, point, left, top, right, bottom,
                        point.id().equalsIgnoreCase(selectedId) && selectedKind == ObjectKind.POINT);
            }
        }
        for (ZoneMarker marker : markers) {
            if (isCurrentDimension(marker.dimensionId())) {
                drawMarker(graphics, marker, left, top, right, bottom,
                        marker.id().equalsIgnoreCase(selectedId) && selectedKind == ObjectKind.MARKER);
            }
        }
        drawDraft(graphics, left, top, right, bottom);
        drawText(graphics, tr("g1.zone_editor.scale", String.format(Locale.ROOT, "%.2fx", zoom)),
                right - 96, bottom - 18, COLOR_DIM);
    }

    private void drawAxes(GuiGraphics graphics, int left, int top, int right, int bottom) {
        int axisX = worldToScreenX(0, left, right);
        int axisZ = worldToScreenZ(0, top, bottom);
        if (axisX >= left && axisX <= right) graphics.fill(axisX, top, axisX + 2, bottom, 0x997F5540);
        if (axisZ >= top && axisZ <= bottom) graphics.fill(left, axisZ, right, axisZ + 2, 0x997F5540);
    }

    private void drawRegion(GuiGraphics graphics, ZoneRegion region, int left, int top, int right, int bottom,
                            boolean selected) {
        int minX = region.min().getX();
        int maxX = region.max().getX() + 1;
        int minZ = region.min().getZ();
        int maxZ = region.max().getZ() + 1;
        int color = colorFor(region.type());

        if (region.shape() == ZoneRegion.Shape.CHUNKS && region.chunks().size() <= 240) {
            for (long chunkKey : region.chunks()) {
                net.minecraft.world.level.ChunkPos chunk = new net.minecraft.world.level.ChunkPos(chunkKey);
                drawRectangle(graphics, chunk.getMinBlockX(), chunk.getMinBlockZ(),
                        chunk.getMaxBlockX() + 1, chunk.getMaxBlockZ() + 1,
                        left, top, right, bottom, color, selected);
            }
        } else if (region.shape() == ZoneRegion.Shape.POLYGON && region.polygon().size() >= 3) {
            drawPolygonOutline(graphics, region.polygon(), left, top, right, bottom, color, selected, true);
        } else {
            drawRectangle(graphics, minX, minZ, maxX, maxZ, left, top, right, bottom, color, selected);
        }

        int labelX = worldToScreenX(minX, left, right) + 4;
        int labelZ = worldToScreenZ(minZ, top, bottom) + 3;
        if (labelX >= left - 80 && labelX <= right && labelZ >= top - 14 && labelZ <= bottom) {
            drawText(graphics, region.id() + "  [" + region.type() + "]", labelX, labelZ,
                    selected ? COLOR_TEXT : color);
        }
    }

    private void drawRectangle(GuiGraphics graphics, int minX, int minZ, int maxX, int maxZ,
                               int left, int top, int right, int bottom, int color, boolean selected) {
        int x1 = worldToScreenX(minX, left, right);
        int z1 = worldToScreenZ(minZ, top, bottom);
        int x2 = worldToScreenX(maxX, left, right);
        int z2 = worldToScreenZ(maxZ, top, bottom);
        int fill = (selected ? 0x55 : 0x28) << 24 | (color & 0xFFFFFF);
        graphics.fill(Math.max(left, x1), Math.max(top, z1), Math.min(right, x2), Math.min(bottom, z2), fill);
        int stroke = selected ? 0xFF000000 | color : 0xB0000000 | color;
        if (x1 >= left && x1 <= right) graphics.fill(x1, Math.max(top, z1), x1 + (selected ? 2 : 1), Math.min(bottom, z2), stroke);
        if (x2 >= left && x2 <= right) graphics.fill(x2, Math.max(top, z1), x2 + (selected ? 2 : 1), Math.min(bottom, z2), stroke);
        if (z1 >= top && z1 <= bottom) graphics.fill(Math.max(left, x1), z1, Math.min(right, x2), z1 + (selected ? 2 : 1), stroke);
        if (z2 >= top && z2 <= bottom) graphics.fill(Math.max(left, x1), z2, Math.min(right, x2), z2 + (selected ? 2 : 1), stroke);
    }

    private void drawPolygonOutline(GuiGraphics graphics, List<BlockPos> polygon,
                                    int left, int top, int right, int bottom,
                                    int color, boolean selected, boolean close) {
        if (polygon.isEmpty()) return;
        int thickness = selected ? 3 : 2;
        int stroke = selected ? 0xFF000000 | color : 0xB0000000 | color;
        int edgeCount = close ? polygon.size() : Math.max(0, polygon.size() - 1);
        for (int index = 0; index < edgeCount; index++) {
            BlockPos first = polygon.get(index);
            BlockPos second = polygon.get((index + 1) % polygon.size());
            double x1 = worldToScreenX(first.getX() + 0.5D, left, right);
            double z1 = worldToScreenZ(first.getZ() + 0.5D, top, bottom);
            double x2 = worldToScreenX(second.getX() + 0.5D, left, right);
            double z2 = worldToScreenZ(second.getZ() + 0.5D, top, bottom);
            double length = Math.hypot(x2 - x1, z2 - z1);
            graphics.pose().pushPose();
            graphics.pose().translate(x1, z1, 0.0D);
            graphics.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(z2 - z1, x2 - x1)));
            graphics.fill(0, -thickness / 2, Math.max(1, (int) Math.ceil(length)),
                    (thickness + 1) / 2, stroke);
            graphics.pose().popPose();
        }
        for (BlockPos vertex : polygon) {
            int x = worldToScreenX(vertex.getX() + 0.5D, left, right);
            int z = worldToScreenZ(vertex.getZ() + 0.5D, top, bottom);
            graphics.fill(x - 2, z - 2, x + 3, z + 3, selected ? COLOR_TEXT : color);
        }
    }

    private void drawPoint(GuiGraphics graphics, ZonePoint point, int left, int top, int right, int bottom,
                           boolean selected) {
        int x = worldToScreenX(point.position().getX(), left, right);
        int z = worldToScreenZ(point.position().getZ(), top, bottom);
        int color = colorFor(point.type());
        int size = selected ? 6 : 4;
        graphics.fill(x - size, z - 1, x + size + 1, z + 2, color | 0xFF000000);
        graphics.fill(x - 1, z - size, x + 2, z + size + 1, color | 0xFF000000);
        if (selected) graphics.fill(x - 2, z - 2, x + 3, z + 3, COLOR_TEXT);
        if (x >= left - 90 && x <= right && z >= top - 16 && z <= bottom) {
            drawText(graphics, point.id() + "  [" + point.type() + "]", x + 7, z - 5,
                    selected ? COLOR_TEXT : color);
        }
    }

    private void drawMarker(GuiGraphics graphics, ZoneMarker marker, int left, int top, int right, int bottom,
                            boolean selected) {
        int x = worldToScreenX(marker.position().getX(), left, right);
        int z = worldToScreenZ(marker.position().getZ(), top, bottom);
        int color = colorFor(marker.type());
        int size = selected ? 6 : 5;
        graphics.fill(x - size, z - 1, x + size + 1, z + 2, color | 0xFF000000);
        graphics.fill(x - 1, z - size, x + 2, z + size + 1, color | 0xFF000000);
        graphics.fill(x - 2, z - 2, x + 3, z + 3, selected ? COLOR_TEXT : color);
        if (x >= left - 100 && x <= right && z >= top - 16 && z <= bottom) {
            drawText(graphics, marker.label(), x + 8, z - 5, selected ? COLOR_TEXT : color);
        }
    }

    private void drawDraft(GuiGraphics graphics, int left, int top, int right, int bottom) {
        if (selectedKind == ObjectKind.REGION && selectedId == null && !draftPolygon.isEmpty()) {
            drawPolygonOutline(graphics, draftPolygon, left, top, right, bottom,
                    COLOR_ACCENT, true, draftPolygon.size() >= 3 && tool == Tool.SELECT);
            drawText(graphics, tr("g1.zone_editor.draft_vertices", draftPolygon.size()), left + 12, bottom - 18, COLOR_ACCENT);
            return;
        }
        if (draftFirst == null) return;
        int color = colorFor(typeBox == null ? "safe" : typeBox.getValue());
        if (selectedKind == ObjectKind.REGION && draftSecond != null) {
            int minX = Math.min(draftFirst.getX(), draftSecond.getX());
            int maxX = Math.max(draftFirst.getX(), draftSecond.getX()) + 1;
            int minZ = Math.min(draftFirst.getZ(), draftSecond.getZ());
            int maxZ = Math.max(draftFirst.getZ(), draftSecond.getZ()) + 1;
            drawRectangle(graphics, minX, minZ, maxX, maxZ, left, top, right, bottom, color, true);
        } else {
            int x = worldToScreenX(draftFirst.getX(), left, right);
            int z = worldToScreenZ(draftFirst.getZ(), top, bottom);
            graphics.fill(x - 8, z - 1, x + 9, z + 2, COLOR_ACCENT);
            graphics.fill(x - 1, z - 8, x + 2, z + 9, COLOR_ACCENT);
        }
        drawText(graphics, tr("g1.zone_editor.draft_label"), left + 12, bottom - 18, COLOR_ACCENT);
    }

    private void drawInspector(GuiGraphics graphics, int inspectorLeft) {
        drawText(graphics, tr("g1.zone_editor.inspector"), inspectorLeft + 16, 64, COLOR_TEXT);
        drawText(graphics, selectedKind == null ? tr("g1.zone_editor.nothing_selected") : selectedKind.displayName(),
                inspectorLeft + 16, 83, selectedKind == null ? COLOR_DIM : COLOR_ACCENT);
        drawText(graphics, "ID", inspectorLeft + 16, 103, COLOR_DIM);
        drawText(graphics, tr("g1.zone_editor.type_label"), inspectorLeft + 16, 153, COLOR_DIM);
        drawText(graphics, tr("g1.zone_editor.label_description"), inspectorLeft + 16, 203, COLOR_DIM);
        drawText(graphics, tr("g1.zone_editor.bounds_vertices"), inspectorLeft + 16, 263, COLOR_MUTED);
        drawText(graphics, tr("g1.zone_editor.zone_contour"), inspectorLeft + 16, 313, COLOR_MUTED);
        drawText(graphics, tr("g1.zone_editor.radius_point"), inspectorLeft + 16, 363, COLOR_MUTED);
        drawText(graphics, tr("g1.zone_editor.fields_on_save"), inspectorLeft + 16, 428, COLOR_DIM);
        drawText(graphics, selectedKind == null
                ? tr("g1.zone_editor.create_or_select")
                : tr("g1.zone_editor.left_click_hint"), inspectorLeft + 16, 454, COLOR_MUTED);
        drawText(graphics, tr("g1.zone_editor.right_click_cancel"), inspectorLeft + 16, 472, COLOR_DIM);
        idBox.setEditable(selectedId == null);
    }

    private void drawFooter(GuiGraphics graphics, int mapLeft, int mapBottom) {
        String toolLabel = switch (tool) {
            case SELECT -> tr("g1.zone_editor.tool_select");
            case REGION -> tr("g1.zone_editor.tool_region");
            case POINT -> tr("g1.zone_editor.tool_point");
            case MARKER -> tr("g1.zone_editor.tool_marker");
        };
        drawText(graphics, tr("g1.zone_editor.tool", toolLabel), mapLeft + 14, mapBottom + 9, COLOR_ACCENT);
        drawText(graphics, trim(status, 32), mapLeft + 210, mapBottom + 9, COLOR_MUTED);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        int inspectorLeft = DESIGN_WIDTH - RIGHT_WIDTH;
        int mapTop = TOP_BAR;
        int mapBottom = DESIGN_HEIGHT - BOTTOM_BAR;

        if (button == 0 && handleControlClick(designMouseX, designMouseY, inspectorLeft, mapBottom)) {
            return true;
        }

        if (button == 2 && inside(designMouseX, designMouseY, LEFT_WIDTH, mapTop, inspectorLeft, mapBottom)) {
            panning = true;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            return true;
        }
        if (inside(designMouseX, designMouseY, 8, LIST_TOP, LEFT_WIDTH - 8, mapBottom)) {
            List<ObjectRef> entries = filteredEntries();
            int index = (int) ((designMouseY - LIST_TOP) / ROW_HEIGHT);
            if (index >= 0 && index < entries.size()) {
                select(entries.get(index));
                return true;
            }
        }
        if (inside(designMouseX, designMouseY, LEFT_WIDTH, mapTop, inspectorLeft, mapBottom)) {
            if (button == 1) {
                cancelTool();
                return true;
            }
            if (button == 0) {
                handleMapClick(designMouseX, designMouseY, LEFT_WIDTH, mapTop, inspectorLeft, mapBottom);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean handleControlClick(double mouseX, double mouseY, int inspectorLeft, int mapBottom) {
        if (inside(mouseX, mouseY, 12, 76, LEFT_WIDTH - 12, 98)) {
            beginNew(ObjectKind.REGION);
            return true;
        }
        if (inside(mouseX, mouseY, 12, 104, LEFT_WIDTH - 12, 126)) {
            beginNew(ObjectKind.POINT);
            return true;
        }
        if (inside(mouseX, mouseY, 12, 132, LEFT_WIDTH - 12, 154)) {
            beginNew(ObjectKind.MARKER);
            return true;
        }
        if (inside(mouseX, mouseY, 244, 18, 354, 42)) {
            centerOnPlayer();
            return true;
        }
        if (inside(mouseX, mouseY, 360, 18, 436, 42)) {
            beginNew(ObjectKind.REGION);
            return true;
        }
        if (inside(mouseX, mouseY, 442, 18, 508, 42)) {
            tool = Tool.POINT;
            status = tr("g1.zone_editor.point_tool_selected");
            return true;
        }
        if (inside(mouseX, mouseY, 514, 18, 580, 42)) {
            tool = Tool.MARKER;
            status = tr("g1.zone_editor.marker_tool_selected");
            return true;
        }
        if (inside(mouseX, mouseY, DESIGN_WIDTH - 210, 18, DESIGN_WIDTH - 124, 42)) {
            saveObject();
            return true;
        }
        if (inside(mouseX, mouseY, DESIGN_WIDTH - 112, 18, DESIGN_WIDTH - 16, 42)) {
            onClose();
            return true;
        }
        int actionTop = mapBottom - 28;
        if (inside(mouseX, mouseY, inspectorLeft + 16, actionTop,
                inspectorLeft + 126, actionTop + 24)) {
            deleteObject();
            return true;
        }
        if (inside(mouseX, mouseY, inspectorLeft + 138, actionTop,
                DESIGN_WIDTH - 16, actionTop + 24)) {
            clearDraft();
            status = tr("g1.zone_editor.draft_cleared");
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (panning) {
            centerX -= (mouseX - lastMouseX) / (zoom * layoutScale);
            centerZ -= (mouseY - lastMouseY) / (zoom * layoutScale);
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 2) {
            panning = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        int inspectorLeft = DESIGN_WIDTH - RIGHT_WIDTH;
        int mapBottom = DESIGN_HEIGHT - BOTTOM_BAR;
        if (!inside(designMouseX, designMouseY, LEFT_WIDTH, TOP_BAR, inspectorLeft, mapBottom)) {
            return super.mouseScrolled(mouseX, mouseY, scrollY);
        }
        double beforeX = screenToWorldX(designMouseX, LEFT_WIDTH, inspectorLeft);
        double beforeZ = screenToWorldZ(designMouseY, TOP_BAR, mapBottom);
        zoom = Mth.clamp(zoom + (float) scrollY * 0.08F, 0.10F, 3.0F);
        double afterX = screenToWorldX(designMouseX, LEFT_WIDTH, inspectorLeft);
        double afterZ = screenToWorldZ(designMouseY, TOP_BAR, mapBottom);
        centerX += beforeX - afterX;
        centerZ += beforeZ - afterZ;
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (tool != Tool.SELECT) cancelTool(); else onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && tool == Tool.REGION) {
            finishPolygonDraft();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            deleteObject();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_S && hasControlDown()) {
            saveObject();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_1) tool = Tool.SELECT;
        if (keyCode == GLFW.GLFW_KEY_2) tool = Tool.REGION;
        if (keyCode == GLFW.GLFW_KEY_3) tool = Tool.POINT;
        if (keyCode == GLFW.GLFW_KEY_4) tool = Tool.MARKER;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void handleMapClick(double mouseX, double mouseY, int left, int top, int right, int bottom) {
        BlockPos position = new BlockPos(
                Mth.floor(screenToWorldX(mouseX, left, right)), playerY(),
                Mth.floor(screenToWorldZ(mouseY, top, bottom)));
        switch (tool) {
            case SELECT -> {
                ObjectRef hit = hitTest(position);
                if (hit == null) status = tr("g1.zone_editor.no_object_here"); else select(hit);
            }
            case REGION -> {
                if (selectedKind != ObjectKind.REGION || selectedId != null) {
                    beginNew(ObjectKind.REGION);
                }
                if (draftPolygon.size() >= 3
                        && horizontalDistanceSquared(draftPolygon.get(0), position) <= 64L) {
                    finishPolygonDraft();
                } else if (draftPolygon.size() < 256) {
                    draftPolygon.add(position);
                    setPolygonBoundsFields();
                    status = tr("g1.zone_editor.vertex_set", draftPolygon.size(),
                            draftPolygon.size() >= 3
                                    ? tr("g1.zone_editor.vertex_close_hint")
                                    : tr("g1.zone_editor.vertex_add_hint"));
                } else {
                    status = tr("g1.zone_editor.vertex_limit");
                }
            }
            case POINT -> {
                draftFirst = position;
                draftSecond = position;
                selectedKind = ObjectKind.POINT;
                selectedId = null;
                setFirstPosition(position);
                setSecondPosition(position);
                tool = Tool.SELECT;
                status = tr("g1.zone_editor.point_placed");
            }
            case MARKER -> {
                draftFirst = position;
                draftSecond = position;
                selectedKind = ObjectKind.MARKER;
                selectedId = null;
                setFirstPosition(position);
                setSecondPosition(position);
                tool = Tool.SELECT;
                status = tr("g1.zone_editor.marker_placed");
            }
        }
        updateEditorState();
    }

    private void setPolygonBoundsFields() {
        if (draftPolygon.isEmpty()) return;
        int minX = draftPolygon.stream().mapToInt(BlockPos::getX).min().orElse(0);
        int minY = draftPolygon.stream().mapToInt(BlockPos::getY).min().orElse(playerY());
        int minZ = draftPolygon.stream().mapToInt(BlockPos::getZ).min().orElse(0);
        int maxX = draftPolygon.stream().mapToInt(BlockPos::getX).max().orElse(0);
        int maxY = draftPolygon.stream().mapToInt(BlockPos::getY).max().orElse(playerY());
        int maxZ = draftPolygon.stream().mapToInt(BlockPos::getZ).max().orElse(0);
        setPositionFields(new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ));
        draftFirst = draftPolygon.get(0);
        draftSecond = draftPolygon.get(draftPolygon.size() - 1);
    }

    private void finishPolygonDraft() {
        if (draftPolygon.size() < 3) {
            status = tr("g1.zone_editor.need_vertices");
            return;
        }
        setPolygonBoundsFields();
        tool = Tool.SELECT;
        status = tr("g1.zone_editor.contour_ready");
    }

    private void beginNew(ObjectKind kind) {
        selectedKind = kind;
        selectedId = null;
        draftFirst = null;
        draftSecond = null;
        draftPolygon.clear();
        String suffix = Integer.toString(1 + regions.size() + points.size() + markers.size());
        setField(idBox, kind.defaultId + "_" + suffix);
        setField(typeBox, kind.defaultType);
        setField(labelBox, kind == ObjectKind.MARKER ? tr("g1.zone_editor.new_marker_label") : "");
        setField(radiusBox, "2");
        clearPositionFields();
        tool = kind.tool;
        status = tr("g1.zone_editor.creating", kind.displayName(), kind.toolHint());
        updateEditorState();
    }

    private void select(ObjectRef entry) {
        selectedKind = entry.kind;
        selectedId = entry.id;
        draftFirst = null;
        draftSecond = null;
        tool = Tool.SELECT;
        switch (entry.kind) {
            case REGION -> regions.stream().filter(region -> region.id().equalsIgnoreCase(entry.id)).findFirst()
                    .ifPresent(this::loadRegion);
            case POINT -> points.stream().filter(point -> point.id().equalsIgnoreCase(entry.id)).findFirst()
                    .ifPresent(this::loadPoint);
            case MARKER -> markers.stream().filter(marker -> marker.id().equalsIgnoreCase(entry.id)).findFirst()
                    .ifPresent(this::loadMarker);
        }
        status = tr("g1.zone_editor.selected", entry.kind.displayName(), entry.id);
        updateEditorState();
    }

    private void loadRegion(ZoneRegion region) {
        setField(idBox, region.id());
        setField(typeBox, region.type());
        setField(labelBox, "");
        setPositionFields(region.min(), region.max());
        draftPolygon.clear();
        draftPolygon.addAll(region.polygon());
        setField(radiusBox, "0");
        centerX = (region.min().getX() + region.max().getX()) / 2.0;
        centerZ = (region.min().getZ() + region.max().getZ()) / 2.0;
    }

    private void loadPoint(ZonePoint point) {
        setField(idBox, point.id());
        setField(typeBox, point.type());
        setField(labelBox, "");
        setPositionFields(point.position(), point.position());
        setField(radiusBox, Integer.toString(point.radius()));
        centerX = point.position().getX();
        centerZ = point.position().getZ();
    }

    private void loadMarker(ZoneMarker marker) {
        setField(idBox, marker.id());
        setField(typeBox, marker.type());
        setField(labelBox, marker.label());
        setPositionFields(marker.position(), marker.position());
        setField(radiusBox, "0");
        centerX = marker.position().getX();
        centerZ = marker.position().getZ();
    }

    private void saveObject() {
        if (selectedKind == null) {
            status = tr("g1.zone_editor.create_or_select_first");
            return;
        }
        String id = normalize(idBox.getValue());
        String type = normalize(typeBox.getValue());
        if (!TOKEN_PATTERN.matcher(id).matches() || !ZoneRegion.isValidType(type)) {
            status = tr("g1.zone_editor.id_type_hint");
            return;
        }
        BlockPos first = readPosition(x1Box, y1Box, z1Box);
        BlockPos second = readPosition(x2Box, y2Box, z2Box);
        if (first == null || second == null) {
            status = tr("g1.zone_editor.check_coords");
            return;
        }
        if (selectedKind == ObjectKind.REGION && !draftPolygon.isEmpty() && draftPolygon.size() < 3) {
            status = tr("g1.zone_editor.contour_min_vertices");
            return;
        }
        int radius = Math.max(0, Math.min(64, parseInt(radiusBox, 2)));
        ModNetworking.sendToServer(new SaveZoneObjectPacket(
                selectedKind.packetName, id, type, labelBox.getValue().trim(), currentDimension(),
                first, selectedKind == ObjectKind.REGION ? second : first, radius,
                selectedKind == ObjectKind.REGION ? List.copyOf(draftPolygon) : List.of()));
        selectedId = id;
        draftFirst = first;
        draftSecond = selectedKind == ObjectKind.REGION ? second : first;
        status = tr("g1.zone_editor.sent_to_server", id);
        updateEditorState();
    }

    private void deleteObject() {
        if (selectedKind == null || selectedId == null) {
            status = tr("g1.zone_editor.select_saved");
            return;
        }
        ModNetworking.sendToServer(new DeleteZoneObjectPacket(selectedKind.packetName, selectedId));
        status = tr("g1.zone_editor.deletion_sent", selectedId);
        selectedId = null;
        selectedKind = null;
        clearDraft();
    }

    private void clearDraft() {
        draftFirst = null;
        draftSecond = null;
        if (selectedId == null) {
            draftPolygon.clear();
            selectedKind = null;
            clearPositionFields();
        }
        tool = Tool.SELECT;
        updateEditorState();
    }

    private void cancelTool() {
        draftFirst = null;
        draftSecond = null;
        if (selectedId == null) draftPolygon.clear();
        tool = Tool.SELECT;
        status = tr("g1.zone_editor.tool_cancelled");
        updateEditorState();
    }

    private void centerOnPlayer() {
        if (minecraft.player != null) {
            centerX = minecraft.player.getX();
            centerZ = minecraft.player.getZ();
            status = tr("g1.zone_editor.centered_player");
        }
    }

    private void updateEditorState() {
        if (idBox != null) idBox.setEditable(selectedId == null);
    }

    private ObjectRef hitTest(BlockPos position) {
        for (ZonePoint point : points) {
            if (isCurrentDimension(point.dimensionId()) && point.contains(currentDimension(), position)) {
                return new ObjectRef(ObjectKind.POINT, point.id(), point.type(), point.id());
            }
        }
        for (ZoneMarker marker : markers) {
            if (isCurrentDimension(marker.dimensionId()) && horizontalDistanceSquared(marker.position(), position) <= 100) {
                return new ObjectRef(ObjectKind.MARKER, marker.id(), marker.type(), marker.label());
            }
        }
        for (ZoneRegion region : regions) {
            if (isCurrentDimension(region.dimensionId()) && region.contains(currentDimension(), position)) {
                return new ObjectRef(ObjectKind.REGION, region.id(), region.type(), region.id());
            }
        }
        return null;
    }

    private List<ObjectRef> filteredEntries() {
        String filter = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        List<ObjectRef> result = new ArrayList<>();
        for (ZoneRegion region : regions) {
            addIfMatches(result, new ObjectRef(ObjectKind.REGION, region.id(), region.type(), region.id()), filter);
        }
        for (ZonePoint point : points) {
            addIfMatches(result, new ObjectRef(ObjectKind.POINT, point.id(), point.type(), point.id()), filter);
        }
        for (ZoneMarker marker : markers) {
            addIfMatches(result, new ObjectRef(ObjectKind.MARKER, marker.id(), marker.type(), marker.label()), filter);
        }
        result.sort(Comparator.comparing((ObjectRef value) -> value.kind.ordinal()).thenComparing(ObjectRef::label));
        return result;
    }

    private static void addIfMatches(List<ObjectRef> result, ObjectRef object, String filter) {
        if (filter.isEmpty() || object.id.toLowerCase(Locale.ROOT).contains(filter)
                || object.type.toLowerCase(Locale.ROOT).contains(filter)
                || object.label.toLowerCase(Locale.ROOT).contains(filter)) {
            result.add(object);
        }
    }

    private int gridStep() {
        int step = 16;
        while (step * zoom < 12.0F && step < 2048) step *= 2;
        return step;
    }

    private int worldToScreenX(double worldX, int left, int right) {
        return (int) Math.round((right + left) / 2.0 + (worldX - centerX) * zoom);
    }

    private int worldToScreenZ(double worldZ, int top, int bottom) {
        return (int) Math.round((bottom + top) / 2.0 + (worldZ - centerZ) * zoom);
    }

    private double screenToWorldX(double screenX, int left, int right) {
        return centerX + (screenX - (right + left) / 2.0) / zoom;
    }

    private double screenToWorldZ(double screenZ, int top, int bottom) {
        return centerZ + (screenZ - (bottom + top) / 2.0) / zoom;
    }

    private String mapCoordinatesAt(double mouseX, double mouseY, int left, int top, int right, int bottom) {
        if (!inside(mouseX, mouseY, left, top, right, bottom)) return "";
        return "X " + Mth.floor(screenToWorldX(mouseX, left, right))
                + "   Z " + Mth.floor(screenToWorldZ(mouseY, top, bottom));
    }

    private void setFirstPosition(BlockPos position) {
        if (position == null) return;
        setField(x1Box, Integer.toString(position.getX()));
        setField(y1Box, Integer.toString(position.getY()));
        setField(z1Box, Integer.toString(position.getZ()));
    }

    private void setSecondPosition(BlockPos position) {
        if (position == null) {
            setField(x2Box, "");
            setField(y2Box, "");
            setField(z2Box, "");
            return;
        }
        setField(x2Box, Integer.toString(position.getX()));
        setField(y2Box, Integer.toString(position.getY()));
        setField(z2Box, Integer.toString(position.getZ()));
    }

    private void setPositionFields(BlockPos first, BlockPos second) {
        setFirstPosition(first);
        setSecondPosition(second);
    }

    private void clearPositionFields() {
        setPositionFields(null, null);
    }

    private void setField(EditBox field, String value) {
        if (field != null) field.setValue(value == null ? "" : value);
    }

    private BlockPos readPosition(EditBox xBox, EditBox yBox, EditBox zBox) {
        if (xBox.getValue().isBlank() || yBox.getValue().isBlank() || zBox.getValue().isBlank()) return null;
        try {
            return new BlockPos(Integer.parseInt(xBox.getValue().trim()),
                    Integer.parseInt(yBox.getValue().trim()), Integer.parseInt(zBox.getValue().trim()));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static int parseInt(EditBox field, int fallback) {
        try {
            return Integer.parseInt(field.getValue().trim());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private int playerY() {
        return minecraft.player == null ? 64 : minecraft.player.blockPosition().getY();
    }

    private String currentDimension() {
        return minecraft.level == null ? "minecraft:overworld" : minecraft.level.dimension().location().toString();
    }

    private String currentDimensionLabel() {
        return currentDimension().toUpperCase(Locale.ROOT);
    }

    private boolean isCurrentDimension(String dimension) {
        return currentDimension().equals(dimension);
    }

    private String objectCountLabel() {
        return Integer.toString(regions.size() + points.size() + markers.size());
    }

    private void updateLayout() {
        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
    }

    private int widgetX(int designX) {
        return Math.round(originX + designX * layoutScale);
    }

    private int widgetY(int designY) {
        return Math.round(originY + designY * layoutScale);
    }

    private int widgetSize(int designSize) {
        return Math.max(1, Math.round(designSize * layoutScale));
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private void roundRect(ExtendedGuiGraphics modern, float left, float top, float right,
                           float bottom, int color, float radius) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, radius);
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, true);
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private static long horizontalDistanceSquared(BlockPos first, BlockPos second) {
        long dx = (long) first.getX() - second.getX();
        long dz = (long) first.getZ() - second.getZ();
        return dx * dx + dz * dz;
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static String coordinates(BlockPos position) {
        return position.getX() + " " + position.getY() + " " + position.getZ();
    }

    private static String trim(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 1) + "…";
    }

    private static int colorFor(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "safe" -> 0xFF65C178;
            case "spawn" -> 0xFF5D9DFF;
            case "extraction" -> 0xFFFF9852;
            case "loot" -> 0xFFF5C84B;
            case "anomaly" -> 0xFFB878F2;
            case "quest" -> 0xFF4CD6C0;
            case "raid" -> 0xFFF06464;
            default -> 0xFFC4D0D4;
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private enum Tool {
        SELECT, REGION, POINT, MARKER
    }

    private enum ObjectKind {
        REGION("g1.zone_editor.kind_region", "region", "zone", "safe", Tool.REGION, "g1.zone_editor.hint_region_vertices"),
        POINT("g1.zone_editor.kind_point", "point", "point", "spawn", Tool.POINT, "g1.zone_editor.hint_click_position"),
        MARKER("g1.zone_editor.kind_marker", "marker", "marker", "poi", Tool.MARKER, "g1.zone_editor.hint_click_position");

        private final String displayNameKey;
        private final String packetName;
        private final String defaultId;
        private final String defaultType;
        private final Tool tool;
        private final String toolHintKey;
        private final String shortLabel;

        ObjectKind(String displayNameKey, String packetName, String defaultId, String defaultType,
                   Tool tool, String toolHintKey) {
            this.displayNameKey = displayNameKey;
            this.packetName = packetName;
            this.defaultId = defaultId;
            this.defaultType = defaultType;
            this.tool = tool;
            this.toolHintKey = toolHintKey;
            this.shortLabel = packetName;
        }

        String displayName() { return tr(displayNameKey); }
        String toolHint() { return tr(toolHintKey); }
    }

    private record ObjectRef(ObjectKind kind, String id, String type, String label) {
    }
}
