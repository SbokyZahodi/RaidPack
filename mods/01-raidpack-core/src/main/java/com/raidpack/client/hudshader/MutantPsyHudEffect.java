package com.raidpack.client.hudshader;

import com.raidpack.client.MutantPsyBridge;
import net.minecraft.client.renderer.ShaderInstance;

/** Fullscreen triple-vision psy interference (pseudodog) and Bayun cat drowsiness vignette. */
final class MutantPsyHudEffect implements HudShaderEffect {
    @Override
    public boolean active(float partialTick) {
        return MutantPsyBridge.psyStrength(partialTick) > 0.005F
                || MutantPsyBridge.drowsyStrength(partialTick) > 0.005F;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        shader.safeGetUniform("PsyStrength").set(MutantPsyBridge.psyStrength(partialTick));
        shader.safeGetUniform("DrowsyStrength").set(MutantPsyBridge.drowsyStrength(partialTick));
        shader.safeGetUniform("EffectTime").set(MutantPsyBridge.effectTime(partialTick) / 20.0F);
    }

    @Override
    public void reset() {
        MutantPsyBridge.reset();
    }
}
