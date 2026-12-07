package com.example.examplemod.client.structures;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.structures.StorageTankBlockEntity;
import com.example.examplemod.content.structures.StorageTankContent;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Draw the authored metre-scale mesh once, with extended frustum bounds.
 * Geometry and texture are identical to the external BlueMap adapter. */
@Mod.EventBusSubscriber(modid=ExampleMod.MODID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class StorageTankRenderer implements BlockEntityRenderer<StorageTankBlockEntity> {
    private static final ResourceLocation TEXTURE=new ResourceLocation(ExampleMod.MODID,"textures/block/agroprom_storage_tank.png");
    private static final ResourceLocation MESH=new ResourceLocation(ExampleMod.MODID,"structures/agroprom_storage_tank.mesh.json");
    private static StorageTankMesh mesh;
    public StorageTankRenderer(BlockEntityRendererProvider.Context context) {}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StorageTankContent.TYPE.get(),StorageTankRenderer::new);
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> mesh=null);
    }
    private static StorageTankMesh mesh() {
        if (mesh!=null) return mesh;
        try (var stream=Minecraft.getInstance().getResourceManager().open(MESH);
             var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)) {
            return mesh=new StorageTankMesh(JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("faces"));
        } catch (Exception error) { ExampleMod.LOGGER.error("Cannot load authored storage tank mesh",error); }
        return mesh=new StorageTankMesh(new JsonArray());
    }
    @Override public void render(StorageTankBlockEntity tank,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        if (tank.getLevel()==null) return;
        int skyLight=LevelRenderer.getLightColor(tank.getLevel(),tank.getBlockPos().above(8));
        poses.pushPose();
        try {
            poses.mulPose(Axis.YP.rotationDegrees(tank.turn()*90));
            mesh().render(poses.last(),buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)),skyLight);
        } finally { poses.popPose(); }
    }
    // The mesh crosses section boundaries. Keep global registration so an
    // off-screen anchor section cannot hide its visible edge; Embeddium culls
    // global block entities using this entity's full render bounding box.
    @Override public boolean shouldRenderOffScreen(StorageTankBlockEntity tank) { return true; }
    @Override public int getViewDistance() { return 192; }
}
