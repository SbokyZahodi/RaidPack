package com.example.examplemod.client.hudshader;

import com.example.examplemod.client.HeadImpactClient;
import net.minecraft.client.renderer.ShaderInstance;

/** Read-only adapter: the combat client owns the shared sound/camera/vision envelope. */
final class HeadImpactHudEffect implements HudShaderEffect {
    @Override public boolean active(float partialTick) { return HeadImpactClient.strength(partialTick) > 0.005F; }
    @Override public void uniforms(ShaderInstance shader, float partialTick) {
        shader.safeGetUniform("Strength").set(HeadImpactClient.strength(partialTick));
        shader.safeGetUniform("EffectTime").set(HeadImpactClient.age(partialTick) / 20.0F);
    }
}
