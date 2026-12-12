package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.atmosphere.RainPuddleProfile;
import com.raidpack.compat.render.HysteriaPuddles;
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
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/** Adds outdoor wet footstep spray and close-up raindrops on clothing to the local rain mix. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RainFoleyClient {
    private static final ResourceLocation WET_STEP = new ResourceLocation(ExampleMod.MODID, "rain_wet_step");
    private static final SoundEvent CLOTH_RAIN = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ExampleMod.MODID, "rain_cloth_loop"));
    private static final float WET_STEP_SCALE = 1.65F;
    private static final float CLOTH_MAX_VOLUME = 0.45F;
    private static final float MAX_AUDIO_WETTING_SECONDS = 10.0F;

    private static final Map<BlockPos, WetStep> pendingSteps = new HashMap<>();
    private static ClientLevel trackedLevel;
    private static RainPuddleProfile puddles = RainPuddleProfile.OUTDOOR;
    private static float wetness;
    private static ClothRainBed clothRainBed;
    private static int clothStartGrace;

    private RainFoleyClient() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level != trackedLevel) {
            stopClothRain(minecraft);
            trackedLevel = level;
            pendingSteps.clear();
            puddles = RainPuddleProfile.OUTDOOR;
            wetness = level == null ? 0.0F : level.getRainLevel(1.0F);
        }
        if (minecraft.isPaused()) {
            pendingSteps.clear();
            return;
        }
        if (level == null || player == null || !level.dimension().equals(Level.OVERWORLD)) {
            stopClothRain(minecraft);
            pendingSteps.clear();
            return;
        }

        float rain = level.getRainLevel(1.0F);
        RainPuddleProfile current = HysteriaPuddles.current();
        if (current == puddles) {
            float halfLife = rain > wetness
                    ? Math.min(current.wettingSeconds(), MAX_AUDIO_WETTING_SECONDS)
                    : current.dryingSeconds();
            if (halfLife <= 0.0F) {
                wetness = rain;
            } else {
                float change = (float) -Math.expm1(-Math.log(2.0) * 0.05 / halfLife);
                wetness = wetness + (rain - wetness) * change;
            }
        } else {
            wetness = rain;
        }
        puddles = current;
        updateClothRain(minecraft, level, player, rain);
        for (WetStep step : pendingSteps.values()) {
            step.play(minecraft.getSoundManager());
        }
        pendingSteps.clear();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopClothRain(Minecraft.getInstance());
        pendingSteps.clear();
        trackedLevel = null;
        puddles = RainPuddleProfile.OUTDOOR;
        wetness = 0.0F;
    }

    private static void updateClothRain(Minecraft minecraft, ClientLevel level, LocalPlayer player, float rain) {
        boolean exposed = rain > 0.05F
                && player.isAlive()
                && !player.isSpectator()
                && !player.isUnderWater()
                && isExposedToRain(level, player);
        float intensity = (float) Math.sqrt(Mth.clamp(rain, 0.0F, 1.0F));
        float target = exposed ? CLOTH_MAX_VOLUME * intensity : 0.0F;
        if (clothRainBed != null && clothRainBed.finished) {
            clothRainBed = null;
        }
        if (clothRainBed != null && clothStartGrace > 0) {
            clothStartGrace--;
        }
        if (clothRainBed != null && clothStartGrace == 0 && !minecraft.getSoundManager().isActive(clothRainBed)) {
            clothRainBed = null;
        }
        if (exposed && clothRainBed == null) {
            clothRainBed = new ClothRainBed(target);
            minecraft.getSoundManager().play(clothRainBed);
            clothStartGrace = 20;
        }
        if (clothRainBed != null) {
            clothRainBed.target = target;
        }
    }

    private static boolean isExposedToRain(ClientLevel level, LocalPlayer player) {
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        return level.hasChunkAt(head)
                && level.getHeight(Heightmap.Types.MOTION_BLOCKING, head.getX(), head.getZ()) <= head.getY()
                && level.getBiome(head).value().getPrecipitationAt(head) == Biome.Precipitation.RAIN;
    }

    private static void stopClothRain(Minecraft minecraft) {
        if (clothRainBed != null) {
            minecraft.getSoundManager().stop(clothRainBed);
            clothRainBed = null;
        }
        clothStartGrace = 0;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onStep(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (wetness <= 0.025F || sound == null || sound.getSource() != SoundSource.PLAYERS
                || sound.getAttenuation() != SoundInstance.Attenuation.LINEAR
                || sound.isRelative() || !sound.getLocation().getPath().endsWith(".step")) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || level != trackedLevel || !level.dimension().equals(Level.OVERWORLD)
                || player == null || player.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) > 24 * 24) {
            return;
        }

        double x = sound.getX();
        double y = sound.getY();
        double z = sound.getZ();
        BlockPos ground = BlockPos.containing(x, y - 0.06, z);
        BlockPos air = BlockPos.containing(x, y + 1.05, z);
        if (!level.hasChunkAt(air) || level.getHeight(Heightmap.Types.MOTION_BLOCKING, air.getX(), air.getZ()) > air.getY()
                || level.getBiome(air).value().getPrecipitationAt(air) != Biome.Precipitation.RAIN
                || !level.getFluidState(ground).isEmpty()) {
            return;
        }
        int skyLight = level.getBrightness(LightLayer.SKY, air);
        int blockLight = level.getBrightness(LightLayer.BLOCK, air);
        float puddleAmount = puddles.amount(wetness, x, z, skyLight, blockLight);
        float sky = skyLight / 15.0F;
        float wetGround = Math.max(puddleAmount, wetness * 0.55F * sky * sky * sky);
        if (wetGround <= 0.025F) return;
        float wetStrength = (float) Math.sqrt(Mth.clamp(wetGround, 0.0F, 1.0F));

        // A single contact can emit two block step events at the same position.
        // Play the layer on the client tick, outside the sound engine's play callback.
        pendingSteps.putIfAbsent(ground, new WetStep(sound, wetStrength));
    }

    private record WetStep(SoundInstance dry, float amount) {
        void play(SoundManager manager) {
            // Forge dispatches PlaySoundEvent before the dry instance resolves its sample.
            if (dry.getSound() == null || dry.getSound() == SoundManager.EMPTY_SOUND
                    || dry.getSound() == SoundManager.INTENTIONALLY_EMPTY_SOUND) return;
            float volume = Math.min(1.0F, dry.getVolume() * WET_STEP_SCALE * amount);
            if (volume <= 0.0F) return;
            RandomSource random = SoundInstance.createUnseededRandom();
            float pitch = 0.94F + random.nextFloat() * 0.12F;
            manager.play(new SimpleSoundInstance(WET_STEP, SoundSource.PLAYERS, volume, pitch,
                    random, false, 0, SoundInstance.Attenuation.LINEAR,
                    dry.getX(), dry.getY(), dry.getZ(), false));
        }
    }

    private static final class ClothRainBed extends AbstractTickableSoundInstance {
        private float target;
        private boolean finished;

        private ClothRainBed(float initialTarget) {
            super(CLOTH_RAIN, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.01F;
            target = initialTarget;
        }

        @Override
        public void tick() {
            float rate = target > volume ? 0.08F : 0.14F;
            volume = Mth.lerp(rate, volume, target);
            if (target == 0.0F && volume < 0.002F) {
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
