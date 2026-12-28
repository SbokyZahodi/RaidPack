package com.raidpack.client;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.region.ZoneRegion;
import org.slf4j.Logger;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * Multi-layered subterranean/laboratory ambience in the spirit of S.T.A.L.K.E.R. X-18:
 * <ul>
 * <li>Continuous low-level concrete room-tone and facility ventilation hum;</li>
 * <li>Three slowly crossfading dark-ambient subterranean drones;</li>
 * <li>Rare spatial 3D diegetic one-shots (metal creaks, distant pipe bangs, resonant water
 *     drips, air-shaft drafts, fluorescent ballast pops, and deep-lab eerie resonances);</li>
 * <li>Blocks surface frog/cricket/bird leaks and vanilla Minecraft cave stingers underground.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class UndergroundAmbienceClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SCAN_INTERVAL_TICKS = 10;
    private static final int MAX_OVERBURDEN_SCAN = 36;
    private static final int MAX_LEAF_DESCENT = 24;
    private static final int[][] LOCAL_OFFSETS = {
            {0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}
    };
    private static final int[] RING_RADII = {12, 24, 36};
    private static final double[] COS_8 = new double[8];
    private static final double[] SIN_8 = new double[8];

    static {
        for (int i = 0; i < 8; i++) {
            double angle = i * (Math.PI / 4.0D);
            COS_8[i] = Math.cos(angle);
            SIN_8[i] = Math.sin(angle);
        }
    }

    private static final LoopChannel ROOM_CHANNEL = new LoopChannel(ExampleMod.UNDERGROUND_ROOM_LOOP, 0.045F, 0.055F);
    private static final LoopChannel[] DRONE_CHANNELS = {
            new LoopChannel(ExampleMod.UNDERGROUND_DRONES.get(0), 0.032F, 0.030F),
            new LoopChannel(ExampleMod.UNDERGROUND_DRONES.get(1), 0.032F, 0.030F),
            new LoopChannel(ExampleMod.UNDERGROUND_DRONES.get(2), 0.032F, 0.030F)
    };
    private static final List<SoundInstance> ONE_SHOTS = new ArrayList<>();

    private static ClientLevel trackedLevel;
    private static ClientLevel lastImmediateLevel;
    private static BlockPos lastImmediateHeadPos;
    private static boolean lastPhysicallyUnderground;
    private static boolean physicalAmbientFlushed;
    private static long clockTicks;
    private static int scanCooldown;
    private static int lastHeadSkyLight = 15;
    private static UndergroundAmbienceProfile.EnvironmentSignal lastSignal =
            UndergroundAmbienceProfile.EnvironmentSignal.SURFACE;
    private static float currentWeight;
    private static float smoothedDepth;
    private static boolean ambientFlushed;

    private static int activeDroneIndex;
    private static int droneRotateTicks = -1;
    private static int nextOneShotTicks = -1;
    private static UndergroundAmbienceProfile.OneShotFamily lastOneShotFamily;

    private UndergroundAmbienceClient() {
    }

    /** Current smooth underground immersion weight ({@code 0..1}). */
    public static float currentWeight() {
        return currentWeight;
    }

    /** True when underground immersion is strong enough to silence outdoor music and distant cries. */
    public static boolean isSuppressingSurfaceAmbience() {
        return currentWeight >= UndergroundAmbienceProfile.SURFACE_SUPPRESS_THRESHOLD
                || lastSignal.suppressSurface();
    }

    /**
     * True when outdoor distant cries/crows must stay silent — covers both active X-18 immersion
     * and immediate physical burial (tick 1 after dungeon teleport, subterranean safe zones,
     * spectator/death states inside labs or bunkers).
     */
    public static boolean isSuppressingOutdoorWorldSounds(ClientLevel level, LocalPlayer player) {
        return isSuppressingSurfaceAmbience() || isPhysicallyUnderground(level, player);
    }

    /** Immediate cached single-column subterranean check for the listener's current eye position. */
    public static boolean isPhysicallyUnderground(ClientLevel level, LocalPlayer player) {
        if (level == null || player == null || !level.dimension().equals(Level.OVERWORLD)) {
            return false;
        }
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        if (level == lastImmediateLevel && head.equals(lastImmediateHeadPos)) {
            return lastPhysicallyUnderground;
        }
        if (!level.hasChunkAt(head)) {
            return level == lastImmediateLevel && lastPhysicallyUnderground;
        }
        int headSky = level.getBrightness(LightLayer.SKY, head);
        lastHeadSkyLight = headSky;
        String dimensionId = level.dimension().location().toString();
        boolean inLabZone = isInUndergroundRegion(dimensionId, head);
        int surfY = sampleSurfaceY(level, head.getX(), head.getZ());
        int roof = Math.max(0, surfY - head.getY());
        int topY = Math.min(surfY, head.getY() + MAX_OVERBURDEN_SCAN);
        int solid = 0;
        int earth = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = head.getY() + 1; y < topY; y++) {
            cursor.set(head.getX(), y, head.getZ());
            BlockState state = level.getBlockState(cursor);
            if (state.isAir() || state.is(BlockTags.LEAVES)) {
                continue;
            }
            if (state.isSolidRender(level, cursor) || state.isCollisionShapeFullBlock(level, cursor)) {
                solid++;
            }
            if (isEarthOverburden(state)) {
                earth++;
            }
        }
        boolean underground = UndergroundAmbienceProfile.isSubterraneanImmediate(
                inLabZone, headSky, roof, solid, earth);
        lastImmediateLevel = level;
        lastImmediateHeadPos = head;
        lastPhysicallyUnderground = underground;
        return underground;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level != trackedLevel) {
            stopAll(mc);
            trackedLevel = level;
        }
        if (mc.isPaused()) {
            return;
        }
        if (level == null || player == null || !level.dimension().equals(Level.OVERWORLD)) {
            stopAll(mc);
            return;
        }

        clockTicks++;
        boolean physicallyUnderground = isPhysicallyUnderground(level, player);
        if (physicallyUnderground && !physicalAmbientFlushed) {
            AmbientSoundsBridge.stopAll();
            DistantSoundClient.stopActive(mc);
            physicalAmbientFlushed = true;
            scanCooldown = 0;
        } else if (!physicallyUnderground) {
            physicalAmbientFlushed = false;
        }

        boolean scanned = false;
        if (--scanCooldown <= 0) {
            scanCooldown = SCAN_INTERVAL_TICKS;
            sampleEnvironment(level, player);
            scanned = true;
        }

        currentWeight = UndergroundAmbienceProfile.stepWeight(currentWeight, lastSignal.targetWeight());
        smoothedDepth = Mth.lerp(0.04F, smoothedDepth, lastSignal.depthIntensity());

        boolean shouldFlush = currentWeight >= UndergroundAmbienceProfile.AMBIENT_FLUSH_THRESHOLD;
        if (shouldFlush && !ambientFlushed) {
            AmbientSoundsBridge.stopAll();
            DistantSoundClient.stopActive(mc);
            ambientFlushed = true;
            LOGGER.debug("[UndergroundAmbience] engaged (weight={}, depth={}, lab={})",
                    String.format("%.2f", currentWeight), String.format("%.2f", smoothedDepth), lastSignal.labCharacter());
        } else if ((shouldFlush || physicallyUnderground) && scanned && AmbientSoundsBridge.playingCount() > 0) {
            // Re-flush if any AmbientSounds stream survived transition so STREAMING pool stays free.
            AmbientSoundsBridge.stopAll();
        } else if (!shouldFlush && currentWeight < UndergroundAmbienceProfile.SURFACE_SUPPRESS_THRESHOLD) {
            if (ambientFlushed) {
                LOGGER.debug("[UndergroundAmbience] disengaged");
            }
            ambientFlushed = false;
        }

        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        boolean blowoutAudible = blowout.active() || blowout.phase() == BlowoutPhase.PRESSURE;
        boolean blowoutStrike = blowout.phase() == BlowoutPhase.STRIKE;
        float combatTension = AmbientMusicClient.currentTension();

        UndergroundAmbienceProfile.MixTargets mix = UndergroundAmbienceProfile.computeMix(
                currentWeight,
                smoothedDepth,
                lastSignal.labCharacter(),
                clockTicks,
                blowoutAudible,
                blowoutStrike,
                combatTension
        );

        SoundManager soundManager = mc.getSoundManager();
        ONE_SHOTS.removeIf(sound -> !soundManager.isActive(sound));

        ROOM_CHANNEL.update(soundManager, mix.roomVolume());
        updateDrones(soundManager, level.random, mix.droneVolume());
        updateOneShots(soundManager, level, player, mix.oneShotScale());
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        ResourceLocation location = sound.getLocation();
        boolean physicallyUnderground = isPhysicallyUnderground(mc.level, mc.player);
        if (UndergroundAmbienceProfile.shouldBlockWorldSound(
                location.getNamespace(), location.getPath(), lastHeadSkyLight, currentWeight, physicallyUnderground)) {
            event.setSound(null);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopAll(Minecraft.getInstance());
        trackedLevel = null;
    }

    private static void sampleEnvironment(ClientLevel level, LocalPlayer player) {
        lastImmediateHeadPos = null;
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        if (!level.hasChunkAt(head)) {
            return;
        }
        lastHeadSkyLight = level.getBrightness(LightLayer.SKY, head);

        boolean eligible = player.isAlive() && !player.isSpectator() && !player.isUnderWater();
        if (!eligible) {
            lastSignal = UndergroundAmbienceProfile.EnvironmentSignal.SURFACE;
            return;
        }

        String dimensionId = level.dimension().location().toString();
        boolean inSafeZone = ZoneRegionClientCache.isInSafeZone(dimensionId, head);
        if (inSafeZone) {
            lastSignal = UndergroundAmbienceProfile.EnvironmentSignal.SURFACE;
            return;
        }

        boolean inLabZone = isInUndergroundRegion(dimensionId, head);

        int skySum = 0;
        int skyCount = 0;
        int[] solidSamples = new int[LOCAL_OFFSETS.length];
        int[] earthSamples = new int[LOCAL_OFFSETS.length];
        int sampleCount = 0;
        int centerRoofDepth = 0;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < LOCAL_OFFSETS.length; i++) {
            int sx = head.getX() + LOCAL_OFFSETS[i][0];
            int sz = head.getZ() + LOCAL_OFFSETS[i][1];
            cursor.set(sx, head.getY(), sz);
            if (!level.hasChunkAt(cursor)) {
                continue;
            }
            int sl = level.getBrightness(LightLayer.SKY, cursor);
            skySum += sl;
            skyCount++;

            int surfY = sampleSurfaceY(level, sx, sz);
            int roof = Math.max(0, surfY - head.getY());
            if (i == 0) {
                centerRoofDepth = roof;
            }
            int topY = Math.min(surfY, head.getY() + MAX_OVERBURDEN_SCAN);
            int solid = 0;
            int earth = 0;
            for (int y = head.getY() + 1; y < topY; y++) {
                cursor.set(sx, y, sz);
                BlockState state = level.getBlockState(cursor);
                if (state.isAir() || state.is(BlockTags.LEAVES)) {
                    continue;
                }
                if (state.isSolidRender(level, cursor) || state.isCollisionShapeFullBlock(level, cursor)) {
                    solid++;
                }
                if (isEarthOverburden(state)) {
                    earth++;
                }
            }
            solidSamples[sampleCount] = solid;
            earthSamples[sampleCount] = earth;
            sampleCount++;
        }

        if (sampleCount == 0) {
            return;
        }
        int avgSkyLight = Math.round((float) skySum / skyCount);
        Arrays.sort(solidSamples, 0, sampleCount);
        Arrays.sort(earthSamples, 0, sampleCount);
        int medianSolid = solidSamples[sampleCount / 2];
        int medianEarth = earthSamples[sampleCount / 2];

        int groundDepth = sampleGroundDepth(level, head);

        lastSignal = UndergroundAmbienceProfile.classifyEnvironment(
                true,
                false,
                inLabZone,
                lastHeadSkyLight,
                avgSkyLight,
                centerRoofDepth,
                medianSolid,
                medianEarth,
                groundDepth
        );
    }

    private static int sampleGroundDepth(ClientLevel level, BlockPos head) {
        int[] heights = new int[RING_RADII.length * 8];
        int count = 0;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int radius : RING_RADII) {
            for (int i = 0; i < 8; i++) {
                int sx = head.getX() + (int) Math.round(COS_8[i] * radius);
                int sz = head.getZ() + (int) Math.round(SIN_8[i] * radius);
                probe.set(sx, head.getY(), sz);
                if (!level.hasChunkAt(probe)) {
                    continue;
                }
                heights[count++] = sampleSurfaceY(level, sx, sz);
            }
        }
        if (count == 0) {
            return 0;
        }
        Arrays.sort(heights, 0, count);
        int p15Index = Math.min(count - 1, (count * 15) / 100);
        return heights[p15Index] - head.getY();
    }

    /**
     * Uses the client-synced {@link Heightmap.Types#MOTION_BLOCKING} heightmap (avoids forcing
     * {@code Heightmap.primeHeightmaps} on every client chunk for server-only {@code MOTION_BLOCKING_NO_LEAVES})
     * and steps down through tree canopies to the first solid surface block.
     */
    private static int sampleSurfaceY(ClientLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        int minY = Math.max(level.getMinBuildHeight(), y - MAX_LEAF_DESCENT);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y - 1, z);
        while (pos.getY() >= minY) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.is(BlockTags.LEAVES)) {
                return pos.getY() + 1;
            }
            pos.move(0, -1, 0);
        }
        return y;
    }

    private static boolean isEarthOverburden(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY)
                || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.MOSSY_COBBLESTONE)
                || state.is(Blocks.BEDROCK);
    }

    private static boolean isInUndergroundRegion(String dimensionId, BlockPos position) {
        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            if (region.isVerticallyBounded()
                    && UndergroundAmbienceProfile.isUndergroundRegionDescriptor(region.id(), region.type())
                    && region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    private static void updateDrones(SoundManager manager, RandomSource random, float targetVolume) {
        if (targetVolume <= 0.004F) {
            for (LoopChannel channel : DRONE_CHANNELS) {
                channel.update(manager, 0.0F);
            }
            droneRotateTicks = -1;
            return;
        }
        if (droneRotateTicks < 0) {
            activeDroneIndex = random.nextInt(DRONE_CHANNELS.length);
            droneRotateTicks = UndergroundAmbienceProfile.droneRotationTicks(random.nextFloat());
        } else if (--droneRotateTicks <= 0) {
            int next = random.nextInt(DRONE_CHANNELS.length - 1);
            if (next >= activeDroneIndex) {
                next++;
            }
            activeDroneIndex = next;
            droneRotateTicks = UndergroundAmbienceProfile.droneRotationTicks(random.nextFloat());
        }
        for (int i = 0; i < DRONE_CHANNELS.length; i++) {
            DRONE_CHANNELS[i].update(manager, i == activeDroneIndex ? targetVolume : 0.0F);
        }
    }

    private static void updateOneShots(
            SoundManager manager,
            ClientLevel level,
            LocalPlayer player,
            float oneShotScale
    ) {
        if (oneShotScale <= 0.01F) {
            nextOneShotTicks = -1;
            return;
        }
        RandomSource random = level.random;
        if (nextOneShotTicks < 0) {
            nextOneShotTicks = UndergroundAmbienceProfile.initialOneShotDelayTicks(random.nextFloat());
            return;
        }
        if (--nextOneShotTicks > 0) {
            return;
        }
        UndergroundAmbienceProfile.OneShotFamily family = UndergroundAmbienceProfile.pickOneShotFamily(
                currentWeight, smoothedDepth, lastSignal.labCharacter(), lastOneShotFamily, random.nextFloat());
        lastOneShotFamily = family;

        float volume = UndergroundAmbienceProfile.oneShotVolume(family, oneShotScale, random.nextFloat());
        if (volume > 0.01F) {
            float pitch = UndergroundAmbienceProfile.oneShotPitch(family, random.nextFloat());
            double distance = UndergroundAmbienceProfile.oneShotDistance(family, random.nextFloat());
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double x = player.getX() + Math.cos(angle) * distance;
            double y = player.getEyeY() - 1.5D + random.nextDouble() * 4.5D;
            double z = player.getZ() + Math.sin(angle) * distance;

            SoundEvent event = resolveOneShotEvent(family);
            SoundInstance instance = new SimpleSoundInstance(
                    event.getLocation(),
                    SoundSource.AMBIENT,
                    volume,
                    pitch,
                    SoundInstance.createUnseededRandom(),
                    false,
                    0,
                    SoundInstance.Attenuation.LINEAR,
                    x,
                    y,
                    z,
                    false
            );
            ONE_SHOTS.add(instance);
            manager.play(instance);
        }
        nextOneShotTicks = UndergroundAmbienceProfile.nextOneShotDelayTicks(smoothedDepth, random.nextFloat());
    }

    private static SoundEvent resolveOneShotEvent(UndergroundAmbienceProfile.OneShotFamily family) {
        return switch (family) {
            case METAL -> ExampleMod.UNDERGROUND_FX_METAL.get();
            case THUD -> ExampleMod.UNDERGROUND_FX_THUD.get();
            case DRIP -> ExampleMod.UNDERGROUND_FX_DRIP.get();
            case DRAFT -> ExampleMod.UNDERGROUND_FX_DRAFT.get();
            case ELECTRIC -> ExampleMod.UNDERGROUND_FX_ELECTRIC.get();
            case EERIE -> ExampleMod.UNDERGROUND_FX_EERIE.get();
        };
    }

    private static void stopAll(Minecraft mc) {
        SoundManager manager = mc.getSoundManager();
        ROOM_CHANNEL.stop(manager);
        for (LoopChannel channel : DRONE_CHANNELS) {
            channel.stop(manager);
        }
        ONE_SHOTS.forEach(manager::stop);
        ONE_SHOTS.clear();
        clockTicks = 0L;
        scanCooldown = 0;
        lastImmediateLevel = null;
        lastImmediateHeadPos = null;
        lastPhysicallyUnderground = false;
        physicalAmbientFlushed = false;
        lastHeadSkyLight = 15;
        lastSignal = UndergroundAmbienceProfile.EnvironmentSignal.SURFACE;
        currentWeight = 0.0F;
        smoothedDepth = 0.0F;
        ambientFlushed = false;
        droneRotateTicks = -1;
        nextOneShotTicks = -1;
        lastOneShotFamily = null;
    }

    private static final class LoopChannel {
        private final Supplier<SoundEvent> eventSupplier;
        private final float fadeInRate;
        private final float fadeOutRate;
        private AmbientBed instance;
        private int startGrace;

        private LoopChannel(Supplier<SoundEvent> eventSupplier, float fadeInRate, float fadeOutRate) {
            this.eventSupplier = eventSupplier;
            this.fadeInRate = fadeInRate;
            this.fadeOutRate = fadeOutRate;
        }

        private void update(SoundManager manager, float target) {
            if (instance != null && instance.finished) {
                instance = null;
            }
            if (instance != null && startGrace > 0) {
                startGrace--;
            }
            if (instance != null && startGrace == 0 && !manager.isActive(instance)) {
                if (target > 0.004F) {
                    LOGGER.debug("[UndergroundAmbience] stream {} inactive after start (streaming pool busy?), retrying",
                            instance.getLocation());
                    if (currentWeight >= UndergroundAmbienceProfile.AMBIENT_BLOCK_THRESHOLD) {
                        AmbientSoundsBridge.stopAll();
                    }
                }
                instance = null;
            }
            if (target > 0.004F && instance == null) {
                instance = new AmbientBed(eventSupplier.get(), target, fadeInRate, fadeOutRate);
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

    private static final class AmbientBed extends AbstractTickableSoundInstance {
        private final float fadeInRate;
        private final float fadeOutRate;
        private float target;
        private boolean finished;

        private AmbientBed(SoundEvent event, float initialTarget, float fadeInRate, float fadeOutRate) {
            super(event, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.fadeInRate = fadeInRate;
            this.fadeOutRate = fadeOutRate;
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.volume = 0.02F;
            this.target = initialTarget;
        }

        @Override
        public void tick() {
            float rate = target > volume ? fadeInRate : fadeOutRate;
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
