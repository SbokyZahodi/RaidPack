package com.example.examplemod.client.hudshader;

import com.example.examplemod.client.RaidHudClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.common.ForgeConfigSpec;

/** Three contamination channels share one scene copy and fullscreen draw. */
final class ContaminationHudEffect implements HudShaderEffect {
    private final ContaminationHudState state = new ContaminationHudState();

    @Override
    public void tick(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null || !minecraft.player.isAlive()
                || minecraft.player.isSpectator()) {
            reset();
            return;
        }
        RaidHudClient.Snapshot levels = RaidHudClient.snapshot();
        HudContaminationExposure.Snapshot contact = HudContaminationExposure.forLevel(minecraft.level);
        // Contamination is persistent outside raids as well; raid.active is not an exposure flag.
        state.tick(levels.bio(), levels.thermal(), levels.radiation(),
                contact.bio(), contact.thermal(), contact.radiation());
    }

    private float bio(float partialTick) {
        return strength(ContaminationHudState.BIO, partialTick,
                HudShaderConfig.BIO_ENABLED, HudShaderConfig.BIO_STRENGTH);
    }

    private float thermal(float partialTick) {
        return strength(ContaminationHudState.THERMAL, partialTick,
                HudShaderConfig.THERMAL_ENABLED, HudShaderConfig.THERMAL_STRENGTH);
    }

    private float radiation(float partialTick) {
        return strength(ContaminationHudState.RADIATION, partialTick,
                HudShaderConfig.RADIATION_ENABLED, HudShaderConfig.RADIATION_STRENGTH);
    }

    private float strength(int channel, float partialTick, ForgeConfigSpec.BooleanValue enabled,
                           ForgeConfigSpec.DoubleValue multiplier) {
        return enabled.get() ? state.intensity(channel, partialTick) * multiplier.get().floatValue() : 0.0F;
    }

    @Override
    public boolean active(float partialTick) {
        return Math.max(bio(partialTick), Math.max(thermal(partialTick), radiation(partialTick))) > 0.0001F;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        shader.safeGetUniform("EffectTime").set(state.time(partialTick));
        shader.safeGetUniform("Contamination").set(bio(partialTick), thermal(partialTick), radiation(partialTick));
    }

    @Override
    public void reset() {
        state.reset();
    }
}
