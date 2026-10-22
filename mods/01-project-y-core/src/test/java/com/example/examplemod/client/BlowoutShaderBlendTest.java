package com.example.examplemod.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.shaders.BlendMode;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Parse the actual shader resources with Minecraft's parser; no GL context or game. */
public final class BlowoutShaderBlendTest {
    public static void main(String[] args) throws Exception {
        check("blowout_grade", new BlendMode(GL11.GL_DST_COLOR, GL11.GL_ZERO,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        check("blowout_sky", new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ZERO, GL11.GL_ONE, GL14.GL_FUNC_ADD));
        // This was the regression: a missing block silently selects opaque replacement.
        if (!ShaderInstance.parseBlendNode(null).isOpaque()) {
            throw new AssertionError("Minecraft default blend behavior changed");
        }
        System.out.println("Blowout shader blend modes: multiply world, alpha sky, preserve destination alpha; no game started");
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
}
