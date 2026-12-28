package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * Replaces vanilla block step/fall sounds with Project Y's 13 real-recorded surface sets
 * resolved against the actual {@code STALKER_X256_PACK} block (including {@code FramedBlocks} camo)
 * and sky exposure (dusty outdoor asphalt vs clean subterranean bunker concrete).
 *
 * <p>Runs at {@link EventPriority#HIGH} before {@link RainFoleyClient} ({@code LOWEST}), preserving
 * the {@code .step} suffix, {@link SoundSource}, linear attenuation and coordinates so outdoor wet
 * footstep spray and Sound Physics Remastered room reverb continue working seamlessly.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FootstepSurfaceClient {
    /** Disabled per user request while keeping all 13 CC0 footstep sets and mapping preserved for later tuning. */
    public static final boolean ENABLED = false;

    private static final double LOCAL_PLAYER_MATCH_DIST_SQR = 1.44; // 1.2 blocks

    private static volatile boolean framedLookupInit;
    @Nullable
    private static Class<?> framedEntityClass;
    @Nullable
    private static Method getCamoMethod;
    @Nullable
    private static Method camoGetStateMethod;

    private FootstepSurfaceClient() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlaySound(PlaySoundEvent event) {
        if (!ENABLED) {
            return;
        }
        SoundInstance sound = event.getSound();
        if (sound == null || sound.isRelative() || sound.getAttenuation() != SoundInstance.Attenuation.LINEAR) {
            return;
        }
        SoundSource source = sound.getSource();
        if (source != SoundSource.PLAYERS && source != SoundSource.NEUTRAL && source != SoundSource.HOSTILE) {
            return;
        }
        ResourceLocation loc = sound.getLocation();
        if (!FootstepSurface.isInterceptableStepOrFall(loc.getNamespace(), loc.getPath())) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        double x = sound.getX();
        double y = sound.getY();
        double z = sound.getZ();
        BlockPos probeHead = BlockPos.containing(x, y + 0.5, z);
        if (!level.hasChunkAt(probeHead)) {
            return;
        }

        BlockState underfoot = findUnderfootBlock(level, x, y, z);
        String blockId = null;
        if (underfoot != null && !underfoot.isAir()) {
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(underfoot.getBlock());
            if (key != null) {
                blockId = key.toString();
            }
        }

        boolean outdoors = level.canSeeSky(probeHead);
        FootstepSurface surface = FootstepSurface.classifyBlockId(blockId, outdoors, loc.getPath());
        RegistryObject<SoundEvent> reg = ExampleMod.FOOTSTEP_SOUNDS.get(surface);
        if (reg == null || !reg.isPresent()) {
            return;
        }

        LocalPlayer player = mc.player;
        boolean isLocalPlayer = source == SoundSource.PLAYERS
                && player != null
                && player.distanceToSqr(x, y, z) <= LOCAL_PLAYER_MATCH_DIST_SQR;
        boolean sprinting = isLocalPlayer && player.isSprinting();
        boolean crouching = isLocalPlayer && player.isCrouching();
        boolean isFall = loc.getPath().endsWith(".fall");

        RandomSource random = SoundInstance.createUnseededRandom();
        float originalVolume = safeOriginalVolume(sound, isFall);
        FootstepSurface.StepParams params = FootstepSurface.computeParams(
                isFall, isLocalPlayer, sprinting, crouching, originalVolume, random.nextFloat());

        event.setSound(new SimpleSoundInstance(
                reg.get().getLocation(),
                source,
                params.volume(),
                params.pitch(),
                random,
                false,
                0,
                SoundInstance.Attenuation.LINEAR,
                x, y, z,
                false));
    }

    /**
     * Forge dispatches {@link PlaySoundEvent} before {@link SoundInstance#resolve}, so
     * {@code AbstractSoundInstance.getVolume()} throws NPE while {@code getSound() == null}.
     */
    static float safeOriginalVolume(SoundInstance sound, boolean isFall) {
        if (sound != null && sound.getSound() != null) {
            return sound.getVolume();
        }
        return isFall ? 0.50F : 0.15F;
    }

    @Nullable
    private static BlockState findUnderfootBlock(ClientLevel level, double x, double y, double z) {
        // 1. Direct column under the step coordinates (catches slabs, stairs, snow layers, full floors).
        for (double dy : new double[]{-0.08, -0.35, -0.75}) {
            BlockState resolved = sampleResolvedState(level, BlockPos.containing(x, y + dy, z));
            if (resolved != null) {
                return resolved;
            }
        }
        // 2. Slight horizontal offsets for players stepping right on a ledge/edge.
        double[][] offsets = {{0.24, 0.0}, {-0.24, 0.0}, {0.0, 0.24}, {0.0, -0.24}};
        for (double[] off : offsets) {
            BlockState resolved = sampleResolvedState(level, BlockPos.containing(x + off[0], y - 0.25, z + off[1]));
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    @Nullable
    private static BlockState sampleResolvedState(ClientLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return null;
        }
        // Unwrap FramedBlocks camouflage so slopes/slabs/collapsible floors sound like their real material.
        BlockState camo = unwrapFramedCamo(level, pos, state);
        if (camo != null && !camo.isAir()) {
            state = camo;
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (key != null && "zcraft_decorations".equals(key.getNamespace())) {
            // Skip flat floor decals (blood, scattered paper) that have no collision shape so the real floor plays.
            if (state.getCollisionShape(level, pos).isEmpty()) {
                return null;
            }
        }
        return state;
    }

    @Nullable
    private static BlockState unwrapFramedCamo(ClientLevel level, BlockPos pos, BlockState state) {
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (key == null || !"framedblocks".equals(key.getNamespace())) {
            return null;
        }
        initFramedReflection();
        if (framedEntityClass == null || getCamoMethod == null || camoGetStateMethod == null) {
            return null;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !framedEntityClass.isInstance(be)) {
            return null;
        }
        try {
            Object camo = getCamoMethod.invoke(be);
            if (camo != null) {
                Object camoState = camoGetStateMethod.invoke(camo);
                if (camoState instanceof BlockState bs && !bs.isAir()) {
                    return bs;
                }
            }
        } catch (Throwable ignored) {
            // Safe fallback to the framed block itself if FramedBlocks internals change.
        }
        return null;
    }

    private static void initFramedReflection() {
        if (framedLookupInit) {
            return;
        }
        framedLookupInit = true;
        try {
            Class<?> entityCls = Class.forName("xfacthd.framedblocks.api.block.blockentity.FramedBlockEntity");
            Class<?> camoCls = Class.forName("xfacthd.framedblocks.api.camo.CamoContainer");
            getCamoMethod = entityCls.getMethod("getCamo");
            camoGetStateMethod = camoCls.getMethod("getState");
            framedEntityClass = entityCls;
        } catch (Throwable ignored) {
            framedEntityClass = null;
        }
    }
}
