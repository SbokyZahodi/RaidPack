package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Adds layered wind beds (tree gusts, heavy open-ground storm gusts, and muffled
 * shelter wind) plus occasional distant rolling thunder to raid rain in the overworld.
 * Yields completely to the blowout soundscape and fades out deep underground.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RainStormAudioClient {
    private static final SoundEvent WIND_TREES = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ExampleMod.MODID, "rain_wind_trees_loop"));
    private static final SoundEvent WIND_STORM = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ExampleMod.MODID, "rain_wind_storm_loop"));
    private static final SoundEvent WIND_SHELTER = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ExampleMod.MODID, "rain_wind_shelter_loop"));
    private static final ResourceLocation DISTANT_THUNDER = new ResourceLocation(
            ExampleMod.MODID, "rain_thunder_distant");

    private static ClientLevel trackedLevel;
    private static long gustClockTicks;
    private static final LoopChannel treesChannel = new LoopChannel(WIND_TREES);
    private static final LoopChannel stormChannel = new LoopChannel(WIND_STORM);
    private static final LoopChannel shelterChannel = new LoopChannel(WIND_SHELTER);
    private static SoundInstance activeThunder;
    private static int nextThunderTicks = -1;

    private RainStormAudioClient() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level != trackedLevel) {
            stopAll(minecraft);
            trackedLevel = level;
            gustClockTicks = 0L;
        }
        if (minecraft.isPaused()) {
            return;
        }
        if (level == null || player == null || !level.dimension().equals(Level.OVERWORLD)) {
            stopAll(minecraft);
            return;
        }

        gustClockTicks++;
        boolean blowoutActive = isBlowoutAudible();
        boolean eligible = player.isAlive() && !player.isSpectator() && !player.isUnderWater();

        RainStormAudioProfile.Targets targets = RainStormAudioProfile.Targets.SILENT;
        float rain = level.getRainLevel(1.0F);
        if (eligible && !blowoutActive && rain > RainStormAudioProfile.MIN_RAIN_FOR_WIND) {
            BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
            if (level.hasChunkAt(head)) {
                int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, head.getX(), head.getZ());
                boolean exposed = surfaceY <= head.getY();
                int roofDepth = Math.max(0, surfaceY - head.getY());
                int skyLight = level.getBrightness(LightLayer.SKY, head);
                BlockPos precipPos = exposed ? head : new BlockPos(head.getX(), Math.max(head.getY(), surfaceY), head.getZ());
                boolean precipitating = level.getBiome(precipPos).value().getPrecipitationAt(precipPos)
                        == Biome.Precipitation.RAIN;
                float gustMod = RainStormAudioProfile.gustModulation(gustClockTicks);
                targets = RainStormAudioProfile.compute(
                        rain, exposed, precipitating, skyLight, roofDepth, gustMod, false);
                float rainScale = UndergroundAmbienceProfile.surfaceRainScale(
                        UndergroundAmbienceClient.currentWeight());
                if (rainScale < 0.999F) {
                    targets = new RainStormAudioProfile.Targets(
                            targets.windTreesVolume() * rainScale,
                            targets.windStormVolume() * rainScale,
                            targets.windShelterVolume() * rainScale,
                            targets.thunderAudibility() * rainScale);
                }
            }
        }

        SoundManager soundManager = minecraft.getSoundManager();
        treesChannel.update(soundManager, targets.windTreesVolume());
        stormChannel.update(soundManager, targets.windStormVolume());
        shelterChannel.update(soundManager, targets.windShelterVolume());
        updateDistantThunder(soundManager, level, rain, targets.thunderAudibility(), blowoutActive);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopAll(Minecraft.getInstance());
        trackedLevel = null;
        gustClockTicks = 0L;
    }

    private static boolean isBlowoutAudible() {
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        return snapshot.active() || snapshot.phase() == BlowoutPhase.PRESSURE;
    }

    private static void updateDistantThunder(
            SoundManager manager,
            ClientLevel level,
            float rain,
            float audibility,
            boolean blowoutActive
    ) {
        if (activeThunder != null && !manager.isActive(activeThunder)) {
            activeThunder = null;
        }
        if (blowoutActive) {
            stopThunder(manager);
            nextThunderTicks = -1;
            return;
        }
        if (audibility <= 0.05F || rain < RainStormAudioProfile.MIN_RAIN_FOR_THUNDER) {
            nextThunderTicks = -1;
            return;
        }
        RandomSource random = level.random;
        if (nextThunderTicks < 0) {
            nextThunderTicks = RainStormAudioProfile.initialThunderDelayTicks(random.nextFloat());
            return;
        }
        if (--nextThunderTicks > 0) {
            return;
        }
        if (activeThunder == null) {
            float volume = RainStormAudioProfile.thunderVolume(rain, audibility, random.nextFloat());
            if (volume > 0.01F) {
                float pitch = RainStormAudioProfile.thunderPitch(random.nextFloat());
                activeThunder = new SimpleSoundInstance(
                        DISTANT_THUNDER, SoundSource.WEATHER, volume, pitch,
                        SoundInstance.createUnseededRandom(), false, 0,
                        SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
                manager.play(activeThunder);
            }
        }
        nextThunderTicks = RainStormAudioProfile.nextThunderDelayTicks(rain, random.nextFloat());
    }

    private static void stopAll(Minecraft minecraft) {
        SoundManager manager = minecraft.getSoundManager();
        treesChannel.stop(manager);
        stormChannel.stop(manager);
        shelterChannel.stop(manager);
        stopThunder(manager);
        nextThunderTicks = -1;
    }

    private static void stopThunder(SoundManager manager) {
        if (activeThunder != null) {
            manager.stop(activeThunder);
            activeThunder = null;
        }
    }

    private static final class LoopChannel {
        private final SoundEvent event;
        private WindBed instance;
        private int startGrace;

        private LoopChannel(SoundEvent event) {
            this.event = event;
        }

        private void update(SoundManager manager, float target) {
            if (instance != null && instance.finished) {
                instance = null;
            }
            if (instance != null && startGrace > 0) {
                startGrace--;
            }
            if (instance != null && startGrace == 0 && !manager.isActive(instance)) {
                instance = null;
            }
            if (target > 0.005F && instance == null) {
                instance = new WindBed(event, target);
                manager.play(instance);
                startGrace = 20;
            }
            if (instance != null) {
                instance.target = target;
            }
        }

        private void stop(SoundManager manager) {
            if (instance != null) {
                manager.stop(instance);
                instance = null;
            }
            startGrace = 0;
        }
    }

    private static final class WindBed extends AbstractTickableSoundInstance {
        private float target;
        private boolean finished;

        private WindBed(SoundEvent event, float initialTarget) {
            super(event, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.01F;
            target = initialTarget;
        }

        @Override
        public void tick() {
            float rate = target > volume ? 0.045F : 0.065F;
            volume = Mth.lerp(rate, volume, target);
            if (target <= 0.001F && volume < 0.002F) {
                finished = true;
                stop();
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
