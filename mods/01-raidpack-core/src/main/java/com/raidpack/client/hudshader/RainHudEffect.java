package com.raidpack.client.hudshader;

import com.raidpack.client.PlayerDeathClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;

final class RainHudEffect implements HudShaderEffect {
    private final RainHudState state = new RainHudState();
    private ClientLevel level;

    @Override
    public void tick(Minecraft minecraft) {
        if (minecraft.level != level) {
            state.reset();
            level = minecraft.level;
        }
        if (!HudShaderConfig.RAIN_ENABLED.get() || HudShaderConfig.RAIN_STRENGTH.get() <= 0.0D
                || level == null || minecraft.player == null
                || (!minecraft.player.isAlive() && !PlayerDeathClient.preserveScreenEffects(minecraft.player))
                || minecraft.player.isSpectator() || minecraft.player.isUnderWater()
                || minecraft.player.isInLava()) {
            state.reset();
            return;
        }
        // isRainingAt also checks sky access, heightmap and biome precipitation (snow is excluded).
        BlockPos eye = BlockPos.containing(minecraft.player.getEyePosition());
        float exposure = minecraft.options.getCameraType().isFirstPerson() && level.isRainingAt(eye)
                ? level.getRainLevel(1.0F) : 0.0F;
        state.tick(exposure);
    }

    @Override
    public boolean active(float partialTick) {
        return HudShaderConfig.RAIN_ENABLED.get() && HudShaderConfig.RAIN_STRENGTH.get() > 0.0D
                && state.wetness(partialTick) > 0.002F;
    }

    @Override
    public void uniforms(ShaderInstance shader, float partialTick) {
        shader.safeGetUniform("EffectTime").set(state.time(partialTick));
        shader.safeGetUniform("LastRainTime").set(state.lastRainTime());
        shader.safeGetUniform("Wetness").set(state.wetness(partialTick));
        shader.safeGetUniform("Strength").set(HudShaderConfig.RAIN_STRENGTH.get().floatValue());
    }

    @Override
    public void reset() {
        state.reset();
        level = null;
    }
}
