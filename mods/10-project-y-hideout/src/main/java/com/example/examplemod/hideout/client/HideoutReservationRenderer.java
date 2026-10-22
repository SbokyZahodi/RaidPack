package com.example.examplemod.hideout.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.hideout.HideoutReservations;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** Red voxel boundaries are a placement aid, never real blocks or persistent world markers. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HideoutReservationRenderer {
    // A private source also flushes correctly with Oculus's deferred world buffers.
    private static final MultiBufferSource.BufferSource BUFFERS = MultiBufferSource.immediate(new BufferBuilder(262144));
    private HideoutReservationRenderer() { }
    private static boolean furniture(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) return false;
        var id = ForgeRegistries.BLOCKS.getKey(item.getBlock());
        return id != null && id.getNamespace().equals("zcraft_decorations");
    }
    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        if (!HideoutClient.reservations() || mc.level == null || mc.player == null || mc.options.hideGui
                || mc.screen != null || !mc.level.dimension().equals(Level.OVERWORLD)
                || !(furniture(mc.player.getMainHandItem()) || furniture(mc.player.getOffhandItem()))) return;
        var camera = event.getCamera().getPosition();
        // Resolve optional models before opening a pose/buffer scope.
        var areas = HideoutReservations.all();
        var poses = event.getPoseStack();
        poses.pushPose();
        try {
            poses.translate(-camera.x, -camera.y, -camera.z);
            var lines = BUFFERS.getBuffer(RenderType.lines());
            for (var area : areas) {
                boolean upstairs = area.id().equals("laboratory");
                if (upstairs != (mc.player.getY() >= 74.25)) continue;
                for (BlockPos cell : area.cells()) {
                    if (cell.distToCenterSqr(camera) > 32 * 32) continue;
                    LevelRenderer.renderLineBox(poses, lines, new AABB(cell).deflate(.006), 1F, .08F, .06F, .8F);
                }
            }
        } finally {
            poses.popPose();
            BUFFERS.endBatch(RenderType.lines());
        }
    }
}
