package com.example.examplemod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Five-segment orbital contamination gauges rendered without a card backing or numeric text.
 * Uses 4-sided subpixel anti-aliasing on every arc segment, mipmapped icon filtering, and
 * frame-rate-independent smoothing for values, Geiger flashes, and critical alarms.
 */
final class ContaminationRings {
    static final int GAUGE_SIZE = 38;
    static final int GAUGE_GAP = 7;
    static final int CHANNEL_COUNT = 5;

    private static final int SEGMENT_COUNT = 5;
    private static final int ARC_TESSELLATION = 24;
    private static final float RING_RADIUS = 14.5F;
    private static final float RING_HALF_WIDTH = 1.25F;
    private static final float HALO_HALF_WIDTH = 2.35F;
    private static final float ICON_SHADOW_RADIUS = 11.5F;
    private static final int ICON_SIZE = 14;
    private static final int ICON_INSET = (GAUGE_SIZE - ICON_SIZE) / 2;
    private static final float VALUE_SMOOTH_RATE = 12.0F;

    private static final double STEP_RAD = (Math.PI * 2.0) / SEGMENT_COUNT;
    private static final double GAP_RAD = Math.toRadians(10.0);
    private static final double ARC_SPAN_RAD = STEP_RAD - GAP_RAD;
    private static final double START_RAD = -Math.PI * 0.5 + GAP_RAD * 0.5;

    private static final int HALO_COLOR = 0x940A0E10;
    private static final int ICON_SHADOW_CENTER = 0x52080B0D;
    private static final int TRACK_SAFE_COLOR = 0x20FFFFFF;
    private static final int TRACK_HARM_COLOR = 0x2BFFFFFF;
    private static final int NOTCH_COLOR = 0xB8F0EEE6;
    private static final int CRITICAL_COLOR = 0xFFFF5030;
    private static final int CRITICAL_PULSE_COLOR = 0xFFFF2E1E;
    private static final int RAD_FLASH_COLOR = 0xFFFFE17A;

    /** Infection tiers: safe (<200), light (200-399), medium (400-649), critical (650-849), severe (850+). */
    static final int[] INFECTION_TIERS = {0, 200, 400, 650, 850, 1000};
    /** Toxicity tiers: safe (<500 across 2 arcs), damage (500-699), medium (700-899), severe (900+). */
    static final int[] TOXICITY_TIERS = {0, 250, 500, 700, 900, 1000};

    private static final float[] displayedValues = new float[CHANNEL_COUNT];
    private static ClientLevel lastLevel;
    private static long lastFrameNanos;

    private ContaminationRings() {
    }

    static int rowWidth(int activeCount) {
        if (activeCount <= 0) {
            return 0;
        }
        return activeCount * GAUGE_SIZE + (activeCount - 1) * GAUGE_GAP;
    }

    static int rowBottom(int screenHeight, boolean showAir) {
        return screenHeight - FieldHudLayout.MARGIN - (showAir ? 18 : 0);
    }

    static float segmentFraction(float value, int segmentIndex, int[] tierBounds) {
        int lo = tierBounds[segmentIndex];
        int hi = tierBounds[segmentIndex + 1];
        if (value <= lo) {
            return 0.0F;
        }
        if (value >= hi) {
            return 1.0F;
        }
        return (value - lo) / (float) (hi - lo);
    }

    static float stepSmooth(float current, float target, float dtSeconds) {
        if (target <= 0.0F && current < 0.5F) {
            return 0.0F;
        }
        if (dtSeconds <= 0.0F) {
            return current;
        }
        float alpha = 1.0F - (float) Math.exp(-VALUE_SMOOTH_RATE * Math.min(0.05F, dtSeconds));
        return current + (target - current) * alpha;
    }

    static int drawRow(GuiGraphics graphics, ClientLevel level, RaidHudClient.Snapshot raid,
                       int left, int bottom, float pixelScale, boolean paused,
                       int[] colors, ResourceLocation[] icons, int[] criticalThresholds) {
        if (level != lastLevel) {
            java.util.Arrays.fill(displayedValues, 0.0F);
            lastLevel = level;
            lastFrameNanos = 0L;
        }
        float dt = paused ? 0.0F : frameDeltaSeconds();

        int[] targets = {raid.bio(), raid.thermal(), raid.radiation(), raid.psi(), raid.toxicity()};
        int activeCount = 0;
        for (int i = 0; i < CHANNEL_COUNT; i++) {
            displayedValues[i] = stepSmooth(displayedValues[i], targets[i], dt);
            if (targets[i] > 0 || displayedValues[i] > 0.5F) {
                activeCount++;
            }
        }
        if (activeCount == 0) {
            return bottom;
        }

        int rowTop = bottom - GAUGE_SIZE;
        float aa = 1.15F / Math.max(0.5F, pixelScale);
        float pulseWave = 0.5F + 0.5F * (float) Math.sin(System.currentTimeMillis() * 0.0085);
        long geigerAge = GeigerSoundClient.clickAge();
        float radFlash = geigerAge == Long.MAX_VALUE ? 0.0F : (float) Math.exp(-geigerAge / 220.0);

        graphics.flush();
        Matrix4f matrix = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        try {
            int slot = 0;
            for (int index = 0; index < CHANNEL_COUNT; index++) {
                float value = displayedValues[index];
                if (targets[index] <= 0 && value <= 0.5F) {
                    continue;
                }
                float visibility = targets[index] > 0 ? Math.min(1.0F, value / Math.min(targets[index], 8.0F))
                        : Math.min(1.0F, value / 8.0F);
                float cx = left + slot * (GAUGE_SIZE + GAUGE_GAP) + GAUGE_SIZE * 0.5F;
                float cy = rowTop + GAUGE_SIZE * 0.5F;
                boolean isToxicity = index == 4;
                int[] tiers = isToxicity ? TOXICITY_TIERS : INFECTION_TIERS;
                int safeSegments = isToxicity ? 2 : 1;
                boolean critical = targets[index] >= criticalThresholds[index];

                int activeColor;
                if (critical) {
                    activeColor = lerpArgb(CRITICAL_COLOR, CRITICAL_PULSE_COLOR, pulseWave);
                } else if (index == 2 && radFlash > 0.02F) {
                    activeColor = lerpArgb(colors[index], RAD_FLASH_COLOR, radFlash * 0.65F);
                } else {
                    activeColor = colors[index];
                }

                emitGaugeGeometry(buffer, matrix, cx, cy, value, tiers, safeSegments,
                        activeColor, critical, visibility, aa);
                slot++;
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            if (buffer.building()) {
                buffer.end().release();
            }
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }

        int slot = 0;
        for (int index = 0; index < CHANNEL_COUNT; index++) {
            float value = displayedValues[index];
            if (targets[index] <= 0 && value <= 0.5F) {
                continue;
            }
            float visibility = targets[index] > 0 ? Math.min(1.0F, value / Math.min(targets[index], 8.0F))
                    : Math.min(1.0F, value / 8.0F);
            int gaugeLeft = left + slot * (GAUGE_SIZE + GAUGE_GAP);
            boolean critical = targets[index] >= criticalThresholds[index];
            float iconAlpha = visibility * (critical ? 0.68F + 0.32F * pulseWave : 1.0F);
            int iconX = gaugeLeft + ICON_INSET;
            int iconY = rowTop + ICON_INSET;
            ResourceLocation icon = icons[index];
            SmoothGuiTextures.draw(graphics, icon, iconAlpha,
                    () -> graphics.blit(icon, iconX, iconY, ICON_SIZE, ICON_SIZE, 0.0F, 0.0F, 64, 64, 64, 64));
            slot++;
        }

        return rowTop;
    }

    private static float frameDeltaSeconds() {
        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
            return 0.016F;
        }
        float dt = Math.max(0.0F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        return dt;
    }

    private static void emitGaugeGeometry(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                          float value, int[] tiers, int safeSegments, int activeColor,
                                          boolean critical, float visibility, float aa) {
        emitRadialFade(buffer, matrix, cx, cy, ICON_SHADOW_RADIUS,
                multiplyAlpha(ICON_SHADOW_CENTER, visibility), 24);

        // Full 360-degree dark ring halo (no end-caps needed on a closed loop).
        emitClosedRingAA(buffer, matrix, cx, cy, RING_RADIUS - HALO_HALF_WIDTH,
                RING_RADIUS + HALO_HALF_WIDTH, multiplyAlpha(HALO_COLOR, visibility), aa, 64);

        float rIn = RING_RADIUS - RING_HALF_WIDTH;
        float rOut = RING_RADIUS + RING_HALF_WIDTH;
        for (int seg = 0; seg < SEGMENT_COUNT; seg++) {
            double segStart = START_RAD + seg * STEP_RAD;
            double segEnd = segStart + ARC_SPAN_RAD;
            int trackColor = multiplyAlpha(seg < safeSegments ? TRACK_SAFE_COLOR : TRACK_HARM_COLOR, visibility);
            emitArcRibbon4AA(buffer, matrix, cx, cy, segStart, segEnd, rIn, rOut, trackColor, aa, ARC_TESSELLATION);

            float fill = segmentFraction(value, seg, tiers);
            if (fill > 0.005F) {
                double fillEnd = segStart + ARC_SPAN_RAD * fill;
                int segColor = (seg < safeSegments && value < tiers[safeSegments] && !critical)
                        ? multiplyAlpha(activeColor, 0.85F * visibility)
                        : multiplyAlpha(activeColor, visibility);
                int segSteps = Math.max(6, Math.round(ARC_TESSELLATION * fill));
                emitArcRibbon4AA(buffer, matrix, cx, cy, segStart, fillEnd, rIn, rOut, segColor, aa, segSteps);
            }
        }

        double notchAngle = START_RAD + safeSegments * STEP_RAD - GAP_RAD * 0.5;
        float cos = (float) Math.cos(notchAngle);
        float sin = (float) Math.sin(notchAngle);
        float n0 = rIn - 0.5F;
        float n1 = rOut + 0.5F;
        emitLineQuadAA(buffer, matrix, cx + cos * n0, cy + sin * n0, cx + cos * n1, cy + sin * n1,
                0.32F, multiplyAlpha(NOTCH_COLOR, visibility), aa);
    }

    private static void emitRadialFade(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                       float radius, int centerArgb, int slices) {
        float a = ((centerArgb >>> 24) & 0xFF) / 255.0F;
        float r = ((centerArgb >>> 16) & 0xFF) / 255.0F;
        float g = ((centerArgb >>> 8) & 0xFF) / 255.0F;
        float b = (centerArgb & 0xFF) / 255.0F;
        for (int i = 0; i < slices; i++) {
            double a0 = (Math.PI * 2.0 * i) / slices;
            double a1 = (Math.PI * 2.0 * (i + 1)) / slices;
            buffer.vertex(matrix, cx, cy, 0.0F).color(r, g, b, a).endVertex();
            buffer.vertex(matrix, cx + (float) Math.cos(a0) * radius,
                    cy + (float) Math.sin(a0) * radius, 0.0F).color(r, g, b, 0.0F).endVertex();
            buffer.vertex(matrix, cx + (float) Math.cos(a1) * radius,
                    cy + (float) Math.sin(a1) * radius, 0.0F).color(r, g, b, 0.0F).endVertex();
        }
    }

    private static void emitClosedRingAA(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                         float rIn, float rOut, int argb, float aa, int segments) {
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        emitArcBand(buffer, matrix, cx, cy, 0.0, Math.PI * 2.0, rIn - aa, rIn, r, g, b, 0.0F, a, 0.0F, a, segments);
        emitArcBand(buffer, matrix, cx, cy, 0.0, Math.PI * 2.0, rIn, rOut, r, g, b, a, a, a, a, segments);
        emitArcBand(buffer, matrix, cx, cy, 0.0, Math.PI * 2.0, rOut, rOut + aa, r, g, b, a, 0.0F, a, 0.0F, segments);
    }

    /**
     * Emits an arc with subpixel anti-aliasing on both radial edges and both diagonal end-caps.
     */
    private static void emitArcRibbon4AA(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                         double startAngle, double endAngle, float rIn, float rOut,
                                         int argb, float aa, int segments) {
        double span = endAngle - startAngle;
        if (span <= 1e-4) {
            return;
        }
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        float rMid = (rIn + rOut) * 0.5F;
        double dAngle = Math.min(span * 0.45, aa / Math.max(1.0F, rMid));
        double coreStart = startAngle + dAngle * 0.5;
        double coreEnd = endAngle - dAngle * 0.5;

        if (coreEnd > coreStart + 1e-4) {
            emitArcRadialAA(buffer, matrix, cx, cy, startAngle - dAngle * 0.5, coreStart,
                    rIn, rOut, aa, r, g, b, 0.0F, a, 1);
            emitArcRadialAA(buffer, matrix, cx, cy, coreStart, coreEnd,
                    rIn, rOut, aa, r, g, b, a, a, segments);
            emitArcRadialAA(buffer, matrix, cx, cy, coreEnd, endAngle + dAngle * 0.5,
                    rIn, rOut, aa, r, g, b, a, 0.0F, 1);
        } else {
            double mid = (startAngle + endAngle) * 0.5;
            float peak = a * (float) Math.min(1.0, span / Math.max(1e-4, dAngle));
            emitArcRadialAA(buffer, matrix, cx, cy, startAngle - dAngle * 0.5, mid,
                    rIn, rOut, aa, r, g, b, 0.0F, peak, 1);
            emitArcRadialAA(buffer, matrix, cx, cy, mid, endAngle + dAngle * 0.5,
                    rIn, rOut, aa, r, g, b, peak, 0.0F, 1);
        }
    }

    private static void emitArcRadialAA(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                        double a0, double a1, float rIn, float rOut, float aa,
                                        float r, float g, float b, float alphaStart, float alphaEnd, int segments) {
        emitArcBand(buffer, matrix, cx, cy, a0, a1, rIn - aa, rIn,
                r, g, b, 0.0F, alphaStart, 0.0F, alphaEnd, segments);
        emitArcBand(buffer, matrix, cx, cy, a0, a1, rIn, rOut,
                r, g, b, alphaStart, alphaStart, alphaEnd, alphaEnd, segments);
        emitArcBand(buffer, matrix, cx, cy, a0, a1, rOut, rOut + aa,
                r, g, b, alphaStart, 0.0F, alphaEnd, 0.0F, segments);
    }

    private static void emitArcBand(BufferBuilder buffer, Matrix4f matrix, float cx, float cy,
                                    double startAngle, double endAngle, float rIn, float rOut,
                                    float r, float g, float b,
                                    float aStartIn, float aStartOut, float aEndIn, float aEndOut, int segments) {
        for (int seg = 0; seg < segments; seg++) {
            float t0 = seg / (float) segments;
            float t1 = (seg + 1) / (float) segments;
            double a0 = startAngle + (endAngle - startAngle) * t0;
            double a1 = startAngle + (endAngle - startAngle) * t1;
            float cos0 = (float) Math.cos(a0);
            float sin0 = (float) Math.sin(a0);
            float cos1 = (float) Math.cos(a1);
            float sin1 = (float) Math.sin(a1);

            float ai0 = aStartIn + (aEndIn - aStartIn) * t0;
            float ao0 = aStartOut + (aEndOut - aStartOut) * t0;
            float ai1 = aStartIn + (aEndIn - aStartIn) * t1;
            float ao1 = aStartOut + (aEndOut - aStartOut) * t1;

            float ix0 = cx + cos0 * rIn, iy0 = cy + sin0 * rIn;
            float ox0 = cx + cos0 * rOut, oy0 = cy + sin0 * rOut;
            float ix1 = cx + cos1 * rIn, iy1 = cy + sin1 * rIn;
            float ox1 = cx + cos1 * rOut, oy1 = cy + sin1 * rOut;

            buffer.vertex(matrix, ox0, oy0, 0.0F).color(r, g, b, ao0).endVertex();
            buffer.vertex(matrix, ix0, iy0, 0.0F).color(r, g, b, ai0).endVertex();
            buffer.vertex(matrix, ox1, oy1, 0.0F).color(r, g, b, ao1).endVertex();

            buffer.vertex(matrix, ox1, oy1, 0.0F).color(r, g, b, ao1).endVertex();
            buffer.vertex(matrix, ix0, iy0, 0.0F).color(r, g, b, ai0).endVertex();
            buffer.vertex(matrix, ix1, iy1, 0.0F).color(r, g, b, ai1).endVertex();
        }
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
        float tx = dx / len;
        float ty = dy / len;
        float ux = -ty;
        float uy = tx;
        float nx = ux * halfWidth;
        float ny = uy * halfWidth;
        float fx = ux * (halfWidth + aa);
        float fy = uy * (halfWidth + aa);
        float capX = tx * (aa * 0.65F);
        float capY = ty * (aa * 0.65F);

        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        emitQuad(buffer, matrix, x1 + nx, y1 + ny, x1 - nx, y1 - ny, x2 + nx, y2 + ny, x2 - nx, y2 - ny, r, g, b, a, a);
        emitQuad(buffer, matrix, x1 + fx, y1 + fy, x1 + nx, y1 + ny, x2 + fx, y2 + fy, x2 + nx, y2 + ny, r, g, b, 0.0F, a);
        emitQuad(buffer, matrix, x1 - nx, y1 - ny, x1 - fx, y1 - fy, x2 - nx, y2 - ny, x2 - fx, y2 - fy, r, g, b, a, 0.0F);
        // End-cap AA fringes
        emitQuad(buffer, matrix, x1 - capX + nx, y1 - capY + ny, x1 - capX - nx, y1 - capY - ny,
                x1 + nx, y1 + ny, x1 - nx, y1 - ny, r, g, b, 0.0F, a);
        emitQuad(buffer, matrix, x2 + nx, y2 + ny, x2 - nx, y2 - ny,
                x2 + capX + nx, y2 + capY + ny, x2 + capX - nx, y2 + capY - ny, r, g, b, a, 0.0F);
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

    private static int lerpArgb(int from, int to, float t) {
        float clamped = Math.max(0.0F, Math.min(1.0F, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * clamped);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * clamped);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * clamped);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int multiplyAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0.0F, Math.min(1.0F, factor)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
