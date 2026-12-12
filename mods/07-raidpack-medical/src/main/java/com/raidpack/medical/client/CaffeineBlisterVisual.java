package com.raidpack.medical.client;

import com.raidpack.ExampleMod;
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
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The pressed cell collapses against the foil and stays empty until the pack is put away. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CaffeineBlisterVisual {
    private record Variant(ResourceLocation body, ResourceLocation cell,
                           ResourceLocation leftBody, ResourceLocation leftCell) { }

    private static final Variant DEFAULT = variant("caffeine");
    private static final Map<String, Variant> VARIANTS = new HashMap<>();

    static {
        for (String id : List.of("antirad_tablets", "bio_sorbent_tablets", "psi_blocker_tablets", "enterosorbent_tablets")) {
            VARIANTS.put(id, variant(id));
        }
    }

    private CaffeineBlisterVisual() {
    }

    private static Variant variant(String prefix) {
        return new Variant(
                model(prefix + "_blister_body"),
                model(prefix + "_blister_cell"),
                model(prefix + "_blister_body_left"),
                model(prefix + "_blister_cell_left"));
    }

    private static ResourceLocation model(String name) {
        return new ResourceLocation(ExampleMod.MODID, "item/medical/" + name);
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        registerVariant(event, DEFAULT);
        for (Variant v : VARIANTS.values()) {
            registerVariant(event, v);
        }
    }

    private static void registerVariant(ModelEvent.RegisterAdditional event, Variant v) {
        event.register(v.body());
        event.register(v.cell());
        event.register(v.leftBody());
        event.register(v.leftCell());
    }

    static void render(ItemStack stack, PoseStack pose, MultiBufferSource buffer, int light,
                       float collapse, boolean leftHanded) {
        Variant v = resolve(stack);
        draw(stack, leftHanded ? v.leftBody() : v.body(), pose, buffer, light);
        pose.pushPose();
        // Flatten only the selected dome around the foil's upper surface.
        float foilY = 7.6F / 16.0F - .5F;
        pose.translate(0, foilY, 0);
        pose.scale(1, 1.0F - collapse * .94F, 1);
        pose.translate(0, -foilY, 0);
        draw(stack, leftHanded ? v.leftCell() : v.cell(), pose, buffer, light);
        pose.popPose();
    }

    private static Variant resolve(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null && ExampleMod.MODID.equals(key.getNamespace())) {
                Variant v = VARIANTS.get(key.getPath());
                if (v != null) {
                    return v;
                }
            }
        }
        return DEFAULT;
    }

    private static void draw(ItemStack stack, ResourceLocation model, PoseStack pose,
                             MultiBufferSource buffer, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffer,
                light, OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }
}
