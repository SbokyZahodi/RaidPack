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

/** AI clamshell cases with a shared hinge and separate matching inventory icons. */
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
    }

    static void renderCase(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light, float open) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        String kit = id == null ? "medkit" : id.getPath();
        draw(stack, model(kit + "_body"), pose, buffer, light);
        // Hinge is the back upper edge, in centered item-model coordinates.
        float hingeY = 8.05F / 16.0F - 0.5F;
        float hingeZ = 12.35F / 16.0F - 0.5F;
        pose.pushPose();
        pose.translate(0.0F, hingeY, hingeZ);
        pose.mulPose(Axis.XP.rotationDegrees(112.0F * open));
        pose.translate(0.0F, -hingeY, -hingeZ);
        draw(stack, model(kit + "_lid"), pose, buffer, light);
        pose.popPose();
    }

    private static void draw(ItemStack stack, ResourceLocation model, PoseStack pose,
                             MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        // ItemRenderer mutates its own pushed pose; no cached model survives a resource reload.
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }
}
