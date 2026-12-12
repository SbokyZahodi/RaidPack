package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ExtractionParticleProviders {
    // Signal-flare smoke, tuned like the anomaly steam motes: a soft, slowly
    // turning puff on the vanilla translucent sheet. No custom render type and
    // no full-bright quad, so shaderpacks keep the scene behind the smoke.
    // Colours are sampled with the world light: bright enough to read at night,
    // muted enough not to paint a solid red sticker over the picture.
    private static final float RED = 0.72F;
    private static final float GREEN = 0.11F;
    private static final float BLUE = 0.08F;
    private static final float PEAK_ALPHA = 0.42F;
    private static final float BASE_QUAD = 0.30F;
    private static final float GROW_PER_TICK = 0.003F;

    private ExtractionParticleProviders() {
    }

    @SubscribeEvent
    public static void onRegisterParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ExtractionParticles.get(ExtractionParticles.FLARE_DUST),
                sprites -> (type, level, x, y, z, vx, vy, vz) ->
                        new FlareSmokeParticle(level, x, y, z, vx, vy, vz, sprites));
    }

    private static final class FlareSmokeParticle extends TextureSheetParticle {
        private final float spinStep;

        private FlareSmokeParticle(ClientLevel level, double x, double y, double z,
                                   double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.gravity = -0.012F;
            this.friction = 0.985F;
            this.lifetime = 70 + random.nextInt(25);
            this.quadSize = BASE_QUAD * (0.75F + random.nextFloat() * 0.5F);
            setColor(RED, GREEN, BLUE);
            this.alpha = 0.0F;
            // Slow billboard spin (SingleQuadParticle rotates by roll each frame).
            this.roll = random.nextFloat() * (float) Math.PI * 2.0F;
            this.oRoll = this.roll;
            this.spinStep = (random.nextFloat() - 0.5F) * 0.06F;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float progress = (float) age / (float) lifetime;
            // Smooth in/out envelope: rises gently, peaks mid-life, dissolves.
            float fadeIn = Math.min(1.0F, age / 12.0F);
            float fadeOut = 1.0F - progress * progress * (3.0F - 2.0F * progress);
            alpha = fadeIn * fadeOut * PEAK_ALPHA;
            quadSize += GROW_PER_TICK;
            this.oRoll = this.roll;
            this.roll += spinStep;
        }

        @Override
        public ParticleRenderType getRenderType() {
            // Vanilla translucent sheet only: custom render types draw opaque
            // squares under Oculus/shaderpacks and punch holes in the scene.
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        protected int getLightColor(float partialTick) {
            // World light, lifted halfway toward full bright so the smoke still
            // reads at night but shades with the scene instead of ignoring it.
            int world = super.getLightColor(partialTick);
            int lifted = LightTexture.pack(
                    Math.min(15, LightTexture.block(world) + 7),
                    Math.min(15, LightTexture.sky(world) + 7));
            return lifted;
        }
    }
}
