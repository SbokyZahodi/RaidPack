package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.vegetation.GrassGeometry;
import com.raidpack.compat.zcraft.ZcraftCeilingMount;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lifts ZCraft ceiling fixture baked models vertically when placed directly beneath a raised
 * ceiling (such as top slabs in the hideout), matching {@link ZcraftCeilingMount}.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ZcraftCeilingModels {
    private static final ModelProperty<Float> CEILING_LIFT = new ModelProperty<>();

    private ZcraftCeilingModels() {
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        if (!ModList.get().isLoaded("zcraft_decorations")) {
            return;
        }
        for (String path : ZcraftCeilingMount.CEILING_BLOCK_PATHS) {
            Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("zcraft_decorations", path));
            if (block == null || block == Blocks.AIR) {
                continue;
            }
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                var id = BlockModelShaper.stateToModelLocation(state);
                BakedModel original = event.getModels().get(id);
                if (original != null && !(original instanceof CeilingMountedModel)) {
                    event.getModels().put(id, new CeilingMountedModel(original));
                }
            }
        }
    }

    static List<BakedQuad> shiftQuadsY(List<BakedQuad> source, float dy) {
        if (source.isEmpty() || Math.abs(dy) <= 1.0e-4f) {
            return source;
        }
        List<BakedQuad> shifted = new ArrayList<>(source.size());
        for (BakedQuad quad : source) {
            int[] vertices = GrassGeometry.shiftQuadVerticesY(quad.getVertices(), dy);
            shifted.add(new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(),
                    quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion()));
        }
        return List.copyOf(shifted);
    }

    private static final class CeilingMountedModel extends BakedModelWrapper<BakedModel> {
        private record CacheKey(Direction side, RenderType renderType, int liftBits) { }
        private final Map<CacheKey, List<BakedQuad>> shiftedCache = new ConcurrentHashMap<>();

        private CeilingMountedModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            ModelData base = originalModel.getModelData(level, pos, state, data);
            float lift = ZcraftCeilingMount.ceilingLift(level, pos);
            return lift > 1.0e-4f ? base.derive().with(CEILING_LIFT, lift).build() : base;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                        ModelData data, RenderType type) {
            List<BakedQuad> quads = originalModel.getQuads(state, side, random, data, type);
            Float lift = data.get(CEILING_LIFT);
            if (lift == null || lift <= 1.0e-4f || quads.isEmpty()) {
                return quads;
            }
            CacheKey key = new CacheKey(side, type, Float.floatToRawIntBits(lift));
            List<BakedQuad> cached = shiftedCache.get(key);
            if (cached != null) {
                return cached;
            }
            if (shiftedCache.size() >= 64) {
                shiftedCache.clear();
            }
            List<BakedQuad> shifted = shiftQuadsY(quads, lift);
            shiftedCache.put(key, shifted);
            return shifted;
        }
    }
}
