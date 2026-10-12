package com.example.examplemod.client.hudshader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;

/** One fullscreen pass, evaluated before HUD widgets. Called only on the client. */
public interface HudShaderEffect {
    default void tick(Minecraft minecraft) { }

    default void reset() { }

    /** Inactive passes incur no framebuffer copy or draw. */
    boolean active(float partialTick);

    /** Sampler0 and OutSize are supplied by the pipeline; set effect uniforms here. */
    void uniforms(ShaderInstance shader, float partialTick);
}
