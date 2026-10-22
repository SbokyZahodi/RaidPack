package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyParticles;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Small supporting motes rendered by the vanilla particle engine.
 * Field silhouettes are procedural meshes; sprites only supply dust and vapor detail.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AnomalyParticleProviders {
    private static final MoteConfig SPARK = new MoteConfig(0.5F, 0.94F, 24, 0.11F, 0.0F, false, true);
    private static final MoteConfig FLAME = new MoteConfig(-0.08F, 0.9F, 16, 0.6F, 0.02F, true, false);
    private static final MoteConfig DUST = new MoteConfig(0.02F, 0.96F, 40, 0.5F, 0.0F, true, false);
    private static final MoteConfig STEAM = new MoteConfig(-0.03F, 0.97F, 55, 0.35F, 0.012F, true, false);
    private static final MoteConfig SMOKE = new MoteConfig(-0.018F, 0.985F, 72, 0.55F, 0.004F,
            true, false, 0.30F, 0.29F, 0.27F, false);
    private static final MoteConfig ARC = new MoteConfig(0.0F, 0.9F, 14, 0.65F, 0.0F, false, true);
    private static final MoteConfig GLOW = new MoteConfig(-0.01F, 0.96F, 30, 0.035F, 0.0F, false, true);
    private static final MoteConfig TOXIC = new MoteConfig(-0.04F, 0.965F, 60, 0.42F, 0.016F,
            true, false, 0.55F, 1.0F, 0.25F, true);

    /**
     * Additive sheet for glow-authored sprites (arc lines, sparks, glow orbs):
     * the reference art has a black background, so plain alpha blending shows
     * dark boxes while additive makes black contribute nothing.
     */
    private static final ParticleRenderType ADDITIVE_SHEET = new ParticleRenderType() {
        @Override
        public void begin(BufferBuilder buffer, TextureManager textureManager) {
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getParticleShader);
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        }

        @Override
        public void end(Tesselator tesselator) {
            tesselator.end();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
        }

        @Override
        public String toString() {
            return "PROJECTY_ADDITIVE";
        }
    };

    private AnomalyParticleProviders() {
    }

    @SubscribeEvent
    public static void onRegisterParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.SPARK),
                sprites -> new MoteProvider(sprites, SPARK));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.FLAME),
                sprites -> new MoteProvider(sprites, FLAME));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.DUST),
                sprites -> new MoteProvider(sprites, DUST));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.STEAM),
                sprites -> new MoteProvider(sprites, STEAM));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.SMOKE),
                sprites -> new MoteProvider(sprites, SMOKE));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.ARC),
                sprites -> new MoteProvider(sprites, ARC));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.GLOW),
                sprites -> new MoteProvider(sprites, GLOW));
        event.registerSpriteSet(AnomalyParticles.get(AnomalyParticles.TOXIC),
                sprites -> new MoteProvider(sprites, TOXIC));
    }

    /** Motion and lifetime profile shared by one particle type. */
    private record MoteConfig(float gravity, float friction, int lifetime,
                              float scale, float grow, boolean animated, boolean additive,
                              float red, float green, float blue, boolean fullBright) {
        private MoteConfig(float gravity, float friction, int lifetime,
                           float scale, float grow, boolean animated, boolean additive) {
            this(gravity, friction, lifetime, scale, grow, animated, additive,
                    1.0F, 1.0F, 1.0F, true);
        }
    }

    private record MoteProvider(SpriteSet sprites, MoteConfig config)
            implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType options, ClientLevel level,
                                       double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new AnomalyMoteParticle(level, x, y, z, vx, vy, vz, sprites, config);
        }
    }

    /** Single textured mote with quadratic alpha fade and optional growth. */
    private static final class AnomalyMoteParticle extends TextureSheetParticle {
        private final SpriteSet sprites;
        private final float grow;
        private final boolean animated;
        private final boolean additive;
        private final boolean fullBright;
        private final boolean nightDimming;

        AnomalyMoteParticle(ClientLevel level, double x, double y, double z,
                            double vx, double vy, double vz,
                            SpriteSet sprites, MoteConfig config) {
            super(level, x, y, z, vx, vy, vz);
            this.sprites = sprites;
            this.grow = config.grow();
            this.animated = config.animated();
            this.additive = config.additive();
            this.fullBright = config.fullBright();
            this.nightDimming = config != TOXIC && !config.additive();
            this.gravity = config.gravity();
            // The superclass randomizes velocity: restore the field's directed flow.
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.friction = config.friction();
            this.lifetime = config.lifetime() + random.nextInt(Math.max(1, config.lifetime() / 3));
            this.quadSize = config.scale() * (0.7F + random.nextFloat() * 0.6F);
            setColor(config.red(), config.green(), config.blue());
            this.alpha = 0.0F;
            if (animated) {
                setSpriteFromAge(sprites);
            } else {
                pickSprite(sprites);
            }
        }

        @Override
        public void tick() {
            super.tick();
            if (animated) {
                setSpriteFromAge(sprites);
            }
            float progress = (float) age / (float) lifetime;
            alpha = Math.min(1.0F, age / 5.0F) * (1.0F - progress) * 0.65F;
            if (grow != 0.0F) {
                quadSize += grow;
            }
        }

        @Override
        public void render(com.mojang.blaze3d.vertex.VertexConsumer buffer,
                           net.minecraft.client.Camera camera, float partialTick) {
            float brightness = nightDimming ? AnomalyPresentation.nightBrightness(
                    com.example.examplemod.anomalies.AnomalyType.STEAM, AnomalyPresentation.daylight(level.getDayTime(), partialTick)) : 1.0F;
            float red = rCol, green = gCol, blue = bCol;
            setColor(red * brightness, green * brightness, blue * brightness);
            try { super.render(buffer, camera, partialTick); }
            finally { setColor(red, green, blue); }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return additive ? ADDITIVE_SHEET : ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        protected int getLightColor(float partialTick) {
            return fullBright ? LightTexture.FULL_BRIGHT : super.getLightColor(partialTick);
        }
    }
}
