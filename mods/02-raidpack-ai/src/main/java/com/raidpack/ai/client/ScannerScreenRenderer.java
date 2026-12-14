package com.raidpack.ai.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.ai.events.AnomalyScannerItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Renders a live diegetic OLED screen (status, anomaly spectrum, and smooth 20-segment
 * progress bar) directly onto the recessed front glass of the AS-4M 3D scanner model.
 */
public final class ScannerScreenRenderer {
    private static final ResourceLocation SCREEN_TEX =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/watch/white.png");
    private static final ResourceLocation CORONA_TEX = EventEquipmentMesh.texture("corona");
    private static final RenderType SCREEN_BACKING = RenderType.entitySolid(SCREEN_TEX);
    private static final RenderType SCREEN_DISPLAY = DisplayRenderType.create();
    private static final int DISPLAY_LIGHT = LightTexture.pack(13, 9);

    // Exact centered OBJ coordinates of the 'glow' face in anomaly_scanner.obj:
    // x: [0.3391, 0.6609] -> center 0.0, width 0.3218
    // y: [0.3819, 0.5369] -> center -0.0406, height 0.1550
    // z: 0.3181           -> -0.1819, normal (0, 0, -1)
    private static final float SCREEN_CENTER_X = 0.0F;
    private static final float SCREEN_CENTER_Y = -0.0406F;
    private static final float SCREEN_CENTER_Z = -0.1819F;
    private static final float WIDTH = 0.308F;
    private static final float HEIGHT = 0.144F;
    private static final float MIN_X = -WIDTH * 0.5F;
    private static final float MAX_X = WIDTH * 0.5F;
    private static final float MIN_Y = -HEIGHT * 0.5F;
    private static final float MAX_Y = HEIGHT * 0.5F;
    private static final float BACKING_Z = 0.0020F;
    private static final float DISPLAY_Z = 0.0046F;

    // Exact centered OBJ coordinates of the 'beacon' antenna tip in anomaly_scanner.obj.
    private static final float BEACON_X = 0.1093F;
    private static final float BEACON_Y = 0.4570F;
    private static final float BEACON_Z = 0.0469F;

    // Palette matching Project Y graphite/amber/emerald instrument styling.
    private static final int SCREEN_BG = 0x091210;
    private static final int BORDER_DIM = 0x243832;
    private static final int TRACK_BG = 0x12201C;
    private static final int TRACK_SLOT = 0x1D302A;
    private static final int AMBER_DIM = 0xB8934E;
    private static final int AMBER_BRIGHT = 0xF4B949;
    private static final int AMBER_GLINT = 0xFFE39E;
    private static final int EMERALD_MID = 0x39B866;
    private static final int EMERALD_BRIGHT = 0x62E884;
    private static final int DANGER_RED = 0xE65645;
    private static final int DANGER_DIM = 0x6B2620;

    private ScannerScreenRenderer() { }

    public static void render(PoseStack pose, MultiBufferSource buffers, float time,
                              float powerGlow, int state, float progressPct, int worldLight) {
        if (powerGlow <= 0.01F) return;

        float alpha = Mth.clamp(powerGlow, 0.0F, 1.0F);
        float pct = Mth.clamp(progressPct, 0.0F, 100.0F);
        int shownPct = Math.round(pct);

        pose.pushPose();
        try {
            pose.translate(SCREEN_CENTER_X, SCREEN_CENTER_Y, SCREEN_CENTER_Z);
            // Flip around Y so +Z points out of the screen toward the viewer and +X goes left-to-right.
            pose.mulPose(Axis.YP.rotationDegrees(180.0F));
            Matrix4f mat = pose.last().pose();
            Matrix3f norm = pose.last().normal();

            // 1. Opaque dark screen backing
            VertexConsumer solid = buffers.getBuffer(SCREEN_BACKING);
            quad(solid, mat, norm, MIN_X, MIN_Y, MAX_X, MAX_Y, BACKING_Z, scaleRgb(SCREEN_BG, alpha), 255, worldLight);

            // 2. Emissive instrument graphics
            VertexConsumer display = buffers.getBuffer(SCREEN_DISPLAY);
            int accent = accentColor(state);
            float padX = WIDTH * 0.048F;
            float padY = HEIGHT * 0.075F;

            // Subtle frame corners & outline
            float border = HEIGHT * 0.018F;
            int borderColor = state == AnomalyScannerItem.STATE_DONE ? EMERALD_MID
                    : state == AnomalyScannerItem.STATE_INTERFERENCE ? DANGER_DIM : BORDER_DIM;
            int borderAlpha = (int) (180 * alpha);
            quad(display, mat, norm, MIN_X, MAX_Y - border, MAX_X, MAX_Y, DISPLAY_Z, borderColor, borderAlpha, DISPLAY_LIGHT);
            quad(display, mat, norm, MIN_X, MIN_Y, MAX_X, MIN_Y + border, DISPLAY_Z, borderColor, borderAlpha, DISPLAY_LIGHT);
            quad(display, mat, norm, MIN_X, MIN_Y, MIN_X + border, MAX_Y, DISPLAY_Z, borderColor, borderAlpha, DISPLAY_LIGHT);
            quad(display, mat, norm, MAX_X - border, MIN_Y, MAX_X, MAX_Y, DISPLAY_Z, borderColor, borderAlpha, DISPLAY_LIGHT);

            // Status indicator dot (top-left)
            float dotSize = HEIGHT * 0.068F;
            float dotX = MIN_X + padX;
            float dotY = MAX_Y - padY - dotSize * 1.15F;
            float dotPulse = switch (state) {
                case AnomalyScannerItem.STATE_SCANNING -> 0.55F + 0.45F * Mth.sin(time * 0.45F);
                case AnomalyScannerItem.STATE_INTERFERENCE -> (time % 8.0F) < 4.0F ? 1.0F : 0.25F;
                case AnomalyScannerItem.STATE_DONE -> 1.0F;
                default -> 0.35F + 0.25F * Mth.sin(time * 0.14F);
            };
            quad(display, mat, norm, dotX, dotY, dotX + dotSize, dotY + dotSize,
                    DISPLAY_Z, accent, (int) (245 * dotPulse * alpha), DISPLAY_LIGHT);

            // 3. Live anomaly field spectrum bars (middle band)
            renderSpectrum(display, mat, norm, time, alpha, state, pct,
                    MIN_X + padX, MIN_Y + HEIGHT * 0.38F, MAX_X - padX, MAX_Y - HEIGHT * 0.31F);

            // 4. Prominent 20-segment progress bar (bottom band)
            renderProgressBar(display, mat, norm, time, alpha, state, pct,
                    MIN_X + padX, MIN_Y + padY + HEIGHT * 0.02F, MAX_X - padX, MIN_Y + HEIGHT * 0.30F);

            // 5. Crisp status label & percentage readout (top band)
            if (alpha > 0.25F) {
                Font font = Minecraft.getInstance().font;
                String statusText = statusLabel(state);
                String pctText = shownPct + "%";
                int textAlpha = (int) (240 * alpha);
                int statusColor = (textAlpha << 24) | accent;
                int pctColor = (textAlpha << 24) | (state == AnomalyScannerItem.STATE_DONE ? EMERALD_BRIGHT : 0xEFECE4);

                float textScale = HEIGHT * 0.0235F;
                float textTopY = MAX_Y - padY - HEIGHT * 0.012F;

                pose.pushPose();
                pose.translate(dotX + dotSize + WIDTH * 0.026F, textTopY, DISPLAY_Z + 0.0005F);
                pose.scale(textScale, -textScale, textScale);
                font.drawInBatch(statusText, 0, 0, statusColor, false, pose.last().pose(),
                        buffers, Font.DisplayMode.NORMAL, 0, DISPLAY_LIGHT);
                pose.popPose();

                int pctWidth = font.width(pctText);
                pose.pushPose();
                pose.translate(MAX_X - padX - pctWidth * textScale, textTopY, DISPLAY_Z + 0.0005F);
                pose.scale(textScale, -textScale, textScale);
                font.drawInBatch(pctText, 0, 0, pctColor, false, pose.last().pose(),
                        buffers, Font.DisplayMode.NORMAL, 0, DISPLAY_LIGHT);
                pose.popPose();
            }
        } finally {
            pose.popPose();
        }
    }

    /** Renders the physical LED glow on the scanner's antenna tip while held in first person. */
    public static void renderBeaconLed(PoseStack pose, MultiBufferSource buffers, float time, int state) {
        int coreColor;
        int haloColor;
        float intensity;
        switch (state) {
            case AnomalyScannerItem.STATE_SCANNING -> {
                float phase = (time % 14.0F) / 14.0F;
                intensity = phase < 0.35F ? 0.55F + 0.45F * Mth.sin(phase / 0.35F * Mth.PI) : 0.38F;
                coreColor = 0xFFD97A;
                haloColor = 0xF4A430;
            }
            case AnomalyScannerItem.STATE_DONE -> {
                intensity = 0.85F;
                coreColor = 0xA8FFBE;
                haloColor = 0x4ED86C;
            }
            case AnomalyScannerItem.STATE_INTERFERENCE -> {
                intensity = (time % 6.0F) < 3.0F ? 1.0F : 0.18F;
                coreColor = 0xFF9C8E;
                haloColor = 0xE64538;
            }
            default -> {
                float cycle = time % 40.0F;
                intensity = cycle < 5.0F ? 0.20F + 0.55F * Mth.sin(cycle / 5.0F * Mth.PI) : 0.18F;
                coreColor = 0xE8B464;
                haloColor = 0xC47B2B;
            }
        }
        pose.pushPose();
        try {
            pose.translate(BEACON_X, BEACON_Y, BEACON_Z);
            pose.mulPose(Axis.YP.rotationDegrees(180.0F));
            VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentEmissive(CORONA_TEX));
            PoseStack.Pose p = pose.last();
            int haloA = Math.max(1, Math.min(255, (int) (intensity * 105.0F)));
            int coreA = Math.max(1, Math.min(255, (int) (intensity * 225.0F)));
            drawCoronaQuad(out, p, 0.052F + intensity * 0.022F, (haloA << 24) | haloColor);
            drawCoronaQuad(out, p, 0.024F + intensity * 0.008F, (coreA << 24) | coreColor);
        } finally {
            pose.popPose();
        }
    }

    private static void drawCoronaQuad(VertexConsumer out, PoseStack.Pose p, float r, int argb) {
        int a = (argb >>> 24) & 255;
        int red = (argb >> 16) & 255;
        int green = (argb >> 8) & 255;
        int blue = argb & 255;
        out.vertex(p.pose(), -r, -r, 0).color(red, green, blue, a).uv(0, 1)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(p.normal(), 0, 0, 1).endVertex();
        out.vertex(p.pose(), r, -r, 0).color(red, green, blue, a).uv(1, 1)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(p.normal(), 0, 0, 1).endVertex();
        out.vertex(p.pose(), r, r, 0).color(red, green, blue, a).uv(1, 0)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(p.normal(), 0, 0, 1).endVertex();
        out.vertex(p.pose(), -r, r, 0).color(red, green, blue, a).uv(0, 0)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(p.normal(), 0, 0, 1).endVertex();
    }

    private static void renderSpectrum(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float time, float alpha,
                                       int state, float pct, float x0, float y0, float x1, float y1) {
        int bars = 16;
        float totalW = x1 - x0;
        float gap = totalW * 0.016F;
        float barW = (totalW - gap * (bars - 1)) / bars;
        float maxH = y1 - y0;

        // Baseline trace
        quad(vc, mat, norm, x0, y0, x1, y0 + maxH * 0.06F, DISPLAY_Z, BORDER_DIM, (int) (140 * alpha), DISPLAY_LIGHT);

        for (int i = 0; i < bars; i++) {
            float u = (float) i / (bars - 1);
            float level;
            int color;
            switch (state) {
                case AnomalyScannerItem.STATE_SCANNING -> {
                    float envelope = 0.55F + 0.45F * Mth.sin(u * Mth.PI);
                    float waveA = 0.5F + 0.5F * Mth.sin(time * 0.34F + i * 0.72F);
                    float waveB = 0.5F + 0.5F * Mth.cos(time * 0.58F - i * 1.15F);
                    level = Mth.clamp((0.22F + 0.78F * (waveA * 0.62F + waveB * 0.38F)) * envelope, 0.14F, 1.0F);
                    color = level > 0.72F ? AMBER_GLINT : AMBER_BRIGHT;
                }
                case AnomalyScannerItem.STATE_DONE -> {
                    float settled = 0.42F + 0.34F * Mth.sin(u * Mth.PI) + 0.08F * Mth.sin(i * 1.3F);
                    level = Mth.clamp(settled, 0.25F, 0.85F);
                    color = EMERALD_BRIGHT;
                }
                case AnomalyScannerItem.STATE_INTERFERENCE -> {
                    float spike = Math.abs(Mth.sin(time * 1.35F + i * 2.17F));
                    level = 0.18F + 0.82F * spike * spike;
                    color = DANGER_RED;
                }
                default -> {
                    float idle = 0.12F + 0.10F * (0.5F + 0.5F * Mth.sin(time * 0.10F + i * 0.55F));
                    // Show a subtle quiet baseline if partial telemetry is already stored.
                    level = idle + (pct > 0.5F ? 0.06F : 0.0F);
                    color = AMBER_DIM;
                }
            }
            float bx = x0 + i * (barW + gap);
            float bh = Math.max(maxH * 0.10F, maxH * level);
            int barAlpha = (int) ((state == AnomalyScannerItem.STATE_IDLE ? 150 : 225) * alpha);
            quad(vc, mat, norm, bx, y0, bx + barW, y0 + bh, DISPLAY_Z, color, barAlpha, DISPLAY_LIGHT);
        }
    }

    private static void renderProgressBar(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float time, float alpha,
                                          int state, float pct, float x0, float y0, float x1, float y1) {
        float h = y1 - y0;
        float inset = h * 0.14F;
        // Recessed track backing
        quad(vc, mat, norm, x0, y0, x1, y1, DISPLAY_Z, TRACK_BG, (int) (225 * alpha), DISPLAY_LIGHT);

        int segments = 20;
        float innerX0 = x0 + inset;
        float innerX1 = x1 - inset;
        float innerY0 = y0 + inset;
        float innerY1 = y1 - inset;
        float totalW = innerX1 - innerX0;
        float gap = totalW * 0.012F;
        float segW = (totalW - gap * (segments - 1)) / segments;
        float filled = (pct / 100.0F) * segments;
        float glintPos = (time * 0.32F) % (segments + 4.0F);

        for (int i = 0; i < segments; i++) {
            float sx0 = innerX0 + i * (segW + gap);
            float sx1 = sx0 + segW;
            float fillFrac = Mth.clamp(filled - i, 0.0F, 1.0F);
            // Empty slot marker
            quad(vc, mat, norm, sx0, innerY0, sx1, innerY1, DISPLAY_Z, TRACK_SLOT, (int) (180 * alpha), DISPLAY_LIGHT);
            if (fillFrac > 0.01F) {
                int color;
                if (state == AnomalyScannerItem.STATE_DONE) {
                    color = EMERALD_BRIGHT;
                } else if (state == AnomalyScannerItem.STATE_INTERFERENCE) {
                    color = DANGER_RED;
                } else if (state == AnomalyScannerItem.STATE_SCANNING) {
                    float dist = Math.abs(i - glintPos);
                    color = dist < 1.6F ? AMBER_GLINT : AMBER_BRIGHT;
                } else {
                    color = AMBER_DIM;
                }
                float fillRight = Mth.lerp(fillFrac, sx0, sx1);
                int segAlpha = (int) ((state == AnomalyScannerItem.STATE_IDLE ? 195 : 245) * alpha);
                quad(vc, mat, norm, sx0, innerY0, fillRight, innerY1, DISPLAY_Z, color, segAlpha, DISPLAY_LIGHT);
            }
        }
    }

    private static int accentColor(int state) {
        return switch (state) {
            case AnomalyScannerItem.STATE_SCANNING -> AMBER_BRIGHT;
            case AnomalyScannerItem.STATE_DONE -> EMERALD_BRIGHT;
            case AnomalyScannerItem.STATE_INTERFERENCE -> DANGER_RED;
            default -> AMBER_DIM;
        };
    }

    private static String statusLabel(int state) {
        String key = switch (state) {
            case AnomalyScannerItem.STATE_SCANNING -> "ui.raidpack.scanner.screen.scan";
            case AnomalyScannerItem.STATE_DONE -> "ui.raidpack.scanner.screen.done";
            case AnomalyScannerItem.STATE_INTERFERENCE -> "ui.raidpack.scanner.screen.jam";
            default -> "ui.raidpack.scanner.screen.idle";
        };
        return Component.translatable(key).getString();
    }

    private static int scaleRgb(int color, float scale) {
        int r = (int) (((color >> 16) & 255) * scale);
        int g = (int) (((color >> 8) & 255) * scale);
        int b = (int) ((color & 255) * scale);
        return (r << 16) | (g << 8) | b;
    }

    private static void quad(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float x0, float y0,
                             float x1, float y1, float z, int color, int alpha, int light) {
        vertex(vc, mat, norm, x0, y1, z, color, alpha, light);
        vertex(vc, mat, norm, x0, y0, z, color, alpha, light);
        vertex(vc, mat, norm, x1, y0, z, color, alpha, light);
        vertex(vc, mat, norm, x1, y1, z, color, alpha, light);
    }

    private static void vertex(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float x, float y, float z,
                               int color, int alpha, int light) {
        vc.vertex(mat, x, y, z)
                .color((color >> 16) & 255, (color >> 8) & 255, color & 255, alpha)
                .uv(0.5F, 0.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(norm, 0.0F, 0.0F, 1.0F)
                .endVertex();
    }

    private static final class DisplayRenderType extends RenderStateShard {
        private DisplayRenderType() {
            super("scanner_display", () -> {}, () -> {});
        }

        private static RenderType create() {
            return RenderType.create("scanner_display", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    256, false, false, RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                            .setTextureState(new TextureStateShard(SCREEN_TEX, false, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .setOverlayState(OVERLAY)
                            .createCompositeState(false));
        }
    }
}
