package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactContent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Baked 3D artefact meshes for the world and flat icons for the GUI.
 *
 * <p>The item model of every artefact stays the flat icon
 * ({@code minecraft:item/generated} to {@code examplemod:item/artefact/<id>}),
 * so the inventory, creative tab, trader and PDA show the correct artwork.
 * The {@code forge:obj} mesh from {@code models/item/artefacts/<id>.json} is
 * baked as an additional model and swapped in for every display context except
 * {@link ItemDisplayContext#GUI}: a dropped artefact, an item frame and the
 * item in hand use the original 3D geometry.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ArtefactModels {
    private ArtefactModels() {
    }

    private static ResourceLocation mesh(String id) {
        return new ResourceLocation(ExampleMod.MODID, "item/artefacts/" + id);
    }

    private static ModelResourceLocation icon(String id) {
        return new ModelResourceLocation(ExampleMod.MODID, "artefact_" + id, "inventory");
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            event.register(mesh(entry.definition().id()));
        }
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            String id = entry.definition().id();
            BakedModel icon = event.getModels().get(icon(id));
            BakedModel mesh = event.getModels().get(mesh(id));
            if (icon == null || mesh == null) {
                ExampleMod.LOGGER.warn("Project Y: artefact model not baked: {} (icon={}, mesh={})",
                        id, icon != null, mesh != null);
                continue;
            }
            event.getModels().put(icon(id), new ContextModel(mesh, icon));
        }
    }

    /** Same context switch as {@code FoodModels}: the GUI keeps the flat icon. */
    private static final class ContextModel extends BakedModelWrapper<BakedModel> {
        private final BakedModel icon;

        private ContextModel(BakedModel mesh, BakedModel icon) {
            super(mesh);
            this.icon = icon;
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean left) {
            BakedModel selected = context == ItemDisplayContext.GUI ? icon : originalModel;
            return selected.applyTransform(context, pose, left);
        }

        @Override
        public boolean isGui3d() {
            return icon.isGui3d();
        }

        @Override
        public boolean usesBlockLight() {
            return icon.usesBlockLight();
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return icon.getParticleIcon();
        }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) {
            return icon.getParticleIcon(data);
        }

        @Override
        public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
            return List.of(this);
        }
    }
}
