package com.example.examplemod.client.detector;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.detector.RadarClientState;
import com.example.examplemod.detector.RadarContactsPacket;
import com.example.examplemod.detector.RadarSignal;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Locale;

/**
 * Renders the live 180-degree OLED sector radar directly onto the 3D Radar detector screen.
 * The opaque backing provides hand depth and the graphics blend on a single plane above it.
 */
public final class RadarScreenRenderer {
    private static final ResourceLocation SCREEN_TEX =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/watch/white.png");
    private static final RenderType SCREEN_BACKING = RenderType.entitySolid(SCREEN_TEX);
    private static final RenderType SCREEN_DISPLAY = DisplayRenderType.create();
    private static final int DISPLAY_LIGHT = LightTexture.pack(12, 8);
    private static final int SWEEP_LIGHT = LightTexture.pack(8, 5);

    // Centered model coordinates matching _dev/assets-source/items/detector-radar/build.py
    private static final float SCREEN_CENTER_X = (8.000000F - 8.0F) / 16.0F;
    private static final float SCREEN_CENTER_Y = (9.794238F - 8.0F) / 16.0F;
    private static final float SCREEN_CENTER_Z = (8.011387F - 8.0F) / 16.0F;
    private static final float SCREEN_TILT_DEG = 22.0F;
    private static final float WIDTH = 3.80F / 16.0F;
    private static final float HEIGHT = 2.40F / 16.0F;
    private static final float MIN_X = -WIDTH * 0.5F;
    private static final float MAX_X = WIDTH * 0.5F;
    private static final float MIN_Y = -HEIGHT * 0.5F;
    private static final float MAX_Y = HEIGHT * 0.5F;
    private static final float BACKING_Z = 0.0015F;
    private static final float DISPLAY_Z = BACKING_Z + 0.0040F;
    private static final float CENTER_X = 0.0F;
    private static final float BASELINE_Y = MIN_Y + HEIGHT * 0.095F;
    private static final float RADIUS_X = WIDTH * 0.425F;
    private static final float RADIUS_Y = HEIGHT * 0.85F;

    // Deep emerald-phosphor palette calibrated to _dev/assets-source/items/detector-radar/textures.py
    // under Zone shader grading and ACES highlight compression.
    private static final int SCREEN_BG = 0x0A1610;
    private static final int SWEEP_TAIL = 0x0B1B12;
    private static final int SWEEP_FILL = 0x17482A;
    private static final int GRID_INNER = 0x226839;
    private static final int GRID_OUTER = 0x35964F;
    private static final int PHOSPHOR = 0x4ED86C;
    private static final int BEAM = 0x62EC7E;
    private static final int ELEV_OFF = 0x173F25;

    private RadarScreenRenderer() { }

    public static void render(PoseStack pose, MultiBufferSource buffers, LocalPlayer player,
                              float partialTick, float powerGlow, int worldLight) {
        if (powerGlow <= 0.01F) return;

        float alpha = Mth.clamp(powerGlow, 0.0F, 1.0F);
        float time = player.tickCount + partialTick;
        pose.pushPose();
        try {
            pose.translate(SCREEN_CENTER_X, SCREEN_CENTER_Y, SCREEN_CENTER_Z);
            pose.mulPose(Axis.XP.rotationDegrees(-SCREEN_TILT_DEG));
            Matrix4f mat = pose.last().pose();
            Matrix3f norm = pose.last().normal();

            VertexConsumer solid = buffers.getBuffer(SCREEN_BACKING);
            int bgColor = scaleRgb(SCREEN_BG, alpha);
            quad(solid, mat, norm, MIN_X, MIN_Y, MAX_X, MAX_Y, BACKING_Z, bgColor, 255, worldLight);

            VertexConsumer display = buffers.getBuffer(SCREEN_DISPLAY);
            renderSweepSector(display, mat, norm, time, alpha);
            if (alpha < 0.95F) {
                float scanY = Mth.lerp(alpha, MIN_Y, MAX_Y);
                float h = HEIGHT * 0.045F;
                quad(display, mat, norm, MIN_X, Math.max(MIN_Y, scanY - h), MAX_X, Math.min(MAX_Y, scanY + h),
                        DISPLAY_Z, PHOSPHOR, (int) (160 * alpha * (1.0F - alpha)), DISPLAY_LIGHT);
            }

            renderGrid(display, mat, norm, alpha);
            renderSweepLine(display, mat, norm, time, alpha);

            List<RadarContactsPacket.Target> targets = RadarClientState.targets();
            double px = Mth.lerp(partialTick, player.xo, player.getX());
            double py = Mth.lerp(partialTick, player.yo, player.getY());
            double pz = Mth.lerp(partialTick, player.zo, player.getZ());
            float yawRad = (float) Math.toRadians(Mth.lerp(partialTick, player.yRotO, player.getYRot()));
            float fwdX = -Mth.sin(yawRad);
            float fwdZ = Mth.cos(yawRad);
            float rightX = -Mth.cos(yawRad);
            float rightZ = -Mth.sin(yawRad);

            RadarContactsPacket.Target nearest = null;
            double nearestDist = Double.MAX_VALUE;

            for (RadarContactsPacket.Target t : targets) {
                double dx = t.x() - px;
                double dy = t.y() - py;
                double dz = t.z() - pz;
                double horizDist = Math.hypot(dx, dz);
                double dist3d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist3d > RadarSignal.RANGE) continue;

                float fwd = (float) (dx * fwdX + dz * fwdZ);
                float rgt = (float) (dx * rightX + dz * rightZ);
                float relAngle = (float) Math.atan2(rgt, fwd);

                float clampedAngle = Mth.clamp(relAngle, -Mth.HALF_PI, Mth.HALF_PI);
                boolean behind = Math.abs(relAngle) > Mth.HALF_PI;
                float normR = (float) Mth.clamp(horizDist / RadarSignal.RANGE, 0.08, 0.96);
                float dotX = plotX(clampedAngle, normR);
                float dotY = plotY(clampedAngle, normR);
                int opacity = (int) ((behind ? 165 : 245) * alpha);
                int color = tierColor(t.tier(), time);
                float dotR = HEIGHT * (t.tier() >= 2 ? 0.030F : 0.024F);
                quad(display, mat, norm, dotX - dotR * 1.45F, dotY - dotR * 1.45F,
                        dotX + dotR * 1.45F, dotY + dotR * 1.45F,
                        DISPLAY_Z, color, opacity / 3, DISPLAY_LIGHT);
                quad(display, mat, norm, dotX - dotR, dotY - dotR, dotX + dotR, dotY + dotR,
                        DISPLAY_Z, color, opacity, DISPLAY_LIGHT);

                if (dist3d < nearestDist) {
                    nearestDist = dist3d;
                    nearest = t;
                }
            }

            int elevation = -1;
            if (nearest != null) {
                double height = nearest.y() - py;
                elevation = height > 2.5 ? 2 : height < -2.5 ? 0 : 1;
            }
            renderElevation(display, mat, norm, elevation, alpha);

            if (alpha > 0.25F) {
                Font font = Minecraft.getInstance().font;
                String distance = nearest != null ? String.format(Locale.ROOT, "%.1f", nearestDist) : "---";
                int textColor = ((int) (240 * alpha) << 24) | PHOSPHOR;

                pose.translate(MIN_X + WIDTH * 0.048F, MAX_Y - HEIGHT * 0.050F, DISPLAY_Z);
                float textScale = HEIGHT * 0.0175F;
                pose.scale(textScale, -textScale, textScale);
                font.drawInBatch(distance, 0, 0, textColor, false, pose.last().pose(),
                        buffers, Font.DisplayMode.NORMAL, 0, DISPLAY_LIGHT);
            }
        } finally {
            pose.popPose();
        }
    }

    private static void renderSweepSector(VertexConsumer display, Matrix4f mat, Matrix3f norm, float time, float alpha) {
        float angle = sweepAngle(time);
        float tail = Math.max(-Mth.HALF_PI, angle - 0.50F);
        int opacity = (int) (210 * alpha);
        int segments = 14;
        for (int i = 0; i < segments; i++) {
            float t0 = (float) i / segments;
            float t1 = (float) (i + 1) / segments;
            float a0 = Mth.lerp(t0, tail, angle);
            float a1 = Mth.lerp(t1, tail, angle);
            int c0 = lerpRgb(SWEEP_TAIL, SWEEP_FILL, t0 * t0);
            int c1 = lerpRgb(SWEEP_TAIL, SWEEP_FILL, t1 * t1);
            vertex(display, mat, norm, CENTER_X, BASELINE_Y, DISPLAY_Z, c1, opacity, SWEEP_LIGHT);
            vertex(display, mat, norm, plotX(a1, 0.99F), plotY(a1, 0.99F), DISPLAY_Z, c1, opacity, SWEEP_LIGHT);
            vertex(display, mat, norm, plotX(a0, 0.99F), plotY(a0, 0.99F), DISPLAY_Z, c0, opacity, SWEEP_LIGHT);
            vertex(display, mat, norm, CENTER_X, BASELINE_Y, DISPLAY_Z, c1, opacity, SWEEP_LIGHT);
        }
    }

    private static float sweepAngle(float time) {
        return ((time % 40.0F) / 40.0F - 0.5F) * Mth.PI;
    }

    private static void renderGrid(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float alpha) {
        float stroke = HEIGHT * 0.009F;
        arc(vc, mat, norm, 0.36F, stroke, GRID_INNER, (int) (210 * alpha));
        arc(vc, mat, norm, 0.68F, stroke, GRID_INNER, (int) (220 * alpha));
        arc(vc, mat, norm, 1.0F, stroke * 1.15F, GRID_OUTER, (int) (240 * alpha));

        line(vc, mat, norm, CENTER_X - RADIUS_X, BASELINE_Y, CENTER_X + RADIUS_X, BASELINE_Y,
                stroke * 1.10F, GRID_OUTER, (int) (235 * alpha));
        line(vc, mat, norm, CENTER_X, BASELINE_Y, plotX(0.0F, 1.03F), plotY(0.0F, 1.03F),
                stroke * 0.90F, GRID_INNER, (int) (210 * alpha));
        for (float angle : new float[]{-Mth.PI * 0.25F, Mth.PI * 0.25F}) {
            line(vc, mat, norm, CENTER_X, BASELINE_Y, plotX(angle, 1.0F), plotY(angle, 1.0F),
                    stroke * 0.78F, GRID_INNER, (int) (145 * alpha));
        }

        for (int i = -3; i <= 3; i++) {
            float angle = i * (Mth.PI / 8.0F);
            line(vc, mat, norm, plotX(angle, 0.96F), plotY(angle, 0.96F),
                    plotX(angle, 1.04F), plotY(angle, 1.04F), stroke * 0.85F,
                    GRID_OUTER, (int) ((i == 0 ? 235 : 185) * alpha));
        }

        float origin = HEIGHT * 0.013F;
        quad(vc, mat, norm, CENTER_X - origin, BASELINE_Y - origin, CENTER_X + origin, BASELINE_Y + origin,
                DISPLAY_Z, PHOSPHOR, (int) (235 * alpha), DISPLAY_LIGHT);
    }

    private static void renderSweepLine(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float time, float alpha) {
        float angle = sweepAngle(time);
        line(vc, mat, norm, CENTER_X, BASELINE_Y, plotX(angle, 1.0F), plotY(angle, 1.0F),
                HEIGHT * 0.007F, BEAM, (int) (230 * alpha));
    }

    private static void renderElevation(VertexConsumer vc, Matrix4f mat, Matrix3f norm, int activeBar, float alpha) {
        float right = MAX_X - WIDTH * 0.048F;
        float lowest = MAX_Y - HEIGHT * 0.189F;
        for (int i = 0; i < 3; i++) {
            float y = lowest + HEIGHT * 0.056F * i;
            boolean active = i == activeBar;
            float barW = WIDTH * (0.075F + i * 0.018F);
            quad(vc, mat, norm, right - barW, y, right, y + HEIGHT * 0.028F, DISPLAY_Z,
                    active ? PHOSPHOR : ELEV_OFF, (int) ((active ? 240 : 175) * alpha), DISPLAY_LIGHT);
        }
    }

    private static float plotX(float angle, float range) {
        return CENTER_X + Mth.sin(angle) * RADIUS_X * range;
    }

    private static float plotY(float angle, float range) {
        return BASELINE_Y + Mth.cos(angle) * RADIUS_Y * range;
    }

    private static int tierColor(byte tier, float time) {
        if (tier >= 3) {
            float pulse = 0.78F + 0.22F * Mth.sin(time * 0.45F);
            return ((int) (245 * pulse) << 16) | ((int) (208 * pulse) << 8) | 64;
        }
        if (tier == 2) {
            return 0xF0A432;
        }
        if (tier == 1) {
            return 0x3AD8A8;
        }
        return 0x62E876;
    }

    private static int lerpRgb(int a, int b, float t) {
        int r = (int) Mth.lerp(t, (a >> 16) & 255, (b >> 16) & 255);
        int g = (int) Mth.lerp(t, (a >> 8) & 255, (b >> 8) & 255);
        int bl = (int) Mth.lerp(t, a & 255, b & 255);
        return (r << 16) | (g << 8) | bl;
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

    private static void line(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float x0, float y0,
                             float x1, float y1, float halfWidth, int color, int alpha) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-6F) return;
        float nx = -dy / len * halfWidth;
        float ny = dx / len * halfWidth;
        vertex(vc, mat, norm, x0 + nx, y0 + ny, DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
        vertex(vc, mat, norm, x0 - nx, y0 - ny, DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
        vertex(vc, mat, norm, x1 - nx, y1 - ny, DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
        vertex(vc, mat, norm, x1 + nx, y1 + ny, DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
    }

    private static void arc(VertexConsumer vc, Matrix4f mat, Matrix3f norm, float range,
                            float halfWidth, int color, int alpha) {
        float inner = range - halfWidth / RADIUS_X;
        float outer = range + halfWidth / RADIUS_X;
        int segments = 48;
        for (int i = 0; i < segments; i++) {
            float a0 = -Mth.HALF_PI + Mth.PI * i / segments;
            float a1 = -Mth.HALF_PI + Mth.PI * (i + 1) / segments;
            vertex(vc, mat, norm, plotX(a0, inner), plotY(a0, inner), DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
            vertex(vc, mat, norm, plotX(a1, inner), plotY(a1, inner), DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
            vertex(vc, mat, norm, plotX(a1, outer), plotY(a1, outer), DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
            vertex(vc, mat, norm, plotX(a0, outer), plotY(a0, outer), DISPLAY_Z, color, alpha, DISPLAY_LIGHT);
        }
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
            super("radar_display", () -> {}, () -> {});
        }

        private static RenderType create() {
            // Blend coplanar graphics in submission order so overlaps stay stable as the item moves.
            return RenderType.create("radar_display", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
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
