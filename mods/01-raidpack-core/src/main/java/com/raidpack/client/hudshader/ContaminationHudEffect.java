package com.raidpack.client.hudshader;

import com.raidpack.client.PlayerDeathClient;
import com.raidpack.client.RaidHudClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.common.ForgeConfigSpec;

/** Four contamination channels plus physiological sickness share one scene copy and fullscreen draw. */
final class ContaminationHudEffect implements HudShaderEffect {
    private final ContaminationHudState state = new ContaminationHudState();

    @Override
    public void tick(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null
                || (!minecraft.player.isAlive() && !PlayerDeathClient.preserveScreenEffects(minecraft.player))
                || minecraft.player.isSpectator()) {
            reset();
            return;
        }
        RaidHudClient.Snapshot levels = RaidHudClient.snapshot();
        HudContaminationExposure.Snapshot contact = HudContaminationExposure.forLevel(minecraft.level);
        // Contamination is persistent outside raids as well; raid.active is not an exposure flag.
        state.tick(levels.bio(), levels.thermal(), levels.radiation(), levels.psi(), levels.toxicity(),
                contact.bio(), contact.thermal(), contact.radiation(), contact.psi());
    }

    void triggerSymptom(boolean cough, float severity) {
        state.triggerSpasm(cough, severity);
    }

    private float channelScale(ForgeConfigSpec.BooleanValue enabled, ForgeConfigSpec.DoubleValue multiplier) {
        return enabled.get() ? multiplier.get().floatValue() : 0.0F;
    }

    private float bio(float partialTick) {
        return state.intensity(ContaminationHudState.BIO, partialTick)
                * channelScale(HudShaderConfig.BIO_ENABLED, HudShaderConfig.BIO_STRENGTH);
    }

    private float thermal(float partialTick) {
        return state.intensity(ContaminationHudState.THERMAL, partialTick)
                * channelScale(HudShaderConfig.THERMAL_ENABLED, HudShaderConfig.THERMAL_STRENGTH);
    }

    private float radiation(float partialTick) {
        return state.intensity(ContaminationHudState.RADIATION, partialTick)
                * channelScale(HudShaderConfig.RADIATION_ENABLED, HudShaderConfig.RADIATION_STRENGTH);
    }

    private float psi(float partialTick) {
        return state.intensity(ContaminationHudState.PSI, partialTick)
                * channelScale(HudShaderConfig.PSI_ENABLED, HudShaderConfig.PSI_STRENGTH);
    }

    private float sickness(float partialTick) {
        return state.sickness(partialTick,
                channelScale(HudShaderConfig.BIO_ENABLED, HudShaderConfig.BIO_STRENGTH),
                channelScale(HudShaderConfig.THERMAL_ENABLED, HudShaderConfig.THERMAL_STRENGTH),
                channelScale(HudShaderConfig.RADIATION_ENABLED, HudShaderConfig.RADIATION_STRENGTH),
                channelScale(HudShaderConfig.PSI_ENABLED, HudShaderConfig.PSI_STRENGTH));
    }

    @Override
    public boolean active(float partialTick) {
        float maxChannel = Math.max(Math.max(bio(partialTick), thermal(partialTick)),
                Math.max(radiation(partialTick), psi(partialTick)));
        float maxBody = Math.max(sickness(partialTick),
                Math.max(state.toxicity(partialTick), state.spasm(partialTick)));
        return Math.max(maxChannel, maxBody) > 0.0001F;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        float bioScale = channelScale(HudShaderConfig.BIO_ENABLED, HudShaderConfig.BIO_STRENGTH);
        float thermalScale = channelScale(HudShaderConfig.THERMAL_ENABLED, HudShaderConfig.THERMAL_STRENGTH);
        float radScale = channelScale(HudShaderConfig.RADIATION_ENABLED, HudShaderConfig.RADIATION_STRENGTH);
        float psiScale = channelScale(HudShaderConfig.PSI_ENABLED, HudShaderConfig.PSI_STRENGTH);
        float sick = state.sickness(partialTick, bioScale, thermalScale, radScale, psiScale);
        float pulse = state.heartbeatPulse(partialTick, sick);
        float spasm = state.spasm(partialTick);
        float tox = state.toxicity(partialTick);
        shader.safeGetUniform("EffectTime").set(state.time(partialTick));
        shader.safeGetUniform("Contamination").set(
                state.intensity(ContaminationHudState.BIO, partialTick) * bioScale,
                state.intensity(ContaminationHudState.THERMAL, partialTick) * thermalScale,
                state.intensity(ContaminationHudState.RADIATION, partialTick) * radScale,
                state.intensity(ContaminationHudState.PSI, partialTick) * psiScale);
        shader.safeGetUniform("BodyDose").set(
                state.dose(ContaminationHudState.BIO, partialTick) * bioScale,
                state.dose(ContaminationHudState.THERMAL, partialTick) * thermalScale,
                state.dose(ContaminationHudState.RADIATION, partialTick) * radScale,
                state.dose(ContaminationHudState.PSI, partialTick) * psiScale);
        shader.safeGetUniform("Physiology").set(sick, pulse, spasm, tox);
    }

    @Override
    public void reset() {
        state.reset();
    }
}
