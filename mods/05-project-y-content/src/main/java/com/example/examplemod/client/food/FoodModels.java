package com.example.examplemod.client.food;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.food.FoodPresentation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.particle.BreakingItemParticle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import com.mojang.logging.LogUtils;

import java.util.List;

/** Real held/drop meshes, retaining the resource pack's original inventory icons. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FoodModels {
    private FoodModels() { }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (!net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) return;
            try {
                Class.forName("com.example.examplemod.content.food.compat.FoodPlayerAnimator")
                        .getMethod("register").invoke(null);
            } catch (ReflectiveOperationException exception) {
                LogUtils.getLogger().warn("Project Y: unable to register food body poses", exception);
            }
        });
    }

    @SubscribeEvent
    public static void particles(RegisterParticleProvidersEvent event) {
        ParticleProvider<ItemParticleOption> vanilla = new BreakingItemParticle.Provider();
        event.registerSpecial(ParticleTypes.ITEM, (type, level, x, y, z, dx, dy, dz) -> {
            if (FoodPresentation.of(type.getItem()) != null) return null;
            return vanilla.createParticle(type, level, x, y, z, dx, dy, dz);
        });
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        for (FoodPresentation food : FoodPresentation.values()) {
            event.register(food.model(""));
            if (food.hasLid()) {
                event.register(food.model("_open"));
                event.register(food.model("_lid"));
                if (food.usesBites()) {
                    // A torn carton is eaten after opening, so its opened meshes carry bites.
                    event.register(food.model("_open_bite1"));
                    event.register(food.model("_open_bite2"));
                }
            } else if (food.usesBites()) {
                event.register(food.model("_bite1"));
                event.register(food.model("_bite2"));
            }
            if (food.usesSpoon()) {
                event.register(food.model("_spoon"));
                event.register(food.model("_spoon_full"));
            }
            if (food == FoodPresentation.IRP) event.register(food.model("_galette"));
        }
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        for (FoodPresentation food : FoodPresentation.values()) {
            ModelResourceLocation item = new ModelResourceLocation(food.itemId.getNamespace(),
                    food.itemId.getPath(), "inventory");
            BakedModel icon = event.getModels().get(item);
            BakedModel mesh = event.getModels().get(food.model(""));
            if (icon != null && mesh != null) event.getModels().put(item, new ContextModel(mesh, icon));
        }
    }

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
        public boolean isGui3d() { return icon.isGui3d(); }

        @Override
        public boolean usesBlockLight() { return icon.usesBlockLight(); }

        @Override
        public TextureAtlasSprite getParticleIcon() { return icon.getParticleIcon(); }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) { return icon.getParticleIcon(data); }

        @Override
        public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) { return List.of(this); }
    }
}
