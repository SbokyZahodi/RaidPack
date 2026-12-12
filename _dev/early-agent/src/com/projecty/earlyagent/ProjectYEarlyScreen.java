package com.projecty.earlyagent;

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
 * The backdrop is text-free and the loading indicator carries no text at all.
 * No Minecraft/Modern UI is loaded.
 */
final class ProjectYEarlyScreen {
    // Default JVM field values only: transplanting this template needs no <clinit>.
    private static int projectYBackdropTexture;
    private static ByteBuffer projectYPixels;
    private static long projectYAnimationStart;

    private ProjectYEarlyScreen() {}

    private static void projectYRender(SimpleFont font, SimpleBufferBuilder buffer,
            DisplayContext context, int frame) {
        int alpha = Math.max(0, Math.min(255, RenderElement.globalAlpha));
        if (projectYBackdropTexture == 0) projectYLoadBackdrop();
        if (projectYBackdropTexture > 0) {
            projectYTexture(buffer, context, projectYBackdropTexture,
                    0, 0, context.width(), context.height(), alpha);
        } else {
            // A missing/corrupt art resource still leaves the animated indicator.
            projectYBeginShapes(buffer, context);
            projectYQuad(buffer, 0, 0, context.width(), context.height(), context.scale(),
                    projectYColour(0x080D0E, alpha));
            buffer.draw();

        }

        projectYVignette(buffer, context, alpha);

        List<ProgressMeter> meters = StartupNotificationManager.getCurrentProgress();
        float progress = -1;
        if (!meters.isEmpty()) {
            ProgressMeter meter = meters.get(0);
            if (meter.steps() > 0 && Float.isFinite(meter.progress())) {
                progress = Math.max(0, Math.min(1, meter.progress()));
            }
        }
        float unit = Math.min(context.width() / 960F, context.height() / 540F);
        float cx = 120 * unit;
        float cy = context.height() - 100 * unit;
        float radius = 52 * unit;
        if (projectYAnimationStart == 0) projectYAnimationStart = System.nanoTime();
        double seconds = (System.nanoTime() - projectYAnimationStart) / 1_000_000_000.0;
        double turn = Math.PI * 2;
        int scale = Math.max(1, context.scale());
        // One triangle batch: circular glass, track, live arc, then rotating trefoil.
        // Geometry is sampled by Forge's supersampled framebuffer; no per-frame textures.
        context.elementShader().updateTextureUniform(0);
        context.elementShader().updateRenderTypeUniform(ElementShader.RenderType.BAR);
        buffer.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.TRIANGLES);
        projectYArc(buffer, cx, cy, 0, radius, 0, turn, scale,
                projectYColour(0x101518, alpha * 9 / 10));
        projectYArc(buffer, cx, cy, radius - 5 * unit, radius, 0, turn, scale,
                projectYColour(0x49504D, alpha));
        double start = progress < 0 ? seconds * 1.5 : 0;
        double sweep = progress < 0 ? turn * 0.24 : turn * progress;
        // Feather only the amber geometry: a transparent-to-amber ramp over the
        // edge width lets the supersampled LINEAR presentation blend a gradient
        // instead of stepping between full colour and background pixels.
        float feather = 0.75F * unit;
        if (sweep > 0) {
            projectYFeatheredArc(buffer, cx, cy, radius - 5 * unit, radius,
                    start, sweep, scale, feather, 0xFFAF32, alpha);
        }
        double rotation = (seconds % 6) / 6 * turn;
        for (int blade = 0; blade < 3; blade++) {
            projectYFeatheredArc(buffer, cx, cy, 12 * unit, 34 * unit,
                    rotation + blade * turn / 3, turn / 6, scale, feather, 0xFFAF32, alpha);
        }
        projectYFeatheredArc(buffer, cx, cy, 0, 6 * unit, 0, turn, scale, feather, 0xFFAF32, alpha);
        buffer.draw();
    }

    /** Clockwise annular sector, starting at twelve o'clock (angles in radians). */
    private static void projectYArc(SimpleBufferBuilder buffer, float cx, float cy,
            float inner, float outer, double start, double sweep, int scale, int colour) {
        int segments = Math.max(1, (int) Math.ceil(sweep / (Math.PI * 2) * 192));
        for (int index = 0; index < segments; index++) {
            double a = start + sweep * index / segments - Math.PI / 2;
            double b = start + sweep * (index + 1) / segments - Math.PI / 2;
            float ax = (float) Math.cos(a), ay = (float) Math.sin(a);
            float bx = (float) Math.cos(b), by = (float) Math.sin(b);
            projectYVertex(buffer, cx + inner * ax, cy + inner * ay, scale, colour);
            projectYVertex(buffer, cx + outer * ax, cy + outer * ay, scale, colour);
            projectYVertex(buffer, cx + outer * bx, cy + outer * by, scale, colour);
            if (inner > 0) {
                projectYVertex(buffer, cx + inner * ax, cy + inner * ay, scale, colour);
                projectYVertex(buffer, cx + outer * bx, cy + outer * by, scale, colour);
                projectYVertex(buffer, cx + inner * bx, cy + inner * by, scale, colour);
            }
        }
    }

    /**
     * Amber sector with soft edges: alpha ramps across the feather width at the
     * inner/outer radii and at the ends of a partial sweep (angles in radians,
     * measured from twelve o'clock as in projectYArc).
     */
    private static void projectYFeatheredArc(SimpleBufferBuilder buffer, float cx, float cy,
            float inner, float outer, double start, double sweep, int scale, float feather,
            int rgb, int alpha) {
        float[] radii = inner > 0
                ? new float[] { inner - feather, inner, inner + feather,
                        outer - feather, outer, outer + feather }
                : new float[] { 0, outer - feather, outer, outer + feather };
        double mid = inner > 0 ? (inner + outer) / 2.0 : outer;
        double angular = feather / Math.max(1.0, mid);
        boolean partial = sweep < Math.PI * 2;
        double from = partial ? start - angular : start;
        double to = partial ? start + sweep + angular : start + sweep;
        int segments = Math.max(2, (int) Math.ceil((to - from) / (Math.PI * 2) * 192));
        for (int index = 0; index < segments; index++) {
            double a0 = from + (to - from) * index / segments;
            double a1 = from + (to - from) * (index + 1) / segments;
            for (int band = 0; band + 1 < radii.length; band++) {
                float r0 = radii[band];
                float r1 = radii[band + 1];
                projectYFeatherVertex(buffer, cx, cy, r0, a0, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
                projectYFeatherVertex(buffer, cx, cy, r1, a0, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
                projectYFeatherVertex(buffer, cx, cy, r1, a1, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
                projectYFeatherVertex(buffer, cx, cy, r0, a0, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
                projectYFeatherVertex(buffer, cx, cy, r1, a1, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
                projectYFeatherVertex(buffer, cx, cy, r0, a1, start, sweep, angular,
                        inner, outer, feather, scale, rgb, alpha);
            }
        }
    }

    private static void projectYFeatherVertex(SimpleBufferBuilder buffer, float cx, float cy,
            float radius, double angle, double start, double sweep, double angular,
            float inner, float outer, float feather, int scale, int rgb, int alpha) {
        double factor = 1.0;
        if (inner > 0) {
            factor *= projectYClamp01((radius - (inner - feather)) / (2.0 * feather));
        }
        factor *= projectYClamp01(((outer + feather) - radius) / (2.0 * feather));
        if (sweep < Math.PI * 2) {
            factor *= projectYClamp01((angle - (start - angular)) / (2.0 * angular));
            factor *= projectYClamp01(((start + sweep + angular) - angle) / (2.0 * angular));
        }
        double a = angle - Math.PI / 2;
        projectYVertex(buffer, cx + radius * (float) Math.cos(a), cy + radius * (float) Math.sin(a),
                scale, projectYColour(rgb, (int) Math.round(alpha * factor)));
    }

    private static double projectYClamp01(double value) {
        return value < 0 ? 0 : value > 1 ? 1 : value;
    }

    private static void projectYVertex(SimpleBufferBuilder buffer, float x, float y,
            int scale, int colour) {
        buffer.pos(x * scale, y * scale).tex(0, 0).colour(colour).endVertex();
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

    /**
     * The main-menu readability vignette: a uniform wash plus stronger shading
     * at the top and bottom edges, fading to transparent in between.
     */
    private static void projectYVignette(SimpleBufferBuilder buffer, DisplayContext context, int alpha) {
        if (alpha <= 0) return;
        int scale = Math.max(1, context.scale());
        int width = context.width();
        int height = context.height();
        context.elementShader().updateTextureUniform(0);
        context.elementShader().updateRenderTypeUniform(ElementShader.RenderType.BAR);
        buffer.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.QUADS);
        projectYQuad(buffer, 0, 0, width, height, scale,
                projectYColour(0x080D10, alpha * 0x4A / 0xFF));
        projectYGradientQuad(buffer, 0, 0, width, height / 5, scale,
                projectYColour(0x060B0D, alpha * 0x88 / 0xFF),
                projectYColour(0x060B0D, 0));
        projectYGradientQuad(buffer, 0, height * 3 / 5, width, height, scale,
                projectYColour(0x060B0D, 0),
                projectYColour(0x060B0D, alpha * 0xB0 / 0xFF));
        buffer.draw();
    }

    /** Vertical gradient quad in Forge's indexed order: top-left, top-right, bottom-left, bottom-right. */
    private static void projectYGradientQuad(SimpleBufferBuilder buffer, float left, float top,
            float right, float bottom, int scale, int topColour, int bottomColour) {
        buffer.pos(left * scale, top * scale).tex(0, 0).colour(topColour).endVertex();
        buffer.pos(right * scale, top * scale).tex(0, 0).colour(topColour).endVertex();
        buffer.pos(left * scale, bottom * scale).tex(0, 0).colour(bottomColour).endVertex();
        buffer.pos(right * scale, bottom * scale).tex(0, 0).colour(bottomColour).endVertex();
    }

    private static void projectYReleaseTextures() {
        if (projectYBackdropTexture > 0) glDeleteTextures(projectYBackdropTexture);
        projectYBackdropTexture = 0;
        projectYPixels = null;
        projectYAnimationStart = 0;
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
