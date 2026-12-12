package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import com.raidpack.client.RaidHudClient;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Client-only native illumination: personal exits never alter the saved world. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ExitFlareLightClient {
    private static final BlockState LIGHT = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15);
    /** Zcraft "Сигнальная палочка": drawn client-side instead of the old flame particles. */
    private static final ResourceLocation STICK_ID = new ResourceLocation("zcraft_decorations", "signalstick");
    // Server refreshes every 10 ticks; retire stale signals after 1.5 seconds.
    private static final int LIFETIME_TICKS = 30;
    private static final Map<BlockPos, BlockState> ORIGINALS = new HashMap<>();
    private static final Set<BlockPos> STICKS = new LinkedHashSet<>();
    private static ClientLevel currentLevel;
    private static long expiresAt;
    private static boolean stickResolved;
    private static BlockState stickState;

    private ExitFlareLightClient() { }

    public static void accept(ExitFlareLightPacket packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        if (currentLevel != level) {
            clear();
            currentLevel = level;
        }
        var iterator = ORIGINALS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (packet.sources().contains(entry.getKey())) continue;
            restore(level, entry.getKey(), entry.getValue());
            iterator.remove();
        }
        for (BlockPos pos : packet.sources()) {
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.equals(LIGHT) && ORIGINALS.containsKey(pos)) {
                // Server light-section updates may have replaced our local light data.
                level.getLightEngine().checkBlock(pos);
                continue;
            }
            ORIGINALS.remove(pos);
            // Never replace plants, fluids, real blocks or somebody else's light.
            if (!state.is(Blocks.AIR) && !state.is(Blocks.CAVE_AIR) && !state.is(Blocks.VOID_AIR)) continue;
            if (level.setBlock(pos, LIGHT, Block.UPDATE_CLIENTS)) ORIGINALS.put(pos, state);
        }
        STICKS.clear();
        for (BlockPos pos : packet.sticks()) {
            if (level.isOutsideBuildHeight(pos)) continue;
            STICKS.add(pos);
        }
        expiresAt = level.getGameTime() + LIFETIME_TICKS;
    }

    static List<BlockPos> activeFlares(ClientLevel level) {
        if (level == null || currentLevel != level || STICKS.isEmpty()) return List.of();
        return List.copyOf(STICKS);
    }

    private static void restore(ClientLevel level, BlockPos pos, BlockState original) {
        if (level.hasChunkAt(pos) && level.getBlockState(pos).equals(LIGHT)) {
            level.setBlock(pos, original, Block.UPDATE_CLIENTS);
        }
    }

    private static void clear() {
        if (currentLevel != null) ORIGINALS.forEach((pos, state) -> restore(currentLevel, pos, state));
        ORIGINALS.clear();
        STICKS.clear();
        currentLevel = null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (currentLevel != null && (minecraft.level != currentLevel
                || !RaidHudClient.snapshot().active() || currentLevel.getGameTime() >= expiresAt)) clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    @SubscribeEvent
    public static void renderSticks(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) return;
        if (currentLevel == null || STICKS.isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != currentLevel) return;
        BlockState stick = stickState();
        if (stick == null) return;
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        for (BlockPos pos : STICKS) {
            if (!currentLevel.hasChunkAt(pos)) continue;
            poseStack.pushPose();
            poseStack.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
            // Deterministic yaw from the block position so stick orientations differ per exit.
            double yaw = Math.floorMod(pos.getX() * 31 + pos.getZ(), 24) * 15.0D;
            poseStack.mulPose(Axis.YP.rotationDegrees((float) yaw));
            int light = LevelRenderer.getLightColor(currentLevel, pos);
            minecraft.getBlockRenderer().renderSingleBlock(stick, poseStack, buffers, light,
                    OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.cutout());
            poseStack.popPose();
        }
        buffers.endBatch(RenderType.cutout());
    }

    private static BlockState stickState() {
        if (!stickResolved) {
            stickResolved = true;
            Block stick = ForgeRegistries.BLOCKS.getValue(STICK_ID);
            stickState = stick == null ? null : stick.defaultBlockState();
        }
        return stickState;
    }
}
