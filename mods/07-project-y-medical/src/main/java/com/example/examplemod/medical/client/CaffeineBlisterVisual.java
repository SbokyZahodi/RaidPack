package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The pressed cell collapses against the foil and stays empty until the pack is put away. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CaffeineBlisterVisual {
    private static final ResourceLocation BODY = model("caffeine_blister_body");
    private static final ResourceLocation CELL = model("caffeine_blister_cell");
    private static final ResourceLocation LEFT_BODY = model("caffeine_blister_body_left");
    private static final ResourceLocation LEFT_CELL = model("caffeine_blister_cell_left");

    private CaffeineBlisterVisual() {
    }

    private static ResourceLocation model(String name) {
        return new ResourceLocation(ExampleMod.MODID, "item/medical/" + name);
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        event.register(BODY);
        event.register(CELL);
        event.register(LEFT_BODY);
        event.register(LEFT_CELL);
    }

    static void render(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light,
                       float collapse, boolean leftHanded) {
        draw(stack, leftHanded ? LEFT_BODY : BODY, pose, buffer, light);
        pose.pushPose();
        // Flatten only the selected dome around the foil's upper surface.
        float foilY = 7.6F / 16.0F - .5F;
        pose.translate(0, foilY, 0);
        pose.scale(1, 1.0F - collapse * .94F, 1);
        pose.translate(0, -foilY, 0);
        draw(stack, leftHanded ? LEFT_CELL : CELL, pose, buffer, light);
        pose.popPose();
    }

    private static void draw(ItemStack stack, ResourceLocation model, PoseStack pose,
                             MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }
}
