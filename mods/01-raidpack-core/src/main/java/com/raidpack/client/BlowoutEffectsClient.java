package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.compat.oculus.OculusWindUniforms;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Client-side 3D atmospheric blowout effects designed to make emissions vividly
 * readable both outdoors and when watching through a shelter window or doorway:
 *
 * <ul>
 *   <li>Branching 3D anomalous lightning bolts + localized cloud sheet-lightning flashes</li>
 *   <li>Strictly outdoor hurricane wind stream (dust streaks, glowing embers, blown leaves)</li>
 *   <li>Shelter ceiling dust &amp; plaster crumbs dislodged by heavy shockwaves</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutEffectsClient {
    private static final float WIND_X = 0.8660254F;
    private static final float WIND_Z = 0.5F;
    private static final float CROSS_X = -0.5F;
    private static final float CROSS_Z = 0.8660254F;

    private static final int MAX_BOLTS = 8;
    private static final int MAX_PARTICLES = 280;

    private static final int KIND_DUST = 0;
    private static final int KIND_EMBER = 1;
    private static final int KIND_LEAF = 2;
    private static final int KIND_CEILING_DUST = 3;

    private static final List<Bolt> BOLTS = new ArrayList<>();
    private static final List<Particle> PARTICLES = new ArrayList<>();
    private static final List<PendingBoltSound> PENDING_SOUNDS = new ArrayList<>();
    private static final List<SoundInstance> ACTIVE_BOLT_SOUNDS = new ArrayList<>();
    private static final Random RANDOM = new Random();

    private static ClientLevel currentLevel;
    private static float flashDirX = 0.0F;
    private static float flashDirY = 0.65F;
    private static float flashDirZ = 0.76F;
    private static float sheetFlash;
    private static float prevSheetFlash;
    private static float boltFlash;
    private static float prevBoltFlash;
    private static int nextAmbientFlash;
    private static int nextCeilingTrickle;
    private static int boltSoundCooldown;
    private static boolean playerSubterranean;

    private BlowoutEffectsClient() {
    }

    /** True when the player is sealed underground (lab, bunker, tunnel) with no sky exposure. */
    static boolean isSubterranean() {
        return playerSubterranean;
    }

    /** Triggered in sync with sharp sky thunder cracks in late WARNING and STRIKE. */
    public static void onCrack(boolean sheltered) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        if (computeSubterranean(mc.level, mc.player)) {
            return;
        }
        // Spawn a visible 3D bolt paired with its own directional 3D thunderclap.
        spawnBolt(mc, 0.92F, false, true);
        if (sheltered && RANDOM.nextFloat() < 0.45F) {
            spawnCeilingDust(mc, 8, 0.45F);
        }
    }

    /** Triggered in sync with major blowout impacts, waves, and close strikes. */
    public static void onShockwave(float strength, boolean sheltered, boolean playBoltCrack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        float clamped = Mth.clamp(strength, 0.2F, 1.0F);
        boolean subterranean = computeSubterranean(mc.level, mc.player);
        if (!subterranean) {
            spawnBolt(mc, clamped, clamped >= 0.85F, playBoltCrack);
            if (clamped >= 0.90F) {
                // Opening impact / massive strike: fire a second fork off to the side.
                spawnBolt(mc, 0.85F, false, false);
            }
        }
        if (sheltered || subterranean) {
            int count = Math.round(12.0F + 18.0F * clamped);
            spawnCeilingDust(mc, count, clamped);
        }
    }

    public static float boltFlash(float partialTick) {
        return Mth.lerp(partialTick, prevBoltFlash, boltFlash);
    }

    public static float flashDirX() { return flashDirX; }
    public static float flashDirY() { return flashDirY; }
    public static float flashDirZ() { return flashDirZ; }

    public static boolean hasVisibleEffects() {
        return !BOLTS.isEmpty() || !PARTICLES.isEmpty();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    private static void reset() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && !ACTIVE_BOLT_SOUNDS.isEmpty()) {
            SoundManager manager = mc.getSoundManager();
            ACTIVE_BOLT_SOUNDS.forEach(manager::stop);
        }
        BOLTS.clear();
        PARTICLES.clear();
        PENDING_SOUNDS.clear();
        ACTIVE_BOLT_SOUNDS.clear();
        currentLevel = null;
        sheetFlash = prevSheetFlash = 0.0F;
        boltFlash = prevBoltFlash = 0.0F;
        nextAmbientFlash = 0;
        nextCeilingTrickle = 0;
        boltSoundCooldown = 0;
        playerSubterranean = false;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) {
            return;
        }
        ClientLevel level = mc.level;
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (level == null || mc.player == null || !level.dimension().equals(Level.OVERWORLD)) {
            if (!BOLTS.isEmpty() || !PARTICLES.isEmpty() || boltFlash > 0.0F) {
                reset();
            }
            return;
        }
        if (currentLevel != level) {
            reset();
            currentLevel = level;
        }

        prevSheetFlash = sheetFlash;
        prevBoltFlash = boltFlash;
        sheetFlash *= 0.72F;
        if (sheetFlash < 0.005F) {
            sheetFlash = 0.0F;
        }

        // Advance active 3D lightning bolts and compute strongest active flash.
        float peakBolt = sheetFlash;
        Iterator<Bolt> boltIt = BOLTS.iterator();
        while (boltIt.hasNext()) {
            Bolt bolt = boltIt.next();
            bolt.age++;
            if (bolt.age >= bolt.maxAge) {
                boltIt.remove();
                continue;
            }
            float f = BlowoutEffectsMath.boltFlicker(bolt.age / (float) bolt.maxAge) * bolt.strength;
            if (f > peakBolt) {
                peakBolt = f;
                flashDirX = bolt.dirX;
                flashDirY = bolt.dirY;
                flashDirZ = bolt.dirZ;
            }
        }
        boltFlash = Mth.clamp(peakBolt, 0.0F, 1.0F);

        playerSubterranean = computeSubterranean(level, mc.player);
        if (playerSubterranean) {
            BOLTS.clear();
            sheetFlash = 0.0F;
            boltFlash = 0.0F;
        }

        boolean active = snapshot.active();
        float wind = active ? OculusWindUniforms.blowoutWind(snapshot.phase(), snapshot.progress()) : 0.0F;
        if (boltSoundCooldown > 0) {
            boltSoundCooldown--;
        }

        if (active) {
            tickPendingBoltSounds(mc, snapshot.sheltered());
            if (!playerSubterranean) {
                tickAmbientLightning(mc, snapshot);
                tickOutdoorWindParticles(mc, level, snapshot, wind);
            }
            if ((snapshot.sheltered() || playerSubterranean) && snapshot.phase() == BlowoutPhase.STRIKE) {
                if (--nextCeilingTrickle <= 0) {
                    spawnCeilingDust(mc, 4 + RANDOM.nextInt(4), 0.35F);
                    nextCeilingTrickle = 18 + RANDOM.nextInt(26);
                }
            }
        } else if (!PENDING_SOUNDS.isEmpty() || !ACTIVE_BOLT_SOUNDS.isEmpty()) {
            PENDING_SOUNDS.clear();
            SoundManager manager = mc.getSoundManager();
            ACTIVE_BOLT_SOUNDS.forEach(manager::stop);
            ACTIVE_BOLT_SOUNDS.clear();
        }

        tickParticles(level, wind);
    }

    private static void tickPendingBoltSounds(Minecraft mc, boolean sheltered) {
        SoundManager manager = mc.getSoundManager();
        ACTIVE_BOLT_SOUNDS.removeIf(sound -> !manager.isActive(sound));
        if (PENDING_SOUNDS.isEmpty()) {
            return;
        }
        Iterator<PendingBoltSound> it = PENDING_SOUNDS.iterator();
        while (it.hasNext()) {
            PendingBoltSound pending = it.next();
            if (--pending.ticksLeft > 0) {
                continue;
            }
            it.remove();
            SoundEvent event = sheltered
                    ? ExampleMod.BLOWOUT_BOLT_SHELTER.get()
                    : ExampleMod.BLOWOUT_BOLT.get();
            float undergroundScale = com.raidpack.blowout.BlowoutAudioProfile.surfaceWeatherScale(
                    UndergroundAmbienceClient.currentWeight());
            float vol = BlowoutEffectsMath.boltSoundVolume(pending.distance, pending.strength, sheltered)
                    * undergroundScale;
            if (vol > 0.03F) {
                float pitch = BlowoutEffectsMath.boltSoundPitch(pending.distance, RANDOM.nextFloat());
                // Place the directional mono source 0.25 blocks from the listener's head in the
                // bolt's world direction with Attenuation.NONE: OpenAL gives true 3D L/R panning
                // while Sound Physics Remastered cannot crush or wall-occlude it to silence.
                Vec3 eye = mc.player.getEyePosition();
                double sx = eye.x + pending.dirX * 0.25D;
                double sy = eye.y + pending.dirY * 0.12D;
                double sz = eye.z + pending.dirZ * 0.25D;
                SoundInstance sound = new SimpleSoundInstance(
                        event.getLocation(), SoundSource.WEATHER,
                        vol, pitch, SoundInstance.createUnseededRandom(),
                        false, 0, SoundInstance.Attenuation.NONE,
                        sx, sy, sz, false);
                ACTIVE_BOLT_SOUNDS.add(sound);
                manager.play(sound);
            }

            // Close thunderclaps give a crisp arrival jolt and dislodge a little ceiling dust indoors.
            if (pending.distance <= 80.0D) {
                float closeness = (float) Mth.clamp((85.0D - pending.distance) / 48.0D, 0.2F, 1.0F);
                BlowoutOverlay.impulse(closeness * (sheltered ? 0.24F : 0.38F) * pending.strength);
                if (sheltered && pending.distance <= 68.0D) {
                    spawnCeilingDust(mc, 4 + RANDOM.nextInt(4), closeness * 0.6F);
                }
            }
        }
    }

    private static void tickAmbientLightning(Minecraft mc, BlowoutClient.Snapshot snapshot) {
        BlowoutPhase phase = snapshot.phase();
        float progress = snapshot.progress();
        boolean sheltered = snapshot.sheltered();
        boolean canFlash = (phase == BlowoutPhase.WARNING && progress >= 0.50F)
                || phase == BlowoutPhase.STRIKE
                || (phase == BlowoutPhase.FADING && progress <= 0.55F);
        if (!canFlash) {
            return;
        }
        if (--nextAmbientFlash > 0) {
            return;
        }
        if (phase == BlowoutPhase.STRIKE) {
            if (boltSoundCooldown <= 0 && RANDOM.nextFloat() < 0.72F) {
                spawnBolt(mc, 0.72F + RANDOM.nextFloat() * 0.28F, false, true);
            } else if (RANDOM.nextFloat() < 0.45F) {
                // Distant visible bolt between loud thunderclaps keeps the storm alive outside windows.
                spawnBolt(mc, 0.55F + RANDOM.nextFloat() * 0.35F, false, false);
            } else {
                triggerSheetLightning(mc, 0.58F + RANDOM.nextFloat() * 0.36F, sheltered);
            }
            nextAmbientFlash = 12 + RANDOM.nextInt(20);
        } else if (phase == BlowoutPhase.WARNING) {
            float late = Mth.clamp((progress - 0.50F) / 0.50F, 0.0F, 1.0F);
            if (boltSoundCooldown <= 0 && RANDOM.nextFloat() < 0.38F + 0.40F * late) {
                spawnBolt(mc, 0.50F + 0.42F * late, false, true);
            } else {
                triggerSheetLightning(mc, 0.36F + 0.44F * late, sheltered);
            }
            nextAmbientFlash = Math.round(Mth.lerp(late, 42.0F, 18.0F)) + RANDOM.nextInt(18);
        } else {
            triggerSheetLightning(mc, 0.40F * (1.0F - progress), sheltered);
            nextAmbientFlash = 24 + RANDOM.nextInt(28);
        }
    }

    private static void triggerSheetLightning(Minecraft mc, float strength, boolean sheltered) {
        if (playerSubterranean) {
            return;
        }
        double yaw = pickStrikeYaw(mc, sheltered);
        double elev = sheltered
                ? (0.09D + RANDOM.nextDouble() * 0.23D)
                : (0.18D + RANDOM.nextDouble() * 0.36D);
        float cosE = (float) Math.cos(elev);
        flashDirX = (float) Math.cos(yaw) * cosE;
        flashDirY = (float) Math.sin(elev);
        flashDirZ = (float) Math.sin(yaw) * cosE;
        sheetFlash = Math.max(sheetFlash, Mth.clamp(strength, 0.0F, 1.0F));
        boltFlash = Math.max(boltFlash, sheetFlash);
    }

    private static void spawnBolt(Minecraft mc, float strength, boolean massive, boolean playPositionalSound) {
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null || playerSubterranean) {
            return;
        }
        boolean sheltered = BlowoutClient.snapshot().sheltered();
        Vec3 eye = player.getEyePosition();
        int renderBlocks = Math.max(32, mc.options.getEffectiveRenderDistance() * 16 - 8);
        double minDist = sheltered ? (massive ? 30.0D : 24.0D) : (massive ? 40.0D : 32.0D);
        double maxDist = Math.min(sheltered ? (massive ? 80.0D : 90.0D) : (massive ? 102.0D : 120.0D), renderBlocks);
        if (maxDist <= minDist + 4.0D) {
            minDist = Math.max(16.0D, maxDist - 12.0D);
        }

        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        BlowoutEffectsMath.SurfaceHeightLookup surfaceLookup = (bx, bz) -> outdoorSurfaceY(level, bx, bz, probe);

        List<BlowoutEffectsMath.Segment> chosenSegments = null;
        float chosenTopX = 0.0F;
        float chosenTopY = 0.0F;
        float chosenTopZ = 0.0F;
        float chosenBotY = 0.0F;
        double chosenDist = 0.0D;

        List<BlowoutEffectsMath.Segment> fallbackSegments = null;
        float fallbackTopX = 0.0F;
        float fallbackTopY = 0.0F;
        float fallbackTopZ = 0.0F;
        float fallbackBotY = 0.0F;
        double fallbackDist = 0.0D;

        final int maxAttempts = 10;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            double yaw = pickStrikeYaw(mc, sheltered);
            double dist = minDist + RANDOM.nextDouble() * Math.max(4.0D, maxDist - minDist);
            float botX = (float) (eye.x + Math.cos(yaw) * dist);
            float botZ = (float) (eye.z + Math.sin(yaw) * dist);
            int surfaceY = surfaceLookup.surfaceY(Mth.floor(botX), Mth.floor(botZ));
            if (surfaceY == Integer.MIN_VALUE) {
                continue;
            }
            // When looking out from a surface building, prefer open ground outside windows
            // over high roofs on the first few tries while still never striking below any roof.
            if (sheltered && attempt < 6 && surfaceY > eye.y + 12.0D) {
                continue;
            }

            float botY = (float) surfaceY;
            float topY = botY + (sheltered
                    ? (46.0F + RANDOM.nextFloat() * 34.0F)
                    : (64.0F + RANDOM.nextFloat() * 48.0F));
            float topX = botX + (RANDOM.nextFloat() * 2.0F - 1.0F) * 20.0F;
            float topZ = botZ + (RANDOM.nextFloat() * 2.0F - 1.0F) * 20.0F;
            int topSurfaceY = surfaceLookup.surfaceY(Mth.floor(topX), Mth.floor(topZ));
            if (topSurfaceY == Integer.MIN_VALUE || topY < topSurfaceY + 12.0F) {
                continue;
            }

            float width = (massive ? 2.4F : 1.6F) + RANDOM.nextFloat() * 0.75F;
            List<BlowoutEffectsMath.Segment> rawSegments = BlowoutEffectsMath.buildBolt(
                    topX, topY, topZ, botX, botY, botZ, width, RANDOM);

            boolean trunkClear = rawSegments.size() >= BlowoutEffectsMath.MAIN_TRUNK_SEGMENTS;
            for (int i = 0; trunkClear && i < BlowoutEffectsMath.MAIN_TRUNK_SEGMENTS; i++) {
                if (!BlowoutEffectsMath.isSegmentOutdoor(rawSegments.get(i), surfaceLookup, 0.25F)) {
                    trunkClear = false;
                }
            }
            List<BlowoutEffectsMath.Segment> outdoorSegments = BlowoutEffectsMath.filterOutdoorSegments(
                    rawSegments, surfaceLookup, 0.25F);
            if (trunkClear && !outdoorSegments.isEmpty()) {
                chosenSegments = outdoorSegments;
                chosenTopX = topX;
                chosenTopY = topY;
                chosenTopZ = topZ;
                chosenBotY = botY;
                chosenDist = dist;
                break;
            }
            if (outdoorSegments.size() >= 6
                    && (fallbackSegments == null || outdoorSegments.size() > fallbackSegments.size())) {
                fallbackSegments = outdoorSegments;
                fallbackTopX = topX;
                fallbackTopY = topY;
                fallbackTopZ = topZ;
                fallbackBotY = botY;
                fallbackDist = dist;
            }
        }

        if (chosenSegments == null) {
            if (fallbackSegments == null) {
                return;
            }
            chosenSegments = fallbackSegments;
            chosenTopX = fallbackTopX;
            chosenTopY = fallbackTopY;
            chosenTopZ = fallbackTopZ;
            chosenBotY = fallbackBotY;
            chosenDist = fallbackDist;
        }

        if (BOLTS.size() >= MAX_BOLTS) {
            BOLTS.remove(0);
        }

        // Direction toward upper cloud origin for localized skybox sheet-lightning bloom.
        // Keep sheltered flash elevation lower so the sky bloom is visible through window apertures.
        float dx = chosenTopX - (float) eye.x;
        float bloomY = sheltered ? (chosenTopY * 0.42F + chosenBotY * 0.58F) : (chosenTopY * 0.65F + chosenBotY * 0.35F);
        float dy = bloomY - (float) eye.y;
        float dz = chosenTopZ - (float) eye.z;
        float len = Math.max(0.001F, Mth.sqrt(dx * dx + dy * dy + dz * dz));
        float dirX = dx / len;
        float dirY = dy / len;
        float dirZ = dz / len;

        // Mostly fiery crimson-amber bolts; occasional eerie psi-violet/cyan discharge in STRIKE.
        boolean psiTint = BlowoutClient.snapshot().phase() == BlowoutPhase.STRIKE && RANDOM.nextFloat() < 0.24F;
        float r = psiTint ? 0.86F : 1.00F;
        float g = psiTint ? 0.44F : 0.38F;
        float b = psiTint ? 0.96F : 0.14F;

        int maxAge = (massive ? 9 : 7) + RANDOM.nextInt(4);
        float clampedStrength = Mth.clamp(strength, 0.38F, 1.0F);
        BOLTS.add(new Bolt(chosenSegments, chosenTopX, chosenTopY, chosenTopZ, dirX, dirY, dirZ,
                clampedStrength, r, g, b, maxAge));

        if (playPositionalSound) {
            int delay = BlowoutEffectsMath.boltSoundDelayTicks(chosenDist);
            PENDING_SOUNDS.add(new PendingBoltSound(dirX, dirY, dirZ, chosenDist, clampedStrength, delay));
            boltSoundCooldown = 14;
        }

        flashDirX = dirX;
        flashDirY = dirY;
        flashDirZ = dirZ;
        sheetFlash = Math.max(sheetFlash, strength * 0.90F);
        boltFlash = Math.max(boltFlash, strength);
    }

    /**
     * Returns the Y directly above the highest surface/roof block in the column, or
     * {@link Integer#MIN_VALUE} when the column is unloaded.
     */
    private static int outdoorSurfaceY(ClientLevel level, int bx, int bz, BlockPos.MutableBlockPos probe) {
        int minY = level.getMinBuildHeight();
        probe.set(bx, minY, bz);
        if (!level.hasChunkAt(probe)) {
            return Integer.MIN_VALUE;
        }
        int motion = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
        int highest = Math.max(motion, surface);
        return highest > minY ? highest : Integer.MIN_VALUE;
    }

    /**
     * Detects subterranean labs, bunkers, and tunnels immediately (even on the first tick
     * after login or inside subterranean safe zones where {@link UndergroundAmbienceClient}
     * stays silent for safe-zone music).
     */
    private static boolean computeSubterranean(ClientLevel level, LocalPlayer player) {
        if (UndergroundAmbienceClient.isSuppressingSurfaceAmbience()) {
            return true;
        }
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        if (!level.hasChunkAt(head)) {
            return false;
        }
        if (level.getBrightness(LightLayer.SKY, head) > 0) {
            return false;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int surfaceY = outdoorSurfaceY(level, head.getX(), head.getZ(), cursor);
        if (surfaceY == Integer.MIN_VALUE || surfaceY - head.getY() < 6) {
            return false;
        }
        int solid = 0;
        int maxScanY = Math.min(surfaceY, head.getY() + 24);
        for (int y = head.getY() + 1; y < maxScanY; y++) {
            cursor.set(head.getX(), y, head.getZ());
            BlockState state = level.getBlockState(cursor);
            if (!state.isAir() && !state.is(BlockTags.LEAVES)
                    && (state.isSolidRender(level, cursor) || state.isCollisionShapeFullBlock(level, cursor))) {
                if (++solid >= 3) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Biases strikes toward the player's viewing cone—more tightly when looking through a shelter window. */
    private static double pickStrikeYaw(Minecraft mc, boolean sheltered) {
        if (mc.player != null) {
            Vec3 look = mc.player.getLookAngle();
            double base = Math.atan2(look.z, look.x);
            float roll = RANDOM.nextFloat();
            if (sheltered) {
                if (roll < 0.52F) {
                    return base + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(24.0D);
                }
                if (roll < 0.85F) {
                    return base + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(52.0D);
                }
            } else if (roll < 0.70F) {
                return base + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(56.0D);
            }
        }
        return RANDOM.nextDouble() * Math.PI * 2.0D;
    }

    private static void tickOutdoorWindParticles(Minecraft mc, ClientLevel level, BlowoutClient.Snapshot snapshot, float wind) {
        if (wind <= 0.08F || PARTICLES.size() >= MAX_PARTICLES) {
            return;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();
        double lookYaw = Math.atan2(look.z, look.x);
        boolean sheltered = snapshot.sheltered();
        // Fiery embers ignite once the storm sky begins reddening; early overcast WARNING flies dust & leaves.
        float red = Mth.clamp(snapshot.intensity() / 0.70F, 0.0F, 1.0F);
        boolean embersActive = snapshot.intensity() >= 0.08F
                || (snapshot.phase() == BlowoutPhase.WARNING && snapshot.progress() >= 0.65F)
                || snapshot.phase() == BlowoutPhase.STRIKE
                || (snapshot.phase() == BlowoutPhase.FADING && snapshot.progress() <= 0.65F);

        // Sheltered players spend many probes inside building roofs, so probe harder toward the view cone
        // while capping actual spawned count per tick so open fields never over-spawn.
        int attempts = Math.round((sheltered ? 14.0F : 7.0F) + (sheltered ? 28.0F : 16.0F) * wind);
        int maxSpawn = Math.round(5.0F + 9.0F * wind);
        int spawned = 0;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos ahead = new BlockPos.MutableBlockPos();

        for (int i = 0; i < attempts && spawned < maxSpawn && PARTICLES.size() < MAX_PARTICLES; i++) {
            double angle;
            double dist;
            if (sheltered) {
                float sector = RANDOM.nextFloat();
                if (sector < 0.45F) {
                    angle = lookYaw + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(22.0D);
                } else if (sector < 0.82F) {
                    angle = lookYaw + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(44.0D);
                } else {
                    angle = RANDOM.nextDouble() * Math.PI * 2.0D;
                }
                dist = 4.0D + RANDOM.nextDouble() * 30.0D;
            } else {
                angle = RANDOM.nextFloat() < 0.65F
                        ? lookYaw + (RANDOM.nextDouble() * 2.0D - 1.0D) * Math.toRadians(62.0D)
                        : RANDOM.nextDouble() * Math.PI * 2.0D;
                dist = 3.5D + RANDOM.nextDouble() * 24.0D;
            }
            double sx = eye.x + Math.cos(angle) * dist - WIND_X * 3.5D;
            double sz = eye.z + Math.sin(angle) * dist - WIND_Z * 3.5D;
            double sy = eye.y - 2.0D + RANDOM.nextDouble() * (sheltered ? 13.5D : 11.5D);

            probe.set(Mth.floor(sx), Mth.floor(sy), Mth.floor(sz));
            if (!level.isLoaded(probe) || !level.canSeeSky(probe) || !level.getBlockState(probe).isAir()) {
                continue;
            }
            ahead.set(Mth.floor(sx + WIND_X * 2.0D), Mth.floor(sy), Mth.floor(sz + WIND_Z * 2.0D));
            if (!level.canSeeSky(ahead) || !level.getBlockState(ahead).isAir()) {
                continue;
            }

            float roll = RANDOM.nextFloat();
            float speed = (0.38F + 0.54F * wind) * (0.78F + RANDOM.nextFloat() * 0.48F);
            float cross = (RANDOM.nextFloat() * 2.0F - 1.0F) * (0.06F + 0.08F * wind);
            float vx = WIND_X * speed + CROSS_X * cross;
            float vz = WIND_Z * speed + CROSS_Z * cross;

            if (roll < 0.38F) {
                // Fast wind-borne dust / mist streak sized to read cleanly both outdoors and across a yard through windows.
                float vy = (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.045F;
                float halfLen = 1.45F + RANDOM.nextFloat() * 1.60F;
                float halfWid = 0.38F + RANDOM.nextFloat() * 0.32F;
                float alpha = (0.14F + 0.16F * wind) * (0.75F + RANDOM.nextFloat() * 0.5F);
                float dr = Mth.lerp(red, 0.58F, 0.86F);
                float dg = Mth.lerp(red, 0.58F, 0.38F);
                float db = Mth.lerp(red, 0.57F, 0.20F);
                PARTICLES.add(new Particle(KIND_DUST, sx, sy, sz, vx, vy, vz,
                        halfLen, halfWid, dr, dg, db, alpha, 18 + RANDOM.nextInt(14)));
            } else if (embersActive && roll < 0.76F) {
                // Blazing wind-whipped anomalous ember / spark visible even at 15-30m outside windows.
                float vy = (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.08F + 0.018F;
                float halfLen = 0.42F + RANDOM.nextFloat() * 0.50F;
                float halfWid = 0.072F + RANDOM.nextFloat() * 0.055F;
                boolean hot = RANDOM.nextFloat() < 0.50F;
                PARTICLES.add(new Particle(KIND_EMBER, sx, sy, sz, vx * 1.15F, vy, vz * 1.15F,
                        halfLen, halfWid, 1.0F, hot ? 0.68F : 0.36F, hot ? 0.22F : 0.08F,
                        0.80F + RANDOM.nextFloat() * 0.20F, 16 + RANDOM.nextInt(16)));
            } else {
                // Tumbling dark leaf / dry debris whipped horizontally past windows.
                float vy = -0.02F + (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.075F;
                float size = 0.13F + RANDOM.nextFloat() * 0.09F;
                boolean dry = RANDOM.nextFloat() < 0.55F;
                PARTICLES.add(new Particle(KIND_LEAF, sx, sy, sz, vx * 0.94F, vy, vz * 0.94F,
                        size, size * 0.60F, dry ? 0.36F : 0.24F, dry ? 0.24F : 0.26F, dry ? 0.12F : 0.11F,
                        0.86F, 20 + RANDOM.nextInt(18)));
            }
            spawned++;
        }
    }

    /** Spawns fine dust and tiny plaster flakes falling from real ceiling blocks over a sheltered player. */
    private static void spawnCeilingDust(Minecraft mc, int count, float strength) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        Vec3 feet = mc.player.position();
        BlockPos.MutableBlockPos scan = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        int spawned = 0;

        for (int attempt = 0; attempt < count * 3 && spawned < count && PARTICLES.size() < MAX_PARTICLES; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2.0D;
            double dist = 0.7D + RANDOM.nextDouble() * 5.2D;
            int bx = Mth.floor(feet.x + Math.cos(angle) * dist);
            int bz = Mth.floor(feet.z + Math.sin(angle) * dist);
            int minY = Mth.floor(feet.y) + 2;
            int maxY = minY + 10;

            for (int y = minY; y <= maxY; y++) {
                scan.set(bx, y, bz);
                below.set(bx, y - 1, bz);
                if (!level.isLoaded(scan)) {
                    break;
                }
                if (level.getBlockState(scan).isSolidRender(level, scan) && level.getBlockState(below).isAir()) {
                    double px = bx + 0.1D + RANDOM.nextDouble() * 0.8D;
                    double py = y - 0.05D;
                    double pz = bz + 0.1D + RANDOM.nextDouble() * 0.8D;
                    float roomLight = 0.28F + 0.72F * (level.getMaxLocalRawBrightness(below) / 15.0F);
                    boolean puff = RANDOM.nextFloat() < 0.38F;
                    float shade = (puff ? 0.64F : 0.56F) * roomLight;
                    float size = puff ? (0.18F + RANDOM.nextFloat() * 0.18F) : (0.025F + RANDOM.nextFloat() * 0.030F);
                    float vy = puff ? (-0.015F - RANDOM.nextFloat() * 0.020F) : (-0.045F - RANDOM.nextFloat() * 0.055F);
                    float vx = (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.014F;
                    float vz = (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.014F;
                    float alpha = puff
                            ? (0.11F + 0.09F * strength)
                            : (0.42F + 0.25F * strength);
                    int life = puff ? (32 + RANDOM.nextInt(22)) : (22 + RANDOM.nextInt(20));
                    Particle particle = new Particle(KIND_CEILING_DUST, px, py, pz, vx, vy, vz,
                            size, size, shade * 1.02F, shade * 0.99F, shade * 0.93F, alpha, life);
                    particle.gravity = puff ? 0.0005F : 0.0045F;
                    PARTICLES.add(particle);
                    spawned++;
                    break;
                }
            }
        }
    }

    private static void tickParticles(ClientLevel level, float wind) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Iterator<Particle> it = PARTICLES.iterator();
        while (it.hasNext()) {
            Particle p = it.next();
            p.prevX = p.x;
            p.prevY = p.y;
            p.prevZ = p.z;
            p.prevRoll = p.roll;
            p.age++;
            if (p.age >= p.maxAge) {
                it.remove();
                continue;
            }
            if (p.kind == KIND_CEILING_DUST) {
                p.vy -= p.gravity;
                p.vx *= 0.95F;
                p.vz *= 0.95F;
                p.x += p.vx;
                p.y += p.vy;
                p.z += p.vz;
                pos.set(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
                if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir()) {
                    it.remove();
                }
            } else {
                // Organic swirling gusts along the prevailing wind direction.
                float swirl = (float) Math.sin(p.age * 0.38F + p.seed);
                float lift = (float) Math.cos(p.age * 0.27F + p.seed * 1.7F);
                p.x += p.vx + CROSS_X * swirl * 0.03F * (0.4F + wind);
                p.y += p.vy + lift * (p.kind == KIND_LEAF ? 0.038F : 0.022F);
                p.z += p.vz + CROSS_Z * swirl * 0.03F * (0.4F + wind);
                p.roll += p.spin;

                pos.set(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
                // Strictly keep wind particles outdoors: dissipate quickly if they reach shelter or walls.
                if (!level.isLoaded(pos) || !level.canSeeSky(pos) || !level.getBlockState(pos).isAir()) {
                    p.age = Math.max(p.age, p.maxAge - 2);
                }
            }
        }
    }

    /** Renders 3D depth-occluded bolts, wind stream, embers, leaves, and shelter ceiling dust. */
    static void render(
            Minecraft mc,
            float partialTick,
            PoseStack worldPose,
            Matrix4f worldProjection,
            ShaderInstance alphaShader,
            ShaderInstance addShader,
            float activeBoltFlash,
            float daylight,
            BlowoutDepthCapture.Capture depthCapture
    ) {
        if (!hasVisibleEffects()) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Matrix4f viewMat = worldPose.last().pose();
        // Extract camera right/up vectors directly from the world view matrix rows.
        float rightX = viewMat.m00(), rightY = viewMat.m10(), rightZ = viewMat.m20();
        float upX = viewMat.m01(), upY = viewMat.m11(), upZ = viewMat.m21();

        RenderSystem.setProjectionMatrix(worldProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();

        boolean useDepthMask = depthCapture != null && depthCapture.ready();
        if (useDepthMask) {
            RenderSystem.disableDepthTest();
        } else {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
        }
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();

        BufferBuilder builder = Tesselator.getInstance().getBuilder();

        try {
            // Pass 1: Alpha-blended dust streaks, tumbling leaves, and shelter ceiling dust.
            if (alphaShader != null && !PARTICLES.isEmpty()) {
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                for (Particle p : PARTICLES) {
                    if (p.kind == KIND_EMBER) {
                        continue;
                    }
                    float life = (p.age + partialTick) / p.maxAge;
                    if (life <= 0.0F || life >= 1.0F) {
                        continue;
                    }
                    float fade = Math.min(1.0F, life * 4.5F) * Math.min(1.0F, (1.0F - life) * 2.8F);
                    float alpha = Mth.clamp(p.a * fade, 0.0F, 1.0F);
                    if (alpha < 0.004F) {
                        continue;
                    }
                    float px = (float) (Mth.lerp(partialTick, p.prevX, p.x) - cam.x);
                    float py = (float) (Mth.lerp(partialTick, p.prevY, p.y) - cam.y);
                    float pz = (float) (Mth.lerp(partialTick, p.prevZ, p.z) - cam.z);

                    // Outdoor dust catches lightning flashes; shelter dust stays muted.
                    float flashLift = p.kind == KIND_DUST ? (1.0F + 1.25F * activeBoltFlash) : 1.0F;
                    float cr = Math.min(1.0F, p.r * flashLift);
                    float cg = Math.min(1.0F, p.g * flashLift);
                    float cb = Math.min(1.0F, p.b * flashLift);

                    if (p.kind == KIND_DUST) {
                        emitVelocityQuad(builder, viewMat, px, py, pz, p.vx, p.vy, p.vz,
                                p.halfLen, p.halfWid, 0.0F, cr, cg, cb, alpha);
                    } else if (p.kind == KIND_LEAF) {
                        float roll = Mth.lerp(partialTick, p.prevRoll, p.roll);
                        emitBillboardQuad(builder, viewMat, px, py, pz, rightX, rightY, rightZ,
                                upX, upY, upZ, p.halfWid, p.halfLen, roll, 3.0F, cr, cg, cb, alpha);
                    } else {
                        emitBillboardQuad(builder, viewMat, px, py, pz, rightX, rightY, rightZ,
                                upX, upY, upZ, p.halfLen, p.halfWid, 0.0F, 0.0F, cr, cg, cb, alpha);
                    }
                }
                BufferBuilder.RenderedBuffer rendered = builder.endOrDiscardIfEmpty();
                if (rendered != null) {
                    bindFxDepthUniforms(alphaShader, depthCapture, useDepthMask, daylight);
                    RenderSystem.setShader(() -> alphaShader);
                    RenderSystem.defaultBlendFunc();
                    BufferUploader.drawWithShader(rendered);
                }
            }

            // Pass 2: Additive 3D lightning bolts + blazing wind-driven embers.
            if (addShader != null && (!BOLTS.isEmpty() || !PARTICLES.isEmpty())) {
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

                for (Bolt bolt : BOLTS) {
                    float u = (bolt.age + partialTick) / bolt.maxAge;
                    float flicker = BlowoutEffectsMath.boltFlicker(u) * bolt.strength;
                    if (flicker < 0.01F) {
                        continue;
                    }
                    // Cloud burst glow at bolt origin.
                    float tx = bolt.topX - (float) cam.x;
                    float ty = bolt.topY - (float) cam.y;
                    float tz = bolt.topZ - (float) cam.z;
                    float burstSize = 20.0F + 14.0F * bolt.strength;
                    emitBillboardQuad(builder, viewMat, tx, ty, tz, rightX, rightY, rightZ,
                            upX, upY, upZ, burstSize, burstSize * 0.75F, 0.0F, 0.0F,
                            bolt.r, Math.min(1.0F, bolt.g + 0.30F), Math.min(1.0F, bolt.b + 0.25F),
                            Mth.clamp(flicker * 0.72F, 0.0F, 1.0F));

                    for (BlowoutEffectsMath.Segment seg : bolt.segments) {
                        float ax = seg.x0() - (float) cam.x;
                        float ay = seg.y0() - (float) cam.y;
                        float az = seg.z0() - (float) cam.z;
                        float bx = seg.x1() - (float) cam.x;
                        float by = seg.y1() - (float) cam.y;
                        float bz = seg.z1() - (float) cam.z;
                        float a = Mth.clamp(flicker * seg.brightness(), 0.0F, 1.0F);
                        emitRibbonSegment(builder, viewMat, ax, ay, az, bx, by, bz,
                                seg.width(), bolt.r, bolt.g, bolt.b, a);
                    }
                }

                for (Particle p : PARTICLES) {
                    if (p.kind != KIND_EMBER) {
                        continue;
                    }
                    float life = (p.age + partialTick) / p.maxAge;
                    if (life <= 0.0F || life >= 1.0F) {
                        continue;
                    }
                    float fade = Math.min(1.0F, life * 5.0F) * Math.min(1.0F, (1.0F - life) * 2.5F);
                    float alpha = Mth.clamp(p.a * fade, 0.0F, 1.0F);
                    if (alpha < 0.004F) {
                        continue;
                    }
                    float px = (float) (Mth.lerp(partialTick, p.prevX, p.x) - cam.x);
                    float py = (float) (Mth.lerp(partialTick, p.prevY, p.y) - cam.y);
                    float pz = (float) (Mth.lerp(partialTick, p.prevZ, p.z) - cam.z);
                    emitVelocityQuad(builder, viewMat, px, py, pz, p.vx, p.vy, p.vz,
                            p.halfLen, p.halfWid, 2.0F, p.r, p.g, p.b, alpha);
                }

                BufferBuilder.RenderedBuffer rendered = builder.endOrDiscardIfEmpty();
                if (rendered != null) {
                    bindFxDepthUniforms(addShader, depthCapture, useDepthMask, daylight);
                    RenderSystem.setShader(() -> addShader);
                    RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
                    BufferUploader.drawWithShader(rendered);
                }
            }
        } finally {
            if (builder.building()) {
                builder.endOrDiscardIfEmpty();
            }
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        }
    }

    private static void bindFxDepthUniforms(
            ShaderInstance shader,
            BlowoutDepthCapture.Capture depthCapture,
            boolean useDepthMask,
            float daylight
    ) {
        if (useDepthMask && depthCapture != null) {
            shader.setSampler("SolidDepth", depthCapture.solidDepthTex());
            shader.setSampler("SceneDepth", depthCapture.sceneDepthTex());
            shader.setSampler("SceneColor", depthCapture.sceneColorTex());
            var size = shader.getUniform("ScreenSize");
            if (size != null) {
                size.set((float) depthCapture.width(), (float) depthCapture.height());
            }
        }
        var mask = shader.getUniform("UseDepthMask");
        if (mask != null) {
            mask.set(useDepthMask ? 1.0F : 0.0F);
        }
        var day = shader.getUniform("Daylight");
        if (day != null) {
            day.set(daylight);
        }
    }

    private static void emitRibbonSegment(
            BufferBuilder builder, Matrix4f view,
            float ax, float ay, float az,
            float bx, float by, float bz,
            float halfWidth,
            float r, float g, float b, float a
    ) {
        float sx = bx - ax, sy = by - ay, sz = bz - az;
        float mx = (ax + bx) * 0.5F, my = (ay + by) * 0.5F, mz = (az + bz) * 0.5F;
        // Cross(segment, viewRay) yields a camera-facing side vector perpendicular to the bolt.
        float sideX = sy * mz - sz * my;
        float sideY = sz * mx - sx * mz;
        float sideZ = sx * my - sy * mx;
        float len = Mth.sqrt(sideX * sideX + sideY * sideY + sideZ * sideZ);
        if (len < 1.0E-5F) {
            sideX = 1.0F; sideY = 0.0F; sideZ = 0.0F;
        } else {
            sideX /= len; sideY /= len; sideZ /= len;
        }
        sideX *= halfWidth; sideY *= halfWidth; sideZ *= halfWidth;

        // Shape 1: lightning ribbon (UV.y in [1.01, 1.99]).
        builder.vertex(view, ax - sideX, ay - sideY, az - sideZ).uv(0.0F, 1.01F).color(r, g, b, a).endVertex();
        builder.vertex(view, ax + sideX, ay + sideY, az + sideZ).uv(1.0F, 1.01F).color(r, g, b, a).endVertex();
        builder.vertex(view, bx + sideX, by + sideY, bz + sideZ).uv(1.0F, 1.99F).color(r, g, b, a).endVertex();
        builder.vertex(view, bx - sideX, by - sideY, bz - sideZ).uv(0.0F, 1.99F).color(r, g, b, a).endVertex();
    }

    private static void emitVelocityQuad(
            BufferBuilder builder, Matrix4f view,
            float cx, float cy, float cz,
            float vx, float vy, float vz,
            float halfLen, float halfWid,
            float shapeBase,
            float r, float g, float b, float a
    ) {
        float vLen = Mth.sqrt(vx * vx + vy * vy + vz * vz);
        if (vLen < 1.0E-5F) {
            return;
        }
        float fx = vx / vLen, fy = vy / vLen, fz = vz / vLen;
        float sideX = fy * cz - fz * cy;
        float sideY = fz * cx - fx * cz;
        float sideZ = fx * cy - fy * cx;
        float sLen = Mth.sqrt(sideX * sideX + sideY * sideY + sideZ * sideZ);
        if (sLen < 1.0E-5F) {
            sideX = 0.0F; sideY = 1.0F; sideZ = 0.0F;
        } else {
            sideX /= sLen; sideY /= sLen; sideZ /= sLen;
        }
        fx *= halfLen; fy *= halfLen; fz *= halfLen;
        sideX *= halfWid; sideY *= halfWid; sideZ *= halfWid;

        float v0 = shapeBase + 0.01F;
        float v1 = shapeBase + 0.99F;
        builder.vertex(view, cx - fx - sideX, cy - fy - sideY, cz - fz - sideZ).uv(0.0F, v0).color(r, g, b, a).endVertex();
        builder.vertex(view, cx - fx + sideX, cy - fy + sideY, cz - fz + sideZ).uv(1.0F, v0).color(r, g, b, a).endVertex();
        builder.vertex(view, cx + fx + sideX, cy + fy + sideY, cz + fz + sideZ).uv(1.0F, v1).color(r, g, b, a).endVertex();
        builder.vertex(view, cx + fx - sideX, cy + fy - sideY, cz + fz - sideZ).uv(0.0F, v1).color(r, g, b, a).endVertex();
    }

    private static void emitBillboardQuad(
            BufferBuilder builder, Matrix4f view,
            float cx, float cy, float cz,
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float halfW, float halfH, float roll,
            float shapeBase,
            float r, float g, float b, float a
    ) {
        float cos = (float) Math.cos(roll);
        float sin = (float) Math.sin(roll);
        float ax = (rx * cos + ux * sin) * halfW;
        float ay = (ry * cos + uy * sin) * halfW;
        float az = (rz * cos + uz * sin) * halfW;
        float bx = (-rx * sin + ux * cos) * halfH;
        float by = (-ry * sin + uy * cos) * halfH;
        float bz = (-rz * sin + uz * cos) * halfH;

        float v0 = shapeBase + 0.01F;
        float v1 = shapeBase + 0.99F;
        builder.vertex(view, cx - ax - bx, cy - ay - by, cz - az - bz).uv(0.0F, v0).color(r, g, b, a).endVertex();
        builder.vertex(view, cx + ax - bx, cy + ay - by, cz + az - bz).uv(1.0F, v0).color(r, g, b, a).endVertex();
        builder.vertex(view, cx + ax + bx, cy + ay + by, cz + az + bz).uv(1.0F, v1).color(r, g, b, a).endVertex();
        builder.vertex(view, cx - ax + bx, cy - ay + by, cz - az + bz).uv(0.0F, v1).color(r, g, b, a).endVertex();
    }

    private static final class PendingBoltSound {
        final float dirX, dirY, dirZ;
        final double distance;
        final float strength;
        int ticksLeft;

        PendingBoltSound(float dirX, float dirY, float dirZ, double distance, float strength, int ticksLeft) {
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
            this.distance = distance;
            this.strength = strength;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class Bolt {
        final List<BlowoutEffectsMath.Segment> segments;
        final float topX, topY, topZ;
        final float dirX, dirY, dirZ;
        final float strength;
        final float r, g, b;
        final int maxAge;
        int age;

        Bolt(List<BlowoutEffectsMath.Segment> segments, float topX, float topY, float topZ,
             float dirX, float dirY, float dirZ, float strength, float r, float g, float b, int maxAge) {
            this.segments = segments;
            this.topX = topX; this.topY = topY; this.topZ = topZ;
            this.dirX = dirX; this.dirY = dirY; this.dirZ = dirZ;
            this.strength = strength;
            this.r = r; this.g = g; this.b = b;
            this.maxAge = maxAge;
        }
    }

    private static final class Particle {
        final int kind;
        double x, y, z;
        double prevX, prevY, prevZ;
        float vx, vy, vz;
        final float halfLen, halfWid;
        final float r, g, b, a;
        final int maxAge;
        final float seed;
        final float spin;
        float roll, prevRoll;
        float gravity;
        int age;

        Particle(int kind, double x, double y, double z, float vx, float vy, float vz,
                 float halfLen, float halfWid, float r, float g, float b, float a, int maxAge) {
            this.kind = kind;
            this.x = this.prevX = x;
            this.y = this.prevY = y;
            this.z = this.prevZ = z;
            this.vx = vx; this.vy = vy; this.vz = vz;
            this.halfLen = halfLen; this.halfWid = halfWid;
            this.r = r; this.g = g; this.b = b; this.a = a;
            this.maxAge = maxAge;
            this.seed = RANDOM.nextFloat() * 6.283185F;
            this.roll = this.prevRoll = RANDOM.nextFloat() * 6.283185F;
            this.spin = kind == KIND_LEAF ? (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.42F : 0.0F;
        }
    }
}
