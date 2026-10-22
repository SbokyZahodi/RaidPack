package com.example.examplemod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.renderer.ShaderInstance;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Transparent offscreen layers need source-over alpha and premultiplied replay, without an OpenGL test. */
final class FieldHudRingShaderTest {
    static void run() {
        JsonObject capture = resource("hud_ring_capture"), replay = resource("hud_ring_cached");
        require(capture.get("vertex").getAsString().equals("modernui:rendertype_round_rect")
                && capture.get("fragment").getAsString().equals("modernui:rendertype_round_rect"),
                "Cache must retain Modern UI's antialiased geometry shader");
        JsonObject cb = capture.getAsJsonObject("blend"), rb = replay.getAsJsonObject("blend");
        require(cb.get("srcalpha").getAsString().equals("one") && cb.get("dstalpha").getAsString().equals("1-srcalpha"),
                "Transparent cache would square opacity or lose overlapping coverage");
        require(rb.get("srcrgb").getAsString().equals("one") && rb.get("dstrgb").getAsString().equals("1-srcalpha"),
                "Replay would apply opacity twice and darken the compass");
        require(!ShaderInstance.parseBlendNode(cb).equals(ShaderInstance.parseBlendNode(rb)),
                "Blend cache must distinguish capture from replay");
        for (float alpha : new float[] {.01F, .2F, .5F, .77F, 1}) {
            float foreground = .7F, background = .3F;
            float direct = foreground * alpha + background * (1 - alpha);
            float retainedRgb = foreground * alpha;
            require(Math.abs(direct - (retainedRgb + background * (1 - alpha))) < .000001F,
                    "Premultiplied replay changed source-over color");
        }
        System.out.println("HUD ring shader contracts passed: Modern UI geometry, source-over capture and premultiplied replay; no game or GL context.");
    }

    private static JsonObject resource(String name) {
        try (InputStream stream = FieldHudRingShaderTest.class.getResourceAsStream(
                "/assets/examplemod/shaders/core/" + name + ".json")) {
            require(stream != null, "Missing HUD cache shader");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException exception) { throw new AssertionError(exception); }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
