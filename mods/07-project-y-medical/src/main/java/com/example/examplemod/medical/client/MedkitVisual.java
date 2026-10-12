package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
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
import net.minecraftforge.registries.ForgeRegistries;

/** Hinged versions of the existing cases; inventory models remain intact. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MedkitVisual {
    private MedkitVisual() {
    }

    private static ResourceLocation model(String name) {
        return new ResourceLocation(ExampleMod.MODID, "item/medical/" + name);
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        for (String kit : new String[]{"medkit", "army_medkit", "sci_medkit"}) {
            event.register(model(kit + "_body"));
            event.register(model(kit + "_lid"));
        }
        event.register(model("dressing"));
    }

    static void renderCase(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light, float open) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        String kit = id == null ? "medkit" : id.getPath();
        draw(stack, model(kit + "_body"), pose, buffer, light);
        // Hinge is the back upper edge, in centered item-model coordinates.
        float hingeY = ("army_medkit".equals(kit) ? 13.0F : 12.0F) / 16.0F - 0.5F;
        float hingeZ = ("sci_medkit".equals(kit) ? 11.5F : 12.0F) / 16.0F - 0.5F;
        pose.pushPose();
        pose.translate(0.0F, hingeY, hingeZ);
        pose.mulPose(Axis.XP.rotationDegrees(105.0F * open));
        pose.translate(0.0F, -hingeY, -hingeZ);
        draw(stack, model(kit + "_lid"), pose, buffer, light);
        pose.popPose();
    }

    static void renderDressing(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light) {
        draw(stack, model("dressing"), pose, buffer, light);
    }

    private static void draw(ItemStack stack, ResourceLocation model, PoseStack pose,
                             MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        // ItemRenderer mutates its own pushed pose; no cached model survives a resource reload.
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }
}
