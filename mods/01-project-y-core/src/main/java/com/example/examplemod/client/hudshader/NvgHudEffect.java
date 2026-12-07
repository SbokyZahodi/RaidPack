package com.example.examplemod.client.hudshader;

import com.example.examplemod.client.ProjectYNvgClient;
import com.example.examplemod.inventory.NvgProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;

/** Fullscreen optical/phosphor pass for an active NVG device in the NVG slot. */
final class NvgHudEffect implements HudShaderEffect {
    private float time;

    @Override
    public void tick(Minecraft minecraft) {
        if (ProjectYNvgClient.isActive()) {
            time = (time + 0.05F) % 3600.0F;
        } else {
            time = 0.0F;
        }
    }

    @Override
    public void reset() {
        time = 0.0F;
    }

    @Override
    public boolean active(float partialTick) {
        return ProjectYNvgClient.activeProfile() != null;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        NvgProfile profile = ProjectYNvgClient.activeProfile();
        if (profile == null) {
            profile = NvgProfile.MAKESHIFT;
        }
        float blurScale = HudShaderConfig.NVG_BLUR_SCALE.get().floatValue();
        shader.safeGetUniform("EffectTime").set(time + partialTick * 0.05F);
        shader.safeGetUniform("Warmup").set(ProjectYNvgClient.warmup(partialTick));
        shader.safeGetUniform("Tint").set(profile.tintR(), profile.tintG(), profile.tintB());
        shader.safeGetUniform("Params").set(
                profile.blurRadius() * blurScale,
                profile.gain(),
                profile.noise(),
                profile.vignette());
        shader.safeGetUniform("Aberration").set(profile.aberration());
    }
}
