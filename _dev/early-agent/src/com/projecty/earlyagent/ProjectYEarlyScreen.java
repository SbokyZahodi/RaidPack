package com.projecty.earlyagent;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

import net.minecraftforge.fml.earlydisplay.ElementShader;
import net.minecraftforge.fml.earlydisplay.QuadHelper;
import net.minecraftforge.fml.earlydisplay.RenderElement;
import net.minecraftforge.fml.earlydisplay.RenderElement.DisplayContext;
import net.minecraftforge.fml.earlydisplay.SimpleBufferBuilder;
import net.minecraftforge.fml.earlydisplay.SimpleFont;
import net.minecraftforge.fml.loading.progress.ProgressMeter;
import net.minecraftforge.fml.loading.progress.StartupNotificationManager;
import static org.lwjgl.opengl.GL32C.*;

/**
 * Bytecode template transplanted into RenderElement, never loaded by the agent.
 * The backdrop includes the static branding; the smooth live text is rasterized
 * offscreen with Java2D (no native UI window). No Minecraft/Modern UI is loaded.
 */
final class ProjectYEarlyScreen {
    // Default JVM field values only: transplanting this template needs no <clinit>.
    private static int projectYBackdropTexture;
    private static int projectYPanelTexture;
    private static String projectYPanelLabel;
    private static int projectYPanelPercent;
    private static String projectYPanelQuote;
    private static String[] projectYReports;
    private static ByteBuffer projectYPixels;

    private ProjectYEarlyScreen() {}

    /** Field gossip from previous raids, rotated slowly on the loader panel. */
    private static String[] projectYReportList() {
        if (projectYReports == null) {
            projectYReports = new String[] {
                    "Идёшь по лесу — тишина. Плохая тишина.",
                    "Аномалия не прощает. Она просто есть.",
                    "Гейгер молчит — радуйся. Пока молчит.",
                    "Выброс пройдёт. Лишь бы успел под крышу.",
                    "Артефакт нашёл? Запомни, где поднял.",
                    "Слышать ворон — ничего не слышать.",
                    "Небо свои цвета перепутало.",
                    "Не иди в туман без мотки и верёвки.",
                    "Коты ночью поют. Это не коты.",
                    "Уйдёшь без рёбра — считай, повезло."
            };
        }
        return projectYReports;
    }

    private static void projectYRender(SimpleFont font, SimpleBufferBuilder buffer,
            DisplayContext context, int frame) {
        int alpha = Math.max(0, Math.min(255, RenderElement.globalAlpha));
        if (projectYBackdropTexture == 0) projectYLoadBackdrop();
        if (projectYBackdropTexture > 0) {
            projectYTexture(buffer, context, projectYBackdropTexture,
                    0, 0, context.width(), context.height(), alpha);
        } else {
            // A missing/corrupt art resource leaves a readable, branded loader.
            projectYBeginShapes(buffer, context);
            projectYQuad(buffer, 0, 0, context.width(), context.height(), context.scale(),
                    projectYColour(0x080D0E, alpha));
            buffer.draw();
            projectYText(font, buffer, context, "PROJECT Y", context.width() * 0.074F,
                    context.height() * 0.38F, 2.2F, projectYColour(0xF4F0E7, alpha));
            projectYText(font, buffer, context, "EXTRACTION / SURVIVAL", context.width() * 0.074F,
                    context.height() * 0.46F, 0.7F, projectYColour(0xE7B675, alpha));
        }

        List<ProgressMeter> meters = StartupNotificationManager.getCurrentProgress();
        String label = "Инициализация загрузчика";
        float progress = -1;
        if (!meters.isEmpty()) {
            ProgressMeter meter = meters.get(0);
            label = meter.label() == null ? meter.name() : meter.label().getText();
            if (meter.steps() > 0 && Float.isFinite(meter.progress())) {
                progress = Math.max(0, Math.min(1, meter.progress()));
            }
        }
        int percent = progress < 0 ? -1 : Math.round(progress * 100);
        String quote = projectYReportList()[(int) ((System.currentTimeMillis() / 9000L)
                % projectYReportList().length)];
        if (projectYPanelTexture == 0 || percent != projectYPanelPercent
                || !java.util.Objects.equals(label, projectYPanelLabel)
                || !java.util.Objects.equals(quote, projectYPanelQuote)) {
            projectYUpdatePanel(label, percent, quote);
        }
        float left = context.width() * 0.074F;
        float width = context.width() * 0.426F;
        float top = context.height() * 0.586F;
        if (projectYPanelTexture > 0) {
            projectYTexture(buffer, context, projectYPanelTexture, left, top,
                    width, width * 220 / 1440, alpha);
        } else {
            projectYText(font, buffer, context, "LOADING THE ZONE", left, top + 12,
                    0.7F, projectYColour(0xF4F0E7, alpha));
        }

        projectYBeginShapes(buffer, context);
        int scale = Math.max(1, context.scale());
        float barTop = top + context.height() * 0.055F;
        float barHeight = context.height() * 0.0045F;
        projectYQuad(buffer, left, barTop, left + width, barTop + barHeight, scale,
                projectYColour(0x49504D, alpha));
        float start = progress < 0 ? (1 + (float) Math.sin(frame * 0.045F)) * 0.38F : 0;
        float end = progress < 0 ? start + 0.24F : progress;
        if (end > start) {
            projectYQuad(buffer, left + width * start, barTop,
                    left + width * end, barTop + barHeight, scale,
                    projectYColour(0xE7B675, alpha));
            // A restrained warm edge underneath the moving fill.
            projectYQuad(buffer, left + width * start, barTop + barHeight,
                    left + width * end, barTop + barHeight + 1, scale,
                    projectYColour(0xE7B675, alpha / 5));
        }
        buffer.draw();
    }

    private static void projectYLoadBackdrop() {
        projectYBackdropTexture = -1;
        File agent = new File(System.getProperty("projecty.early.agent.path",
                "project-y-agent/project-y-early-agent.jar"));
        try (ZipFile archive = new ZipFile(agent)) {
            ZipEntry entry = archive.getEntry("assets/projecty/early_loading_background.png");
            if (entry == null) throw new IllegalStateException("Loading backdrop missing");
            try (InputStream input = archive.getInputStream(entry)) {
                BufferedImage image = ImageIO.read(input);
                if (image == null) throw new IllegalStateException("Loading backdrop is not a PNG");
                projectYBackdropTexture = projectYUpload(image, 0);
            }
        } catch (Exception error) {
            System.err.println("[project-y-early] backdrop unavailable: " + error);
        }
    }

    private static void projectYUpdatePanel(String label, int percent, String quote) {
        try {
            BufferedImage panel = new BufferedImage(1440, 220, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = panel.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
                graphics.setColor(new Color(0xE7B675));
                graphics.fillPolygon(new int[] {19, 36, 19, 2}, new int[] {5, 22, 39, 22}, 4);
                graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 32));
                graphics.setColor(new Color(0xF4F0E7));
                projectYSpacedText(graphics, "ПОДГОТОВКА ЗОНЫ", 82, 38, 6);
                if (percent >= 0) {
                    graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 50));
                    graphics.setColor(new Color(0xE7B675));
                    String text = percent + "%";
                    graphics.drawString(text, 1440 - graphics.getFontMetrics().stringWidth(text), 44);
                }
                // Field report from the ones who went and came back.
                graphics.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 30));
                graphics.setColor(new Color(0x8E968F));
                String flake = quote == null || quote.isBlank()
                        ? "Зона умеет ждать." : "«" + quote + "»";
                graphics.drawString(flake, 84, 132);
                graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 31));
                graphics.setColor(new Color(0xAEB9B5));
                FontMetrics metrics = graphics.getFontMetrics();
                String text = label == null || label.isBlank() ? "Загрузка ресурсов" : label;
                text = text.replace('\n', ' ').replace('\r', ' ');
                if (metrics.stringWidth(text) > 1420) {
                    while (!text.isEmpty() && metrics.stringWidth(text + "…") > 1420) {
                        text = text.substring(0, text.length() - 1);
                    }
                    text += "…";
                }
                graphics.drawString(text, 0, 184);
            } finally {
                graphics.dispose();
            }
            projectYPanelTexture = projectYUpload(panel, Math.max(0, projectYPanelTexture));
        } catch (Exception error) {
            projectYPanelTexture = -1;
            System.err.println("[project-y-early] live text unavailable: " + error);
        }
        // Rebuild only when a label or displayed integer percent changes, not every frame.
        projectYPanelLabel = label;
        projectYPanelPercent = percent;
    }

    private static void projectYSpacedText(Graphics2D graphics, String text, int x, int y, int tracking) {
        FontMetrics metrics = graphics.getFontMetrics();
        for (int index = 0; index < text.length(); index++) {
            char letter = text.charAt(index);
            graphics.drawString(String.valueOf(letter), x, y);
            x += metrics.charWidth(letter) + tracking;
        }
    }

    private static int projectYUpload(BufferedImage image, int texture) {
        int width = image.getWidth();
        int height = image.getHeight();
        int bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        if (projectYPixels == null || projectYPixels.capacity() < bytes) {
            projectYPixels = ByteBuffer.allocateDirect(bytes).order(ByteOrder.BIG_ENDIAN);
        }
        projectYPixels.clear();
        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        for (int pixel : pixels) projectYPixels.putInt((pixel << 8) | (pixel >>> 24));
        projectYPixels.flip();
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        int unpack = glGetInteger(GL_UNPACK_ALIGNMENT);
        int result = texture == 0 ? glGenTextures() : texture;
        try {
            glBindTexture(GL_TEXTURE_2D, result);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, projectYPixels);
            return result;
        } catch (RuntimeException error) {
            if (texture == 0) glDeleteTextures(result);
            throw error;
        } finally {
            glPixelStorei(GL_UNPACK_ALIGNMENT, unpack);
            glBindTexture(GL_TEXTURE_2D, previous);
            glActiveTexture(unit);
        }
    }

    private static void projectYTexture(SimpleBufferBuilder buffer, DisplayContext context,
            int texture, float x, float y, float width, float height, int alpha) {
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            context.elementShader().updateTextureUniform(0);
            context.elementShader().updateRenderTypeUniform(ElementShader.RenderType.TEXTURE);
            glBindTexture(GL_TEXTURE_2D, texture);
            buffer.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.QUADS);
            int scale = Math.max(1, context.scale());
            QuadHelper.loadQuad(buffer, x * scale, (x + width) * scale, y * scale, (y + height) * scale,
                    0, 1, 0, 1, projectYColour(0xFFFFFF, alpha));
            buffer.draw();
        } finally {
            glBindTexture(GL_TEXTURE_2D, previous);
            glActiveTexture(unit);
        }
    }

    private static void projectYBeginShapes(SimpleBufferBuilder buffer, DisplayContext context) {
        context.elementShader().updateTextureUniform(0);
        context.elementShader().updateRenderTypeUniform(ElementShader.RenderType.BAR);
        buffer.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.QUADS);
    }

    private static int projectYColour(int rgb, int alpha) {
        // Forge stores packed ABGR, whereas the project's palette uses RGB literals.
        return (Math.max(0, Math.min(255, alpha)) << 24)
                | ((rgb & 0xFF) << 16) | (rgb & 0xFF00) | ((rgb >>> 16) & 0xFF);
    }

    private static void projectYQuad(SimpleBufferBuilder buffer, float left, float top,
            float right, float bottom, int scale, int colour) {
        // Delegate indexed vertex order to Forge; hand-ordered corners caused a half-screen triangle.
        QuadHelper.loadQuad(buffer, left * scale, right * scale, top * scale, bottom * scale,
                0, 0, 0, 0, colour);
    }

    private static void projectYText(SimpleFont font, SimpleBufferBuilder buffer,
            DisplayContext context, String text, float x, float baseline, float size, int colour) {
        ElementShader shader = context.elementShader();
        float multiplier = size * Math.max(1, context.scale());
        shader.updateScreenSizeUniform(Math.round(context.scaledWidth() / multiplier),
                Math.round(context.scaledHeight() / multiplier));
        try {
            shader.updateTextureUniform(font.textureNumber());
            shader.updateRenderTypeUniform(ElementShader.RenderType.FONT);
            buffer.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.QUADS);
            font.generateVerticesForTexts(Math.round(x / size), Math.round(baseline / size - 24), buffer,
                    new SimpleFont.DisplayText(text, colour));
            buffer.draw();
        } finally {
            shader.updateScreenSizeUniform(context.scaledWidth(), context.scaledHeight());
        }
    }

    private static void projectYReleaseTextures() {
        if (projectYBackdropTexture > 0) glDeleteTextures(projectYBackdropTexture);
        if (projectYPanelTexture > 0) glDeleteTextures(projectYPanelTexture);
        projectYBackdropTexture = 0;
        projectYPanelTexture = 0;
        projectYPixels = null;
        projectYPanelLabel = null;
    }

    /** Pure sizing rule, copied into DisplayWindow as well as the renderer template. */
    private static int projectYFramebufferScale(int width, int height) {
        // Keep enough samples for a later fullscreen handoff even if Forge starts
        // in an 854x480 window. Cap at four to bound the startup render target.
        int required = (int) Math.ceil(Math.max(width / 854.0, height / 480.0));
        return Math.max(3, Math.min(4, required));
    }

    /** Copied into DisplayWindow.close, while its OpenGL context is still current. */
    private static void projectYClose() {
        try {
            Method cleanup = RenderElement.class.getDeclaredMethod("projectYReleaseTextures");
            cleanup.setAccessible(true);
            cleanup.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // RenderElement may be stock if its fail-open transformation was skipped.
        }
    }
}
