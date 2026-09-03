package com.example.examplemod.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import net.minecraftforge.fml.earlydisplay.DisplayWindow;
import net.minecraftforge.fml.earlydisplay.ElementShader;
import net.minecraftforge.fml.earlydisplay.QuadHelper;
import net.minecraftforge.fml.earlydisplay.RenderElement;
import net.minecraftforge.fml.earlydisplay.SimpleBufferBuilder;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;

/**
 * Rendering hooks for Forge's pre-Minecraft loading window.
 *
 * <p>The early display is not a regular Minecraft screen: it owns its own
 * framebuffer and shader. This helper deliberately uses the same public Forge
 * primitives so the Zone artwork appears underneath Forge's native progress
 * and memory indicators.</p>
 */
public final class EarlyStalkerDisplay {
    private static final int TEXTURE_2D = 0x0DE1;
    private static final int RGBA = 0x1908;
    private static final int UNSIGNED_BYTE = 0x1401;
    private static final int TEXTURE_MIN_FILTER = 0x2801;
    private static final int TEXTURE_MAG_FILTER = 0x2800;
    private static final int LINEAR = 0x2601;
    private static final int TEXTURE8 = 0x84C8;
    private static final int TEXTURE0 = 0x84C0;

    private static final String BACKGROUND_RESOURCE =
            "assets/examplemod/textures/gui/project_y_title_background.png";
    private static final SimpleBufferBuilder BACKGROUND_BUFFER = new SimpleBufferBuilder(16);
    private static final SimpleBufferBuilder OVERLAY_BUFFER = new SimpleBufferBuilder(16);
    private static final SimpleBufferBuilder ICON_BUFFER = new SimpleBufferBuilder(256);

    private static int backgroundTexture;
    private static boolean backgroundLoadAttempted;
    private static boolean backgroundLoadFailed;

    private EarlyStalkerDisplay() {
    }

    /** Draws after Forge clears the framebuffer and before its native elements render. */
    public static void drawBackground(DisplayWindow window) {
        if (backgroundLoadFailed) {
            return;
        }

        try {
            RenderElement.DisplayContext context = window.context();
            if (!backgroundLoadAttempted) {
                backgroundTexture = loadBackgroundTexture();
                backgroundLoadAttempted = true;
            }

            ElementShader shader = context.elementShader();
            shader.updateTextureUniform(8);
            shader.updateRenderTypeUniform(ElementShader.RenderType.TEXTURE);

            GL32C.glActiveTexture(TEXTURE8);
            GL32C.glBindTexture(TEXTURE_2D, backgroundTexture);

            float screenWidth = context.scaledWidth();
            float screenHeight = context.scaledHeight();
            float imageAspect = 1536.0F / 1024.0F;
            float screenAspect = screenWidth / screenHeight;
            float drawWidth = screenWidth;
            float drawHeight = screenHeight;
            float offsetX = 0.0F;
            float offsetY = 0.0F;

            if (screenAspect > imageAspect) {
                drawHeight = screenWidth / imageAspect;
                offsetY = (screenHeight - drawHeight) * 0.5F;
            } else {
                drawWidth = screenHeight * imageAspect;
                offsetX = (screenWidth - drawWidth) * 0.5F;
            }

            BACKGROUND_BUFFER.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR,
                    SimpleBufferBuilder.Mode.QUADS);
            // Keep the same top-to-bottom convention used by Forge's own
            // early-display texture elements.
            QuadHelper.loadQuad(BACKGROUND_BUFFER, offsetX, offsetX + drawWidth,
                    offsetY, offsetY + drawHeight, 0.0F, 1.0F, 0.0F, 1.0F, 0xFFFFFFFF);
            BACKGROUND_BUFFER.draw();

            GL32C.glBindTexture(TEXTURE_2D, 0);
            GL32C.glActiveTexture(TEXTURE0);

            shader.updateRenderTypeUniform(ElementShader.RenderType.BAR);
            OVERLAY_BUFFER.begin(SimpleBufferBuilder.Format.POS_COLOR,
                    SimpleBufferBuilder.Mode.QUADS);
            addQuad(OVERLAY_BUFFER, 0.0F, screenWidth, 0.0F, screenHeight, 0x8A08110D);
            OVERLAY_BUFFER.draw();
        } catch (Throwable error) {
            backgroundLoadFailed = true;
            System.err.println("Project Y early loading background disabled: " + error);
        }
    }

    /** Draws after Forge's elements so the animated marker replaces its anvil. */
    public static void drawRadiation(DisplayWindow window) {
        try {
            RenderElement.DisplayContext context = window.context();
            ElementShader shader = context.elementShader();
            shader.updateRenderTypeUniform(ElementShader.RenderType.BAR);

            int scale = Math.max(1, context.scale());
            float screenWidth = context.scaledWidth();
            float screenHeight = context.scaledHeight();
            float panelWidth = 132.0F * scale;
            float panelHeight = 132.0F * scale;
            float panelLeft = screenWidth - panelWidth - 4.0F * scale;
            float panelTop = screenHeight - panelHeight - 12.0F * scale;

            ICON_BUFFER.begin(SimpleBufferBuilder.Format.POS_COLOR,
                    SimpleBufferBuilder.Mode.QUADS);
            addQuad(ICON_BUFFER, panelLeft, screenWidth - 4.0F * scale,
                    panelTop, screenHeight - 12.0F * scale, 0xD0101915);
            ICON_BUFFER.draw();

            float centerX = screenWidth - 70.0F * scale;
            float centerY = screenHeight - 78.0F * scale;
            float radius = 42.0F * scale;
            float rotation = (System.nanoTime() % 2_400_000_000L)
                    / 2_400_000_000.0F * (float) (Math.PI * 2.0D);

            ICON_BUFFER.begin(SimpleBufferBuilder.Format.POS_COLOR,
                    SimpleBufferBuilder.Mode.TRIANGLES);
            addCircle(ICON_BUFFER, centerX, centerY, radius + 5.0F * scale,
                    0x3A9BAE69, 24);
            addRadiationBlades(ICON_BUFFER, centerX, centerY, radius,
                    13.0F * scale, rotation, 0xFFE2F0A0);
            addCircle(ICON_BUFFER, centerX, centerY, 11.0F * scale,
                    0xFF142018, 20);
            ICON_BUFFER.draw();
        } catch (Throwable error) {
            System.err.println("Project Y early radiation marker disabled: " + error);
        }
    }

    private static int loadBackgroundTexture() {
        int[] width = new int[1];
        int[] height = new int[1];
        int[] channels = new int[1];
        byte[] encoded;
        try (InputStream stream = EarlyStalkerDisplay.class.getResourceAsStream(
                "/" + BACKGROUND_RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Unable to find " + BACKGROUND_RESOURCE);
            }
            encoded = stream.readAllBytes();
        } catch (IOException error) {
            throw new IllegalStateException("Unable to read " + BACKGROUND_RESOURCE, error);
        }

        ByteBuffer encodedBuffer = MemoryUtil.memAlloc(encoded.length);
        encodedBuffer.put(encoded).flip();
        ByteBuffer pixels = null;
        try {
            pixels = STBImage.stbi_load_from_memory(encodedBuffer, width, height, channels, 4);
            if (pixels == null) {
                throw new IllegalStateException("Unable to decode " + BACKGROUND_RESOURCE);
            }

            int texture = GL32C.glGenTextures();
            GL32C.glActiveTexture(TEXTURE8);
            GL32C.glBindTexture(TEXTURE_2D, texture);
            GL32C.glTexParameteri(TEXTURE_2D, TEXTURE_MIN_FILTER, LINEAR);
            GL32C.glTexParameteri(TEXTURE_2D, TEXTURE_MAG_FILTER, LINEAR);
            GL32C.glTexImage2D(TEXTURE_2D, 0, RGBA, width[0], height[0], 0,
                    RGBA, UNSIGNED_BYTE, pixels);
            GL32C.glActiveTexture(TEXTURE0);
            return texture;
        } finally {
            if (pixels != null) {
                MemoryUtil.memFree(pixels);
            }
            MemoryUtil.memFree(encodedBuffer);
        }
    }

    private static void addQuad(SimpleBufferBuilder buffer, float left, float right,
                                float top, float bottom, int colour) {
        buffer.pos(left, top).colour(colour).endVertex();
        buffer.pos(right, top).colour(colour).endVertex();
        buffer.pos(left, bottom).colour(colour).endVertex();
        buffer.pos(right, bottom).colour(colour).endVertex();
    }

    private static void addRadiationBlades(SimpleBufferBuilder buffer, float centerX,
                                           float centerY, float outerRadius,
                                           float innerRadius, float rotation, int colour) {
        float bladeWidth = (float) Math.toRadians(27.0D);
        for (int blade = 0; blade < 3; blade++) {
            float start = rotation + blade * (float) (Math.PI * 2.0D / 3.0D) - bladeWidth;
            float end = rotation + blade * (float) (Math.PI * 2.0D / 3.0D) + bladeWidth;
            float innerStartX = centerX + (float) Math.cos(start) * innerRadius;
            float innerStartY = centerY + (float) Math.sin(start) * innerRadius;
            float innerEndX = centerX + (float) Math.cos(end) * innerRadius;
            float innerEndY = centerY + (float) Math.sin(end) * innerRadius;
            float outerStartX = centerX + (float) Math.cos(start) * outerRadius;
            float outerStartY = centerY + (float) Math.sin(start) * outerRadius;
            float outerEndX = centerX + (float) Math.cos(end) * outerRadius;
            float outerEndY = centerY + (float) Math.sin(end) * outerRadius;

            addTriangle(buffer, innerStartX, innerStartY, outerStartX, outerStartY,
                    outerEndX, outerEndY, colour);
            addTriangle(buffer, innerStartX, innerStartY, outerEndX, outerEndY,
                    innerEndX, innerEndY, colour);
        }
    }

    private static void addCircle(SimpleBufferBuilder buffer, float centerX, float centerY,
                                  float radius, int colour, int segments) {
        for (int segment = 0; segment < segments; segment++) {
            float start = (float) (segment * Math.PI * 2.0D / segments);
            float end = (float) ((segment + 1) * Math.PI * 2.0D / segments);
            addTriangle(buffer, centerX, centerY,
                    centerX + (float) Math.cos(start) * radius,
                    centerY + (float) Math.sin(start) * radius,
                    centerX + (float) Math.cos(end) * radius,
                    centerY + (float) Math.sin(end) * radius, colour);
        }
    }

    private static void addTriangle(SimpleBufferBuilder buffer, float x1, float y1,
                                    float x2, float y2, float x3, float y3, int colour) {
        buffer.pos(x1, y1).colour(colour).endVertex();
        buffer.pos(x2, y2).colour(colour).endVertex();
        buffer.pos(x3, y3).colour(colour).endVertex();
    }
}
