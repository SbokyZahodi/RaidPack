package com.example.examplemod.ai.client;

import com.example.examplemod.ExampleMod;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Cached authored meshes in metres; material sources and OBJ exports live in assets-source. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class EventEquipmentMesh {
    static final ResourceLocation ATLAS = texture("field_equipment");
    private static final Map<String, EventEquipmentModel> MESHES = new HashMap<>();
    private EventEquipmentMesh() { }
    static ResourceLocation texture(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/events/" + name + ".png");
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> MESHES.clear());
    }
    private static EventEquipmentModel load(String name) {
        ResourceLocation location = new ResourceLocation(ExampleMod.MODID, "models/events/" + name + ".mesh.json");
        try (var reader = new InputStreamReader(Minecraft.getInstance().getResourceManager().open(location), StandardCharsets.UTF_8)) {
            return new EventEquipmentModel(JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("faces"));
        } catch (Exception exception) { ExampleMod.LOGGER.error("Cannot load event equipment {}", location, exception); }
        return new EventEquipmentModel(new com.google.gson.JsonArray());
    }
    static void render(String name, PoseStack poses, MultiBufferSource buffers, int light) {
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(ATLAS));
        MESHES.computeIfAbsent(name, EventEquipmentMesh::load).render(poses.last(), out, light);
    }
    static void vertex(VertexConsumer out, PoseStack.Pose pose, float x,float y,float z,
                       float u,float v,int color,int light,float nx,float ny,float nz) {
        out.vertex(pose.pose(),x,y,z).color(color>>16&255,color>>8&255,color&255,color>>>24)
                .uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(pose.normal(),nx,ny,nz).endVertex();
    }
    static void panel(PoseStack poses, MultiBufferSource buffers, float x,float y,float z,
                      float width,float height,int color,int light) {
        panelTile(poses,buffers,x,y,z,width,height,color,light,4);
    }
    static void panelTile(PoseStack poses,MultiBufferSource buffers,float x,float y,float z,
                          float width,float height,int color,int light,int tile) {
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(ATLAS)); var p=poses.last();
        float u0=(tile%4)*.25F+.002F,u1=u0+.246F,v0=(tile/4)*.25F+.002F,v1=v0+.246F;
        vertex(out,p,x,y,z,u1,v1,color,light,0,0,-1);
        vertex(out,p,x,y+height,z,u1,v0,color,light,0,0,-1);
        vertex(out,p,x+width,y+height,z,u0,v0,color,light,0,0,-1);
        vertex(out,p,x+width,y,z,u0,v1,color,light,0,0,-1);
    }
}
