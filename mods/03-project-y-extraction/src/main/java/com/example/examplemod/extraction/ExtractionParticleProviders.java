package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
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
    private static final float RED = 0.85F;
    private static final float GREEN = 0.14F;
    private static final float BLUE = 0.09F;

    private ExtractionParticleProviders() {
    }

    @SubscribeEvent
    public static void onRegisterParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ExtractionParticles.get(ExtractionParticles.FLARE_DUST),
                sprites -> (type, level, x, y, z, vx, vy, vz) ->
                        new FlareSmokeParticle(level, x, y, z, vx, vy, vz, sprites));
    }

    private static final class FlareSmokeParticle extends TextureSheetParticle {
        private FlareSmokeParticle(ClientLevel level, double x, double y, double z,
                                   double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.gravity = -0.02F;
            this.friction = 0.97F;
            this.lifetime = 50 + random.nextInt(17);
            this.quadSize = 0.5F * (0.7F + random.nextFloat() * 0.6F);
            setColor(RED, GREEN, BLUE);
            this.alpha = 0.0F;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float progress = (float) age / (float) lifetime;
            alpha = Math.min(1.0F, age / 5.0F) * (1.0F - progress) * 0.7F;
            quadSize += 0.012F;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        protected int getLightColor(float partialTick) {
            return LightTexture.FULL_BRIGHT;
        }
    }
}
