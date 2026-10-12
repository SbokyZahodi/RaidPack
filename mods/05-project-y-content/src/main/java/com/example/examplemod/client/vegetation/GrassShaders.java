package com.example.examplemod.client.vegetation;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.io.IOException;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GrassShaders {
    static ShaderInstance wind;
    static ShaderInstance light;
    static ShaderInstance hysteria;
    private GrassShaders() { }

    /** Synchronize cached and physical bindings after renderers which use raw OpenGL. */
    static void bindTexture(int unit, int texture) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GlStateManager._bindTexture(texture);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "grass_hysteria"), GrassVertexFormat.FORMAT), shader -> hysteria = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "grass_light"),
                GrassVertexFormat.LIGHT), shader -> light = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ExampleMod.MODID, "grass_wind"), GrassVertexFormat.FORMAT), shader -> {
            wind = shader;
            NaturalGrassRenderer.invalidate();
        });
    }
}
