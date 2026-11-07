package com.example.examplemod.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.shaders.BlendMode;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Parse the actual shader and sky resources with Minecraft's parser; no GL context or game. */
public final class BlowoutShaderBlendTest {
    public static void main(String[] args) throws Exception {
        check("blowout_grade", new BlendMode(GL11.GL_DST_COLOR, GL11.GL_ZERO,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        check("blowout_sky", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        check("blowout_skybox", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        check("blowout_flash", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        checkSkyTexture();
        // This was the regression: a missing block silently selects opaque replacement.
        if (!ShaderInstance.parseBlendNode(null).isOpaque()) {
            throw new AssertionError("Minecraft default blend behavior changed");
        }
        System.out.println("Blowout shaders: multiply world, alpha sky/skybox, additive flash, 2048x1024 sky; no game started");
    }

    private static void check(String name, BlendMode expected) throws Exception {
        String path = "/assets/examplemod/shaders/core/" + name + ".json";
        try (var stream = BlowoutShaderBlendTest.class.getResourceAsStream(path)) {
            if (stream == null) throw new AssertionError("Missing shader: " + path);
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var blend = ShaderInstance.parseBlendNode(json.getAsJsonObject("blend"));
            if (blend.isOpaque() || !blend.equals(expected)) {
                throw new AssertionError(name + " must blend the scene rather than replace it");
            }
        }
    }

    private static void checkSkyTexture() throws Exception {
        String path = "/assets/examplemod/textures/environment/blowout_sky.png";
        try (InputStream stream = BlowoutShaderBlendTest.class.getResourceAsStream(path)) {
            if (stream == null) throw new AssertionError("Missing sky texture: " + path);
            BufferedImage image = ImageIO.read(stream);
            if (image == null || image.getWidth() != 2048 || image.getHeight() != 1024) {
                throw new AssertionError("Blowout sky must be a 2048x1024 panorama");
            }
            int bright = 0;
            int lowerBright = 0;
            for (int y = 8; y < image.getHeight(); y += 16) {
                for (int x = 8; x < image.getWidth(); x += 16) {
                    int rgb = image.getRGB(x, y);
                    int sum = ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255);
                    if (sum > 180) bright++;
                    if (y > image.getHeight() * 3 / 4 && sum > 90) lowerBright++;
                }
            }
            if (bright < 50) {
                throw new AssertionError("Blowout sky has no visible fire");
            }
            if (lowerBright > 50) {
                throw new AssertionError("Blowout sky lower hemisphere must stay dark");
            }
        }
    }
}
