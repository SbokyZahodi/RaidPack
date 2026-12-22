package com.raidpack.client;

import com.raidpack.inventory.ProjectYWeaponLoadout;
import net.minecraft.client.resources.language.I18n;
import com.raidpack.network.DrawWeaponPacket;
import com.raidpack.network.ModNetworking;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Tactical orbital-arcs radial wheel for quick-access slots opened on C.
 * Uses analytic 1-pixel alpha-feathered ribbons and Modern UI circles so curved
 * and angled sector boundaries stay smooth at any GUI scale without MSAA.
 */
public final class QuickRadialScreen extends Screen {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final float CENTER_X = DESIGN_WIDTH * 0.5F;
    private static final float CENTER_Y = DESIGN_HEIGHT * 0.5F;

    private static final float HUB_RADIUS = 48.0F;
    private static final float HUB_INNER_RING = 42.5F;
    private static final float GAUGE_RADIUS = 59.0F;
    private static final float SECTOR_INNER = 72.0F;
    private static final float SECTOR_OUTER = 148.0F;
    private static final float ICON_RADIUS = (SECTOR_INNER + SECTOR_OUTER) * 0.5F;
    private static final float HOVER_LIFT = 6.5F;
    private static final float DEADZONE_RADIUS = HUB_RADIUS;
    private static final float PARALLEL_GAP_HALF = 3.5F;
    private static final int ARC_SEGMENTS = 72;
    private static final int FULL_CIRCLE_SEGMENTS = 144;
    private static final int GAUGE_TICKS = 72;
    private static final long HOLD_THRESHOLD_MS = 180L;

    private static final int COLOR_BACKDROP = 0x44050607;
    private static final int COLOR_HUB_FILL = 0xD80C0D0F;
    private static final int COLOR_HUB_BORDER = 0x8A4E5258;
    private static final int COLOR_HUB_INNER_RING = 0x4A54585E;
    private static final int COLOR_GAUGE_RING = 0x4654585E;

    private static final int COLOR_FILL_INNER_NORMAL = 0xCC14161A;
    private static final int COLOR_FILL_OUTER_NORMAL = 0xD60D0E10;
    private static final int COLOR_FILL_INNER_ACTIVE = 0xD8221B12;
    private static final int COLOR_FILL_OUTER_ACTIVE = 0xE016130E;
    private static final int COLOR_FILL_INNER_HOVER = 0xE42D2316;
    private static final int COLOR_FILL_OUTER_HOVER = 0xEC1C160F;

    private static final int COLOR_BORDER_NORMAL = 0x884A4D52;
    private static final int COLOR_BORDER_ACTIVE = FieldInventoryTheme.ACCENT;
    private static final int COLOR_BORDER_HOVER = FieldInventoryTheme.ACCENT_BRIGHT;
    private static final int COLOR_BORDER_HOVER_SOFT = 0xD8B87E2E;
    private static final int COLOR_TICK_MINOR = 0x4254585E;
    private static final int COLOR_TICK_MAJOR = 0x747C8088;

    private final int triggerKeyCode;
    private final long openedAtMs;
    private final float[] hoverProgress = new float[ProjectYWeaponLoadout.SLOT_COUNT];
    private long lastFrameNanos;
    private float openElapsed;
    private static final float OPEN_DURATION_SEC = 0.095F;
    private float pointerAlpha;
    private double pointerAngle;
    private boolean pointerInitialized;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private float aaWidth = 0.65F;
    private boolean toggleMode;
    private int hoveredIndex = -1;
    private List<QuickEntry> entries = List.of();

    public QuickRadialScreen(int triggerKeyCode) {
        super(Component.translatable("g1.quick.title"));
        this.triggerKeyCode = triggerKeyCode;
        this.openedAtMs = System.currentTimeMillis();
        this.lastFrameNanos = System.nanoTime();
    }

    @Override
    protected void init() {
        super.init();
        updateLayout();
        entries = collectEntries();
        lastFrameNanos = System.nanoTime();
        openElapsed = 0.0F;
        pointerInitialized = false;
        pointerAlpha = 0.0F;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft == null || minecraft.player == null
                || !minecraft.player.isAlive() || minecraft.player.isSpectator()) {
            onClose();
            return;
        }
        entries = collectEntries();
        if (!toggleMode && !isTriggerDown()) {
            handleTriggerRelease();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        entries = collectEntries();
        hoveredIndex = sectorAt(mouseX, mouseY);
        float dt = frameDeltaSeconds();
        openElapsed = Math.min(OPEN_DURATION_SEC, openElapsed + Math.max(dt, openElapsed == 0.0F ? 1.0F / 120.0F : 0.0F));
        float openAlpha = UiAnim.easeOutCubic(openElapsed / OPEN_DURATION_SEC);
        float openScale = UiAnim.lerp(0.90F, 1.0F, openAlpha);
        updateHoverAnimations(dt);

        graphics.fill(0, 0, width, height, UiAnim.scaleAlpha(COLOR_BACKDROP, openAlpha));

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        graphics.pose().translate(CENTER_X, CENTER_Y, 0.0F);
        graphics.pose().scale(openScale, openScale, 1.0F);
        graphics.pose().translate(-CENTER_X, -CENTER_Y, 0.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawGaugeRing(graphics, modern, openAlpha);
            drawSectors(graphics, openAlpha);
            drawHub(graphics, modern, openAlpha);
        } finally {
            graphics.pose().popPose();
        }
    }

    private float frameDeltaSeconds() {
        long now = System.nanoTime();
        float dt = Math.max(0.0F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        return dt;
    }

    private void updateHoverAnimations(float dt) {
        for (int i = 0; i < hoverProgress.length; i++) {
            float target = (i == hoveredIndex) ? 1.0F : 0.0F;
            hoverProgress[i] = UiAnim.approach(hoverProgress[i], target, dt, 20.0F);
        }
        boolean hasHover = hoveredIndex >= 0 && hoveredIndex < entries.size();
        pointerAlpha = UiAnim.approach(pointerAlpha, hasHover ? 1.0F : 0.0F, dt, 24.0F);
        if (hasHover) {
            double targetAngle = sectorMidAngle(hoveredIndex, entries.size());
            if (!pointerInitialized || pointerAlpha < 0.05F) {
                pointerAngle = targetAngle;
                pointerInitialized = true;
            } else {
                double diff = targetAngle - pointerAngle;
                while (diff > Math.PI) diff -= Math.PI * 2.0D;
                while (diff < -Math.PI) diff += Math.PI * 2.0D;
                pointerAngle += diff * (1.0D - Math.exp(-dt * 24.0D));
            }
        }
    }

    private void drawGaugeRing(GuiGraphics graphics, ExtendedGuiGraphics modern, float openAlpha) {
        modern.setColor(UiAnim.scaleAlpha(COLOR_GAUGE_RING, openAlpha));
        modern.setStrokeWidth(0.75F);
        modern.strokeCircle(CENTER_X, CENTER_Y, GAUGE_RADIUS);
        graphics.flush();

        Matrix4f matrix = graphics.pose().last().pose();
        beginPositionColor();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < GAUGE_TICKS; i++) {
            double angle = -Math.PI * 0.5 + (Math.PI * 2.0 * i) / GAUGE_TICKS;
            boolean major = (i % 3) == 0;
            float r0 = major ? GAUGE_RADIUS - 2.0F : GAUGE_RADIUS - 0.5F;
            float r1 = major ? GAUGE_RADIUS + 5.5F : GAUGE_RADIUS + 3.0F;
            float halfW = major ? 0.45F : 0.30F;
            int color = UiAnim.scaleAlpha(major ? COLOR_TICK_MAJOR : COLOR_TICK_MINOR, openAlpha);
            emitLineQuadAA(buffer, matrix,
                    CENTER_X + (float) Math.cos(angle) * r0,
                    CENTER_Y + (float) Math.sin(angle) * r0,
                    CENTER_X + (float) Math.cos(angle) * r1,
                    CENTER_Y + (float) Math.sin(angle) * r1,
                    halfW, color, aaWidth);
        }
        BufferUploader.drawWithShader(buffer.end());
    }

    private void drawSectors(GuiGraphics graphics, float openAlpha) {
        Matrix4f matrix = graphics.pose().last().pose();
        graphics.flush();

        if (entries.isEmpty()) {
            drawFullRing(matrix, SECTOR_INNER, SECTOR_OUTER,
                    UiAnim.scaleAlpha(COLOR_FILL_INNER_NORMAL, openAlpha),
                    UiAnim.scaleAlpha(COLOR_FILL_OUTER_NORMAL, openAlpha),
                    UiAnim.scaleAlpha(COLOR_BORDER_NORMAL, openAlpha), 0.9F);
            return;
        }

        if (entries.size() == 1) {
            QuickEntry only = entries.get(0);
            float anim = hoverProgress[0];
            boolean active = WeaponHudClient.isActive(only.loadoutSlot());
            float lift = HOVER_LIFT * anim;
            float rIn = SECTOR_INNER + lift;
            float rOut = SECTOR_OUTER + lift;
            int innerFill = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_FILL_INNER_ACTIVE : COLOR_FILL_INNER_NORMAL,
                    COLOR_FILL_INNER_HOVER, anim), openAlpha);
            int outerFill = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_FILL_OUTER_ACTIVE : COLOR_FILL_OUTER_NORMAL,
                    COLOR_FILL_OUTER_HOVER, anim), openAlpha);
            int border = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_BORDER_ACTIVE : COLOR_BORDER_NORMAL,
                    COLOR_BORDER_HOVER, anim), openAlpha);
            drawFullRing(matrix, rIn, rOut, innerFill, outerFill, border, 1.0F + 1.5F * anim);
            drawSectorItem(graphics, only, CENTER_X, CENTER_Y - (rIn + rOut) * 0.5F);
            return;
        }

        int count = entries.size();
        double step = (Math.PI * 2.0) / count;
        for (int index = 0; index < count; index++) {
            QuickEntry entry = entries.get(index);
            float anim = hoverProgress[index];
            boolean active = WeaponHudClient.isActive(entry.loadoutSlot());
            float lift = HOVER_LIFT * anim;
            float rIn = SECTOR_INNER + lift;
            float rOut = SECTOR_OUTER + lift;
            double mid = -Math.PI * 0.5 + index * step;
            double rawStart = mid - step * 0.5;
            double rawEnd = mid + step * 0.5;

            int innerFill = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_FILL_INNER_ACTIVE : COLOR_FILL_INNER_NORMAL,
                    COLOR_FILL_INNER_HOVER, anim), openAlpha);
            int outerFill = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_FILL_OUTER_ACTIVE : COLOR_FILL_OUTER_NORMAL,
                    COLOR_FILL_OUTER_HOVER, anim), openAlpha);
            int sideColor = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_BORDER_ACTIVE : COLOR_BORDER_NORMAL,
                    COLOR_BORDER_HOVER_SOFT, anim), openAlpha);
            int outerColor = UiAnim.scaleAlpha(lerpArgb(active ? COLOR_BORDER_ACTIVE : COLOR_BORDER_NORMAL,
                    COLOR_BORDER_HOVER, anim), openAlpha);
            float sideWidth = 0.85F + 0.35F * anim + (active ? 0.15F : 0.0F);
            float outerWidth = 0.95F + 1.65F * anim + (active ? 0.20F : 0.0F);

            // Keep the fill slightly inside the border ribbons so translucent AA edges never double-blend.
            drawParallelWedge(matrix, rawStart, rawEnd,
                    rIn + sideWidth * 0.65F, rOut - outerWidth * 0.65F,
                    PARALLEL_GAP_HALF + sideWidth * 0.65F,
                    innerFill, outerFill);

            if (anim > 0.02F) {
                int glowTop = withAlpha(COLOR_BORDER_HOVER, Math.round(0x30 * anim * openAlpha));
                int glowBottom = withAlpha(COLOR_BORDER_HOVER, 0);
                drawParallelWedge(matrix, rawStart, rawEnd,
                        Math.max(rIn + sideWidth, rOut - outerWidth - 6.0F), rOut - outerWidth * 0.8F,
                        PARALLEL_GAP_HALF + sideWidth * 0.85F,
                        glowBottom, glowTop);
            }

            drawParallelWedgeOutlineAA(matrix, rawStart, rawEnd, rIn, rOut,
                    sideColor, outerColor, sideWidth, outerWidth, aaWidth);
        }

        for (int index = 0; index < count; index++) {
            QuickEntry entry = entries.get(index);
            float anim = hoverProgress[index];
            double mid = -Math.PI * 0.5 + index * step;
            float radius = ICON_RADIUS + HOVER_LIFT * anim;
            float iconX = CENTER_X + (float) Math.cos(mid) * radius;
            float iconY = CENTER_Y + (float) Math.sin(mid) * radius;
            drawSectorItem(graphics, entry, iconX, iconY);
        }
    }

    private void drawFullRing(Matrix4f matrix, float rIn, float rOut,
                              int innerFill, int outerFill, int borderColor, float borderWidth) {
        drawArcRibbon(matrix, 0.0, Math.PI * 2.0, rIn + 0.5F, rOut - borderWidth * 0.6F,
                innerFill, outerFill, FULL_CIRCLE_SEGMENTS);
        drawArcRibbonAA(matrix, 0.0, Math.PI * 2.0, rOut - borderWidth, rOut,
                borderColor, aaWidth, FULL_CIRCLE_SEGMENTS);
        drawArcRibbonAA(matrix, 0.0, Math.PI * 2.0, rIn, rIn + 0.9F,
                borderColor, aaWidth, FULL_CIRCLE_SEGMENTS);
    }

    private void drawSectorItem(GuiGraphics graphics, QuickEntry entry, float iconX, float iconY) {
        int cx = Math.round(iconX);
        int cy = Math.round(iconY);
        GlassItemIcons.renderScaled(graphics, font, entry.stack(), cx, cy, 1.85F);
        ContractItemMarker.drawBadge(graphics, entry.stack(), cx - 15, cy - 15, cx + 15, cy + 15);
        ArmorUpgradeIcon.drawUniqueBadge(graphics, entry.stack(), cx - 15, cy - 15, cx + 15, cy + 15);
    }

    private void drawHub(GuiGraphics graphics, ExtendedGuiGraphics modern, float openAlpha) {
        modern.setColor(UiAnim.scaleAlpha(COLOR_HUB_FILL, openAlpha));
        modern.fillCircle(CENTER_X, CENTER_Y, HUB_RADIUS);
        modern.setColor(UiAnim.scaleAlpha(COLOR_HUB_BORDER, openAlpha));
        modern.setStrokeWidth(0.9F);
        modern.strokeCircle(CENTER_X, CENTER_Y, HUB_RADIUS);
        modern.setColor(UiAnim.scaleAlpha(COLOR_HUB_INNER_RING, openAlpha));
        modern.setStrokeWidth(0.65F);
        modern.strokeCircle(CENTER_X, CENTER_Y, HUB_INNER_RING);
        graphics.flush();

        float ptrAlpha = pointerAlpha * openAlpha;
        if (ptrAlpha > 0.02F && !entries.isEmpty()) {
            Matrix4f matrix = graphics.pose().last().pose();
            double arcSpan = 0.42;
            drawArcRibbonAA(matrix, pointerAngle - arcSpan, pointerAngle + arcSpan,
                    HUB_INNER_RING - 1.15F, HUB_INNER_RING + 1.15F,
                    UiAnim.scaleAlpha(COLOR_BORDER_HOVER, ptrAlpha), aaWidth, 32);
            drawDirectionalPointerAA(matrix, pointerAngle, aaWidth, ptrAlpha);
        }
        if (openAlpha < 0.05F) {
            return;
        }

        if (entries.isEmpty()) {
            drawCenteredText(graphics, tr("g1.quick.empty"), CENTER_X, CENTER_Y - 10,
                    UiAnim.scaleAlpha(FieldInventoryTheme.MUTED, openAlpha));
            drawCenteredScaledText(graphics, tr("g1.quick.slots_upper"), CENTER_X, CENTER_Y + 3,
                    0.75F, UiAnim.scaleAlpha(FieldInventoryTheme.DIM, openAlpha));
            return;
        }

        if (hoveredIndex >= 0 && hoveredIndex < entries.size()) {
            ItemStack selected = entries.get(hoveredIndex).stack();
            String name = selected.getHoverName().getString();
            int maxLineWidth = Math.round(HUB_INNER_RING * 1.65F);
            List<FormattedCharSequence> lines = font.split(Component.literal(name), maxLineWidth);
            int visibleLines = Math.min(2, lines.size());
            boolean hasCount = selected.getCount() > 1;
            int totalHeight = visibleLines * font.lineHeight + (hasCount ? 11 : 0);
            float textY = CENTER_Y - 4.0F - totalHeight * 0.5F;
            int textColor = UiAnim.scaleAlpha(FieldInventoryTheme.TEXT, openAlpha);
            for (int line = 0; line < visibleLines; line++) {
                FormattedCharSequence seq = lines.get(line);
                int lineWidth = font.width(seq);
                graphics.drawString(font, seq, Math.round(CENTER_X - lineWidth * 0.5F),
                        Math.round(textY + line * font.lineHeight), textColor, false);
            }
            if (hasCount) {
                drawCenteredScaledText(graphics, "×" + selected.getCount(), CENTER_X,
                        textY + visibleLines * font.lineHeight + 3, 0.92F, UiAnim.scaleAlpha(COLOR_BORDER_HOVER, openAlpha));
            }
            drawCenteredScaledText(graphics, "[" + QuickRadialClient.keyLabel() + "]",
                    CENTER_X, CENTER_Y + HUB_INNER_RING - 15.0F, 0.75F, UiAnim.scaleAlpha(FieldInventoryTheme.DIM, openAlpha));
            return;
        }

        drawCenteredScaledText(graphics, tr("g1.quick.slots_upper"), CENTER_X, CENTER_Y - 10,
                0.76F, UiAnim.scaleAlpha(FieldInventoryTheme.MUTED, openAlpha));
        drawCenteredScaledText(graphics, "[" + QuickRadialClient.keyLabel() + "]",
                CENTER_X, CENTER_Y + 5, 0.85F, UiAnim.scaleAlpha(COLOR_BORDER_ACTIVE, openAlpha));
    }

    private void drawDirectionalPointerAA(Matrix4f matrix, double angle, float aa, float alphaScale) {
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        float perpX = -sin;
        float perpY = cos;
        float tipR = HUB_RADIUS + 8.5F;
        float baseR = HUB_RADIUS + 2.5F;
        float halfBase = 3.8F;

        float tx = CENTER_X + cos * tipR;
        float ty = CENTER_Y + sin * tipR;
        float lx = CENTER_X + cos * baseR - perpX * halfBase;
        float ly = CENTER_Y + sin * baseR - perpY * halfBase;
        float rx = CENTER_X + cos * baseR + perpX * halfBase;
        float ry = CENTER_Y + sin * baseR + perpY * halfBase;

        float r = ((COLOR_BORDER_HOVER >>> 16) & 0xFF) / 255.0F;
        float g = ((COLOR_BORDER_HOVER >>> 8) & 0xFF) / 255.0F;
        float b = (COLOR_BORDER_HOVER & 0xFF) / 255.0F;
        float a = (((COLOR_BORDER_HOVER >>> 24) & 0xFF) / 255.0F) * UiAnim.clamp01(alphaScale);

        beginPositionColor();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        buffer.vertex(matrix, tx, ty, 0.0F).color(r, g, b, a).endVertex();
        buffer.vertex(matrix, lx, ly, 0.0F).color(r, g, b, a).endVertex();
        buffer.vertex(matrix, rx, ry, 0.0F).color(r, g, b, a).endVertex();

        float cx = (tx + lx + rx) / 3.0F;
        float cy = (ty + ly + ry) / 3.0F;
        emitOutwardFringe(buffer, matrix, tx, ty, lx, ly, cx, cy, aa, r, g, b, a);
        emitOutwardFringe(buffer, matrix, lx, ly, rx, ry, cx, cy, aa, r, g, b, a);
        emitOutwardFringe(buffer, matrix, rx, ry, tx, ty, cx, cy, aa, r, g, b, a);
        BufferUploader.drawWithShader(buffer.end());
    }

    private static void emitOutwardFringe(BufferBuilder buffer, Matrix4f matrix,
                                          float x1, float y1, float x2, float y2,
                                          float insideX, float insideY, float aa,
                                          float r, float g, float b, float a) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-4F) {
            return;
        }
        float nx = -dy / len;
        float ny = dx / len;
        if (nx * (insideX - x1) + ny * (insideY - y1) > 0.0F) {
            nx = -nx;
            ny = -ny;
        }
        float ox1 = x1 + nx * aa;
        float oy1 = y1 + ny * aa;
        float ox2 = x2 + nx * aa;
        float oy2 = y2 + ny * aa;

        buffer.vertex(matrix, x1, y1, 0.0F).color(r, g, b, a).endVertex();
        buffer.vertex(matrix, x2, y2, 0.0F).color(r, g, b, a).endVertex();
        buffer.vertex(matrix, ox1, oy1, 0.0F).color(r, g, b, 0.0F).endVertex();

        buffer.vertex(matrix, x2, y2, 0.0F).color(r, g, b, a).endVertex();
        buffer.vertex(matrix, ox2, oy2, 0.0F).color(r, g, b, 0.0F).endVertex();
        buffer.vertex(matrix, ox1, oy1, 0.0F).color(r, g, b, 0.0F).endVertex();
    }

    private static double gapAngle(float radius, float gapHalf) {
        return Math.asin(Math.min(0.95, gapHalf / Math.max(1.0F, radius)));
    }

    private static void drawParallelWedge(Matrix4f matrix, double rawStart, double rawEnd,
                                          float rIn, float rOut, float gapHalf,
                                          int innerArgb, int outerArgb) {
        double gapIn = gapAngle(rIn, gapHalf);
        double gapOut = gapAngle(rOut, gapHalf);
        double startIn = rawStart + gapIn;
        double endIn = rawEnd - gapIn;
        double startOut = rawStart + gapOut;
        double endOut = rawEnd - gapOut;
        if (endIn <= startIn || endOut <= startOut) {
            return;
        }
        drawArcSpan(matrix, startIn, endIn, startOut, endOut, rIn, rOut, innerArgb, outerArgb, ARC_SEGMENTS);
    }

    private static void drawParallelWedgeOutlineAA(Matrix4f matrix, double rawStart, double rawEnd,
                                                   float rIn, float rOut, int sideColor, int outerColor,
                                                   float sideWidth, float outerWidth, float aa) {
        float sideHalf = sideWidth * 0.5F;
        double startOut = rawStart + gapAngle(rOut, PARALLEL_GAP_HALF);
        double endOut = rawEnd - gapAngle(rOut, PARALLEL_GAP_HALF);
        double startIn = rawStart + gapAngle(rIn, PARALLEL_GAP_HALF);
        double endIn = rawEnd - gapAngle(rIn, PARALLEL_GAP_HALF);
        if (endIn <= startIn || endOut <= startOut) {
            return;
        }

        drawArcRibbonAA(matrix, startOut, endOut, rOut - outerWidth, rOut, outerColor, aa, ARC_SEGMENTS);
        drawArcRibbonAA(matrix, startIn, endIn, rIn, rIn + sideWidth, sideColor, aa, ARC_SEGMENTS);

        float rSideStart = rIn + sideWidth * 0.9F;
        float rSideEnd = rOut - outerWidth * 0.9F;
        if (rSideEnd <= rSideStart) {
            return;
        }
        double sideStartIn = rawStart + gapAngle(rSideStart, PARALLEL_GAP_HALF + sideHalf);
        double sideStartOut = rawStart + gapAngle(rSideEnd, PARALLEL_GAP_HALF + sideHalf);
        double sideEndIn = rawEnd - gapAngle(rSideStart, PARALLEL_GAP_HALF + sideHalf);
        double sideEndOut = rawEnd - gapAngle(rSideEnd, PARALLEL_GAP_HALF + sideHalf);

        beginPositionColor();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        emitLineQuadAA(buffer, matrix,
                CENTER_X + (float) Math.cos(sideStartIn) * rSideStart,
                CENTER_Y + (float) Math.sin(sideStartIn) * rSideStart,
                CENTER_X + (float) Math.cos(sideStartOut) * rSideEnd,
                CENTER_Y + (float) Math.sin(sideStartOut) * rSideEnd,
                sideHalf, sideColor, aa);
        emitLineQuadAA(buffer, matrix,
                CENTER_X + (float) Math.cos(sideEndIn) * rSideStart,
                CENTER_Y + (float) Math.sin(sideEndIn) * rSideStart,
                CENTER_X + (float) Math.cos(sideEndOut) * rSideEnd,
                CENTER_Y + (float) Math.sin(sideEndOut) * rSideEnd,
                sideHalf, sideColor, aa);
        BufferUploader.drawWithShader(buffer.end());
    }

    private static void drawArcRibbonAA(Matrix4f matrix, double startAngle, double endAngle,
                                        float rIn, float rOut, int argb, float aa, int segments) {
        int transparent = argb & 0x00FFFFFF;
        drawArcRibbon(matrix, startAngle, endAngle, rIn - aa, rIn, transparent, argb, segments);
        drawArcRibbon(matrix, startAngle, endAngle, rIn, rOut, argb, argb, segments);
        drawArcRibbon(matrix, startAngle, endAngle, rOut, rOut + aa, argb, transparent, segments);
    }

    private static void drawArcRibbon(Matrix4f matrix, double startAngle, double endAngle,
                                      float rIn, float rOut, int innerArgb, int outerArgb, int segments) {
        drawArcSpan(matrix, startAngle, endAngle, startAngle, endAngle, rIn, rOut,
                innerArgb, outerArgb, segments);
    }

    private static void drawArcSpan(Matrix4f matrix, double startIn, double endIn,
                                    double startOut, double endOut, float rIn, float rOut,
                                    int innerArgb, int outerArgb, int segments) {
        float ia = ((innerArgb >>> 24) & 0xFF) / 255.0F;
        float ir = ((innerArgb >>> 16) & 0xFF) / 255.0F;
        float ig = ((innerArgb >>> 8) & 0xFF) / 255.0F;
        float ib = (innerArgb & 0xFF) / 255.0F;

        float oa = ((outerArgb >>> 24) & 0xFF) / 255.0F;
        float or = ((outerArgb >>> 16) & 0xFF) / 255.0F;
        float og = ((outerArgb >>> 8) & 0xFF) / 255.0F;
        float ob = (outerArgb & 0xFF) / 255.0F;

        beginPositionColor();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int seg = 0; seg <= segments; seg++) {
            double t = seg / (double) segments;
            double angleOut = startOut + (endOut - startOut) * t;
            double angleIn = startIn + (endIn - startIn) * t;
            buffer.vertex(matrix, CENTER_X + (float) Math.cos(angleOut) * rOut,
                    CENTER_Y + (float) Math.sin(angleOut) * rOut, 0.0F).color(or, og, ob, oa).endVertex();
            buffer.vertex(matrix, CENTER_X + (float) Math.cos(angleIn) * rIn,
                    CENTER_Y + (float) Math.sin(angleIn) * rIn, 0.0F).color(ir, ig, ib, ia).endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());
    }

    private static void emitLineQuadAA(BufferBuilder buffer, Matrix4f matrix,
                                       float x1, float y1, float x2, float y2,
                                       float halfWidth, int argb, float aa) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-4F) {
            return;
        }
        float ux = -dy / len;
        float uy = dx / len;
        float nx = ux * halfWidth;
        float ny = uy * halfWidth;
        float fx = ux * (halfWidth + aa);
        float fy = uy * (halfWidth + aa);

        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        // Solid core
        emitQuad(buffer, matrix,
                x1 + nx, y1 + ny, x1 - nx, y1 - ny,
                x2 + nx, y2 + ny, x2 - nx, y2 - ny,
                r, g, b, a, a);
        // Positive normal AA fringe
        emitQuad(buffer, matrix,
                x1 + fx, y1 + fy, x1 + nx, y1 + ny,
                x2 + fx, y2 + fy, x2 + nx, y2 + ny,
                r, g, b, 0.0F, a);
        // Negative normal AA fringe
        emitQuad(buffer, matrix,
                x1 - nx, y1 - ny, x1 - fx, y1 - fy,
                x2 - nx, y2 - ny, x2 - fx, y2 - fy,
                r, g, b, a, 0.0F);
    }

    private static void emitQuad(BufferBuilder buffer, Matrix4f matrix,
                                 float x1p, float y1p, float x1n, float y1n,
                                 float x2p, float y2p, float x2n, float y2n,
                                 float r, float g, float b, float ap, float an) {
        buffer.vertex(matrix, x1p, y1p, 0.0F).color(r, g, b, ap).endVertex();
        buffer.vertex(matrix, x1n, y1n, 0.0F).color(r, g, b, an).endVertex();
        buffer.vertex(matrix, x2p, y2p, 0.0F).color(r, g, b, ap).endVertex();

        buffer.vertex(matrix, x2p, y2p, 0.0F).color(r, g, b, ap).endVertex();
        buffer.vertex(matrix, x1n, y1n, 0.0F).color(r, g, b, an).endVertex();
        buffer.vertex(matrix, x2n, y2n, 0.0F).color(r, g, b, an).endVertex();
    }

    private static void beginPositionColor() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
    }

    private static int lerpArgb(int from, int to, float t) {
        float clamped = Math.max(0.0F, Math.min(1.0F, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * clamped);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * clamped);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * clamped);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(0xFF, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    private static double sectorMidAngle(int index, int count) {
        if (count <= 1) {
            return -Math.PI * 0.5;
        }
        return -Math.PI * 0.5 + index * ((Math.PI * 2.0) / count);
    }

    private int sectorAt(double mouseX, double mouseY) {
        if (entries.isEmpty()) {
            return -1;
        }
        double dx = toDesignX(mouseX) - CENTER_X;
        double dy = toDesignY(mouseY) - CENTER_Y;
        if (Math.hypot(dx, dy) < DEADZONE_RADIUS) {
            return -1;
        }
        if (entries.size() == 1) {
            return 0;
        }
        double step = (Math.PI * 2.0) / entries.size();
        double raw = Math.atan2(dy, dx) + Math.PI * 0.5 + step * 0.5;
        double normalized = ((raw % (Math.PI * 2.0)) + Math.PI * 2.0) % (Math.PI * 2.0);
        return Math.min(entries.size() - 1, (int) (normalized / step));
    }

    private List<QuickEntry> collectEntries() {
        if (minecraft == null || minecraft.player == null) {
            return List.of();
        }
        List<QuickEntry> list = new ArrayList<>();
        for (int slot = ProjectYWeaponLoadout.QUICK_SLOT_START; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            ItemStack stack = WeaponHudClient.displayedItem(slot, minecraft.player);
            if (!stack.isEmpty()) {
                list.add(new QuickEntry(slot, stack));
            }
        }
        return list;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int sector = sectorAt(mouseX, mouseY);
            if (sector >= 0) {
                selectAndClose(sector);
            } else {
                onClose();
            }
            return true;
        }
        if (button == 1) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (minecraft != null && PdaMovementInput.matchesMovementKey(minecraft.options, keyCode, scanCode)) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (QuickRadialClient.matchesKey(keyCode, scanCode)) {
            if (toggleMode) {
                onClose();
            }
            return true;
        }
        int hotkeySlot = InventoryClient.weaponSlotForKey(keyCode);
        if (hotkeySlot >= 0) {
            ModNetworking.sendToServer(new DrawWeaponPacket(hotkeySlot));
            ProjectYUiSounds.drawLoadout(hotkeySlot);
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (QuickRadialClient.matchesKey(keyCode, scanCode)) {
            if (!toggleMode) {
                handleTriggerRelease();
            }
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    private void handleTriggerRelease() {
        if (hoveredIndex >= 0 && hoveredIndex < entries.size()) {
            selectAndClose(hoveredIndex);
        } else if (System.currentTimeMillis() - openedAtMs >= HOLD_THRESHOLD_MS || entries.isEmpty()) {
            onClose();
        } else {
            toggleMode = true;
        }
    }

    private boolean isTriggerDown() {
        if (minecraft == null) {
            return false;
        }
        long window = minecraft.getWindow().getWindow();
        if (triggerKeyCode >= 0) {
            return GLFW.glfwGetKey(window, triggerKeyCode) == GLFW.GLFW_PRESS;
        }
        InputConstants.Key key = QuickRadialClient.RADIAL_KEY.getKey();
        if (key.getType() == InputConstants.Type.KEYSYM) {
            return InputConstants.isKeyDown(window, key.getValue());
        }
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return false;
    }

    private void selectAndClose(int index) {
        if (index >= 0 && index < entries.size()) {
            int loadoutSlot = entries.get(index).loadoutSlot();
            ModNetworking.sendToServer(new DrawWeaponPacket(loadoutSlot));
            ProjectYUiSounds.drawLoadout(loadoutSlot);
        }
        onClose();
    }

    private void updateLayout() {
        layoutScale = Math.max(0.01F, Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT));
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
        float guiScale = minecraft != null ? (float) minecraft.getWindow().getGuiScale() : 1.0F;
        aaWidth = Math.max(0.35F, Math.min(1.4F, 1.15F / Math.max(0.5F, layoutScale * guiScale)));
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private void drawCenteredText(GuiGraphics graphics, String text, float centerX, float y, int color) {
        graphics.drawString(font, text, Math.round(centerX - font.width(text) * 0.5F),
                Math.round(y), color, false);
    }

    private void drawCenteredScaledText(GuiGraphics graphics, String text, float centerX, float y,
                                        float scale, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX, y, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.drawString(font, text, Math.round(-font.width(text) * 0.5F), 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private record QuickEntry(int loadoutSlot, ItemStack stack) {
    }
}
