package com.raidpack.client.hudshader;

import com.raidpack.client.LowHealthClient;
import net.minecraft.client.renderer.ShaderInstance;

/** Read-only adapter: LowHealthClient owns the heartbeat clock and severity curve. */
final class LowHealthHudEffect implements HudShaderEffect {
    private float strength(float partialTick) {
        if (!HudShaderConfig.LOW_HEALTH_ENABLED.get()) return 0.0F;
        return LowHealthClient.severity(partialTick) * HudShaderConfig.LOW_HEALTH_STRENGTH.get().floatValue();
    }

    @Override
    public boolean active(float partialTick) {
        return strength(partialTick) > 0.008F;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        shader.safeGetUniform("EffectTime").set(LowHealthClient.time(partialTick));
        shader.safeGetUniform("Severity").set(strength(partialTick));
        shader.safeGetUniform("Pulse").set(LowHealthClient.pulse());
    }
}
