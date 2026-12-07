package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.atmosphere.RainPuddleProfile;
import com.example.examplemod.compat.render.HysteriaPuddles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/** Adds recorded outdoor wet footsteps to the local rain mix. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RainFoleyClient {
    private static final ResourceLocation WET_STEP = new ResourceLocation(ExampleMod.MODID, "rain_wet_step");
    private static final Map<BlockPos, WetStep> pendingSteps = new HashMap<>();
    private static ClientLevel trackedLevel;
    private static RainPuddleProfile puddles = RainPuddleProfile.OUTDOOR;
    private static float wetness;

    private RainFoleyClient() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level != trackedLevel) {
            trackedLevel = level;
            pendingSteps.clear();
            puddles = RainPuddleProfile.OUTDOOR;
            wetness = level == null ? 0.0F : level.getRainLevel(1.0F);
        }
        if (minecraft.isPaused() || level == null || player == null || !level.dimension().equals(Level.OVERWORLD)) {
            pendingSteps.clear();
            return;
        }

        float rain = level.getRainLevel(1.0F);
        RainPuddleProfile current = HysteriaPuddles.current();
        wetness = current == puddles ? current.advance(wetness, rain, 0.05F) : rain;
        puddles = current;
        for (WetStep step : pendingSteps.values()) {
            step.play(minecraft.getSoundManager());
        }
        pendingSteps.clear();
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
        BlockPos air = BlockPos.containing(x, y + 0.75, z);
        if (!level.hasChunkAt(air) || level.getHeight(Heightmap.Types.MOTION_BLOCKING, air.getX(), air.getZ()) > air.getY()
                || level.getBiome(air).value().getPrecipitationAt(air) != Biome.Precipitation.RAIN
                || !level.getFluidState(ground).isEmpty()) {
            return;
        }
        float amount = puddles.amount(wetness, x, z, level.getBrightness(LightLayer.SKY, air),
                level.getBrightness(LightLayer.BLOCK, air));
        if (amount <= 0.025F) return;

        // A single contact can emit two block step events at the same position.
        // Play the layer on the client tick, outside the sound engine's play callback.
        pendingSteps.putIfAbsent(ground, new WetStep(sound, amount));
    }

    private record WetStep(SoundInstance dry, float amount) {
        void play(SoundManager manager) {
            // Forge dispatches PlaySoundEvent before the dry instance resolves its sample.
            if (dry.getSound() == null || dry.getSound() == SoundManager.EMPTY_SOUND
                    || dry.getSound() == SoundManager.INTENTIONALLY_EMPTY_SOUND) return;
            float volume = Math.min(1.0F, dry.getVolume() * 2.4F * amount);
            if (volume <= 0.0F) return;
            manager.play(new SimpleSoundInstance(WET_STEP, SoundSource.PLAYERS, volume, 1.0F,
                    SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.LINEAR,
                    dry.getX(), dry.getY(), dry.getZ(), false));
        }
    }
}
