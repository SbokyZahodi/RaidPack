package com.raidpack.medical.client;

import com.raidpack.ExampleMod;
import com.raidpack.medical.MedicalContent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;

/** Separate loose tablet/capsule model shared by first-person and player-model rendering. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class TabletVisual {
    private static final ResourceLocation DEFAULT_MODEL = pillModel("medkit");
    private static final Map<String, ResourceLocation> MODELS = Map.of(
            "medkit", DEFAULT_MODEL,
            "caffeine_tablets", pillModel("caffeine_tablets"),
            "antirad_tablets", pillModel("antirad_tablets"),
            "bio_sorbent_tablets", pillModel("bio_sorbent_tablets"),
            "psi_blocker_tablets", pillModel("psi_blocker_tablets"),
            "enterosorbent_tablets", pillModel("enterosorbent_tablets"));
    private static ItemStack fallbackStack;

    private TabletVisual() {
    }

    private static ResourceLocation pillModel(String id) {
        return new ResourceLocation(ExampleMod.MODID, "item/medical/" + id + "_pill");
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        MODELS.values().forEach(event::register);
    }

    static void render(PoseStack pose, MultiBufferSource buffer, int light) {
        renderModel(DEFAULT_MODEL, fallback(), pose, buffer, light);
    }

    static void render(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light) {
        ResourceLocation modelId = DEFAULT_MODEL;
        ItemStack renderStack = stack;
        if (stack != null && !stack.isEmpty()) {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null && ExampleMod.MODID.equals(key.getNamespace())) {
                modelId = MODELS.getOrDefault(key.getPath(), DEFAULT_MODEL);
            }
        } else {
            renderStack = fallback();
        }
        renderModel(modelId, renderStack, pose, buffer, light);
    }

    private static ItemStack fallback() {
        if (fallbackStack == null) {
            fallbackStack = new ItemStack(MedicalContent.MEDKIT.get());
        }
        return fallbackStack;
    }

    private static void renderModel(ResourceLocation modelId, ItemStack stack, PoseStack pose,
                                    MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        BakedModel model = minecraft.getModelManager().getModel(modelId);
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, model);
    }
}
