package com.raidpack.medical.client;

import com.raidpack.ExampleMod;
import com.raidpack.medical.MedCocktailUseSequence;
import com.raidpack.medical.MedicalContent;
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

/**
 * Injector visuals: existing syringe materials for the med cocktail plus the
 * separate Адреналин and Морфин injector models, all with an independently
 * moving plunger and dose. The application choreography is shared; only the
 * drawn model set differs, selected by the item being rendered.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MedCocktailVisual {
    private static final ResourceLocation COCKTAIL_BODY = model("med_cocktail", "body");
    private static final ResourceLocation COCKTAIL_PLUNGER = model("med_cocktail", "plunger");
    private static final ResourceLocation COCKTAIL_DOSE = model("med_cocktail", "dose");
    private static final ResourceLocation ADRENALINE_BODY = model("adrenaline", "body");
    private static final ResourceLocation ADRENALINE_PLUNGER = model("adrenaline", "plunger");
    private static final ResourceLocation ADRENALINE_DOSE = model("adrenaline", "dose");
    private static final ResourceLocation MORPHINE_BODY = model("morphine", "body");
    private static final ResourceLocation MORPHINE_PLUNGER = model("morphine", "plunger");
    private static final ResourceLocation MORPHINE_DOSE = model("morphine", "dose");

    private MedCocktailVisual() {
    }

    private static ResourceLocation model(String prefix, String part) {
        return new ResourceLocation(ExampleMod.MODID, "item/medical/" + prefix + "_" + part);
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        event.register(COCKTAIL_BODY);
        event.register(COCKTAIL_PLUNGER);
        event.register(COCKTAIL_DOSE);
        event.register(ADRENALINE_BODY);
        event.register(ADRENALINE_PLUNGER);
        event.register(ADRENALINE_DOSE);
        event.register(MORPHINE_BODY);
        event.register(MORPHINE_PLUNGER);
        event.register(MORPHINE_DOSE);
    }

    static void render(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light, float dose) {
        boolean morphine = stack.getItem() == MedicalContent.MORPHINE.get();
        boolean adrenaline = !morphine && stack.getItem() == MedicalContent.ADRENALINE.get();
        ResourceLocation body = morphine ? MORPHINE_BODY : adrenaline ? ADRENALINE_BODY : COCKTAIL_BODY;
        ResourceLocation plunger = morphine ? MORPHINE_PLUNGER : adrenaline ? ADRENALINE_PLUNGER : COCKTAIL_PLUNGER;
        ResourceLocation doseModel = morphine ? MORPHINE_DOSE : adrenaline ? ADRENALINE_DOSE : COCKTAIL_DOSE;
        draw(stack, body, pose, buffer, light);
        pose.pushPose();
        pose.translate(-MedCocktailUseSequence.PLUNGER_TRAVEL * dose, 0, 0);
        draw(stack, plunger, pose, buffer, light);
        pose.popPose();
        if (dose < .999F) {
            pose.pushPose();
            float front = 5.7F / 16.0F - .5F;
            pose.translate(front, 0, 0);
            pose.scale(1.0F - dose, 1, 1);
            pose.translate(-front, 0, 0);
            draw(stack, doseModel, pose, buffer, light);
            pose.popPose();
        }
    }

    private static void draw(ItemStack stack, ResourceLocation model, PoseStack pose,
                             MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }
}
