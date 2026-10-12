package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side ambient motes around anomaly fields: dust drifting over pools,
 * sparks crackling on electra, embers over lighter, wisps over steam. Spawned
 * locally every few ticks for fields near the player; discharges themselves
 * still come from the server so every viewer sees the same strike.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyAmbientClient {
    private static final double AMBIENT_RANGE_SQR = 48.0D * 48.0D;
    private static final int MAX_SPAWNS_PER_TICK = 8;

    private AnomalyAmbientClient() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        if (minecraft.level.getGameTime() % 2 != 0) {
            return;
        }
        String dimensionId = minecraft.level.dimension().location().toString();
        Vec3 playerPos = minecraft.player.position();
        int spawned = 0;
        for (AnomalyInstance instance : AnomalyClientStore.getInstances()) {
            if (spawned >= MAX_SPAWNS_PER_TICK) {
                return;
            }
            if (!instance.dimensionId().equals(dimensionId)) {
                continue;
            }
            Vec3 center = instance.center();
            if (center.distanceToSqr(playerPos) > AMBIENT_RANGE_SQR) {
                continue;
            }
            spawned += spawnAmbient(minecraft, instance, center);
        }
    }

    private static int spawnAmbient(Minecraft minecraft, AnomalyInstance instance, Vec3 center) {
        double angle = minecraft.level.random.nextDouble() * Math.PI * 2;
        double radius = Math.sqrt(minecraft.level.random.nextDouble()) * 0.85;
        double x = center.x + Math.cos(angle) * radius * instance.region().sizeX() * 0.5;
        double z = center.z + Math.sin(angle) * radius * instance.region().sizeZ() * 0.5;
        double y = AnomalyGround.surface(minecraft.level, x, z, instance.region().min().getY()) + 0.12;
        return switch (instance.type()) {
            case ELECTRA -> {
                // Geometry-only anomaly: idle leaders carry it, no sprite motes.
                yield 0;
            }
            case KISSEL -> {
                // Toxic fumes: low acid glow drifting up plus a rising vapour wisp.
                mote(minecraft, AnomalyParticles.GLOW, x, y, z, 0.0D, 0.045D, 0.0D);
                mote(minecraft, AnomalyParticles.GLOW, x, y + 0.15D, z,
                        (minecraft.level.random.nextDouble() - 0.5D) * 0.02D, 0.06D,
                        (minecraft.level.random.nextDouble() - 0.5D) * 0.02D);
                mote(minecraft, AnomalyParticles.STEAM, x, y + 0.1D, z,
                        Math.sin(angle) * 0.008, 0.07, Math.cos(angle) * 0.008);
                mote(minecraft, AnomalyParticles.TOXIC, x, y + 0.15D, z,
                        Math.sin(angle) * 0.008, 0.055, Math.cos(angle) * 0.008);
                yield 4;
            }
            case CAROUSEL -> {
                // Dense debris stream on the rim band, spiralling inward.
                for (int k = 0; k < 4; k++) {
                    double a = minecraft.level.random.nextDouble() * Math.PI * 2.0D;
                    double rr = 0.7D + minecraft.level.random.nextDouble() * 0.3D;
                    double px = center.x + Math.cos(a) * rr * instance.region().sizeX() * 0.5;
                    double pz = center.z + Math.sin(a) * rr * instance.region().sizeZ() * 0.5;
                    double py = AnomalyGround.surface(minecraft.level, px, pz, instance.region().min().getY()) + 0.08D
                            + minecraft.level.random.nextDouble()
                            * minecraft.level.random.nextDouble() * 1.1D;
                    double ix = center.x - px;
                    double iz = center.z - pz;
                    double il = Math.max(0.001D, Math.sqrt(ix * ix + iz * iz));
                    mote(minecraft, AnomalyParticles.DUST, px, py, pz,
                            -iz / il * 0.1D + ix / il * 0.022D, 0.03D,
                            ix / il * 0.1D + iz / il * 0.022D);
                }
                yield 4;
            }
            case TRAMPOLINE -> {
                mote(minecraft, AnomalyParticles.DUST, x, y, z,
                        -Math.sin(angle) * 0.055, 0.025, Math.cos(angle) * 0.055);
                yield 1;
            }
            case STEAM -> {
                // Continuous procedural condensation is drawn in the world pass.
                yield 0;
            }
            case FUNNEL -> {
                double vx = (center.x - x) * 0.025D - Math.sin(angle) * 0.07;
                double vz = (center.z - z) * 0.025D + Math.cos(angle) * 0.07;
                mote(minecraft, AnomalyParticles.DUST, x, y, z, vx, 0.045D, vz);
                yield 1;
            }
            case LIGHTER -> {
                // Stalker Burner at rest: no campfire. Hot air is carried by
                // the idle haze geometry; motes are only rare stray sparks and
                // an occasional thin smoke thread so the field stays sneaky.
                long gameTime = minecraft.level.getGameTime();
                int spawned = 0;
                if (gameTime % 8 == 0) {
                    double drift = (minecraft.level.random.nextDouble() - 0.5D) * 0.02D;
                    mote(minecraft, AnomalyParticles.SPARK, x, y + 0.1D, z,
                            drift, 0.10D + minecraft.level.random.nextDouble() * 0.08D, -drift);
                    spawned++;
                }
                if (gameTime % 24 == 0) {
                    double drift = (minecraft.level.random.nextDouble() - 0.5D) * 0.008D;
                    mote(minecraft, AnomalyParticles.SMOKE, center.x, y + 0.45D, center.z,
                            drift, 0.018D, -drift);
                    spawned++;
                }
                yield spawned;
            }
            case BLACKHOLE -> {
                double vx = (center.x - x) * 0.04D - Math.sin(angle) * 0.045;
                double vz = (center.z - z) * 0.04D + Math.cos(angle) * 0.045;
                mote(minecraft, AnomalyParticles.GLOW, x, center.y, z, vx, 0.0D, vz);
                yield 1;
            }
        };
    }

    private static void mote(Minecraft minecraft, String particle, double x, double y, double z,
                             double vx, double vy, double vz) {
        SimpleParticleType type = AnomalyParticles.get(particle);
        if (type != null && minecraft.level != null) {
            minecraft.particleEngine.createParticle(type, x, y, z, vx, vy, vz);
        }
    }
}
