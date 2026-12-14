package com.raidpack.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.shaders.BlendMode;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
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
        check("blowout_fx_alpha", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        check("blowout_fx_add", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        checkSkyTexture();
        checkSkyView();
        // This was the regression: a missing block silently selects opaque replacement.
        if (!ShaderInstance.parseBlendNode(null).isOpaque()) {
            throw new AssertionError("Minecraft default blend behavior changed");
        }
        System.out.println("Blowout shaders: multiply world, alpha sky/skybox, additive flash, 2048x1024 sky; no game started");
    }

    private static void checkSkyView() {
        for (float fov : new float[]{50.0F, 90.0F, 110.0F}) {
            for (float aspect : new float[]{4.0F / 3.0F, 16.0F / 9.0F, 21.0F / 9.0F}) {
                // Minecraft applies bob/hurt transforms after perspective, then
                // camera pitch/yaw/Forge roll in the world pose.
                Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, 0.05F, 512.0F)
                        .translate(0.08F, -0.12F, 0.0F).rotateZ(0.07F).rotateX(-0.04F);
                Matrix4f view = new Matrix4f().rotateZ(-0.12F).rotateX(0.3F).rotateY(1.1F);
                Matrix4f originalProjection = new Matrix4f(projection);
                Matrix4f originalView = new Matrix4f(view);
                Matrix4f inverse = BlowoutSkyView.inverseViewProjection(projection, view);
                for (float x : new float[]{-0.8F, 0.0F, 0.7F}) {
                    for (float y : new float[]{-0.6F, 0.0F, 0.9F}) {
                        Vector4f near = inverse.transform(new Vector4f(x, y, -1.0F, 1.0F));
                        Vector4f far = inverse.transform(new Vector4f(x, y, 0.0F, 1.0F));
                        Vector3f direction = new Vector3f(far.x, far.y, far.z).div(far.w)
                                .sub(new Vector3f(near.x, near.y, near.z).div(near.w)).normalize();
                        // A distant point along the reconstructed sky ray must
                        // project onto the same screen pixel as the world.
                        Vector4f clip = new Matrix4f(projection).mul(view)
                                .transform(new Vector4f(direction.x, direction.y, direction.z, 0.0F));
                        if (Math.abs(clip.x / clip.w - x) > 0.0001F
                                || Math.abs(clip.y / clip.w - y) > 0.0001F) {
                            throw new AssertionError("Sky diverges from the world under camera bob/tilt/FOV");
                        }
                    }
                }
                if (!projection.equals(originalProjection) || !view.equals(originalView)) {
                    throw new AssertionError("Sky must not mutate world matrices");
                }
            }
        }
        System.out.println("Blowout sky rays follow world bob, tilt and FOV at all tested screen positions");
    }

    private static void check(String name, BlendMode expected) throws Exception {
        String path = "/assets/raidpack/shaders/core/" + name + ".json";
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
        String path = "/assets/raidpack/textures/environment/blowout_sky.png";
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
