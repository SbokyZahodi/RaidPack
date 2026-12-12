package com.raidpack.client.vegetation;

import com.raidpack.ExampleMod;
import com.raidpack.compat.framedblocks.FramedGrassCompat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** Distant plants have actual curved leaves too; nearby plants are drawn by the wind mesh. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GrassPlantModels {
    private static final ResourceLocation MATERIAL = new ResourceLocation(ExampleMod.MODID, "block/vegetation/blade_material");
    private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
    private static final ModelProperty<Float> GROUND_OFFSET = new ModelProperty<>();
    private static final ChunkRenderTypeSet LAYER = ChunkRenderTypeSet.of(RenderType.cutoutMipped());
    private static final boolean FRAMED_BLOCKS = ModList.get().isLoaded("framedblocks");

    private GrassPlantModels() { }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) { event.register(MATERIAL); }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        BakedModel material = event.getModels().get(MATERIAL);
        if (material == null) return;
        TextureAtlasSprite sprite = material.getParticleIcon();
        var ground = event.getModels().get(BlockModelShaper.stateToModelLocation(Blocks.GRASS_BLOCK.defaultBlockState()));
        if (ground != null) {
            var top = ground.getQuads(Blocks.GRASS_BLOCK.defaultBlockState(), Direction.UP, RandomSource.create(42));
            if (!top.isEmpty()) GrassPalette.capture(top.get(0));
        }
        for (var block : List.of(Blocks.GRASS, Blocks.TALL_GRASS, Blocks.FERN, Blocks.LARGE_FERN)) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                int half = (state.is(Blocks.GRASS) || state.is(Blocks.FERN)) ? -1
                        : state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? 0 : 1;
                var id = BlockModelShaper.stateToModelLocation(state);
                BakedModel original = event.getModels().get(id);
                if (original != null) event.getModels().put(id, new PlantModel(original, build(sprite, half)));
            }
        }
        if (FRAMED_BLOCKS) {
            List<Block> slopedPlants = List.of(
                    Blocks.DEAD_BUSH,
                    Blocks.DANDELION, Blocks.POPPY, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER
            );
            for (Block block : slopedPlants) {
                for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                    var id = BlockModelShaper.stateToModelLocation(state);
                    BakedModel original = event.getModels().get(id);
                    if (original != null) event.getModels().put(id, new SlopedPlantModel(original));
                }
            }
        }
        NaturalGrassRenderer.invalidate();
    }

    private static List<List<BakedQuad>> build(TextureAtlasSprite sprite, int half) {
        int albedo = GrassPalette.albedo();
        int tint = GrassPalette.tintIndex();
        List<List<BakedQuad>> variants = new ArrayList<>();
        for (int variant = 0; variant < 6; variant++) {
            List<BakedQuad> quads = new ArrayList<>();
            long seed = GrassGeometry.seed(variant, 0, 31);
            int[] data = new int[32];
            int[] index = {0};
            GrassGeometry.Sink sink = (x, y, z, t, height, nx, ny, nz, shade, dry) -> {
                // Split tall leaves at the block boundary with the same arrangement and UV-free material.
                float py = half == 1 ? y - 1 : y;
                int offset = index[0] * 8;
                data[offset] = Float.floatToRawIntBits(x);
                data[offset + 1] = Float.floatToRawIntBits(py);
                data[offset + 2] = Float.floatToRawIntBits(z);
                int r = Math.min(255, (int) ((albedo >> 16 & 255) * shade * (1 + dry * 0.04f)));
                int g = Math.min(255, (int) ((albedo >> 8 & 255) * shade * (1 - dry * 0.02f)));
                int b = Math.min(255, (int) ((albedo & 255) * shade * (1 - dry * 0.08f)));
                data[offset + 3] = 0xff000000 | b << 16 | g << 8 | r;
                data[offset + 4] = Float.floatToRawIntBits(sprite.getU(8));
                data[offset + 5] = Float.floatToRawIntBits(sprite.getV(8));
                data[offset + 6] = 0;
                data[offset + 7] = ((byte) (nx * 127) & 255) | ((byte) (ny * 127) & 255) << 8 | ((byte) (nz * 127) & 255) << 16;
                if (++index[0] == 4) {
                    quads.add(new BakedQuad(data.clone(), tint, Direction.UP, sprite, false));
                    int[] back = new int[32];
                    for (int vertex = 0; vertex < 4; vertex++) {
                        System.arraycopy(data, (3 - vertex) * 8, back, vertex * 8, 8);
                    }
                    quads.add(new BakedQuad(back, tint, Direction.DOWN, sprite, false));
                    index[0] = 0;
                }
            };
            for (int blade = 0; blade < 24; blade++) {
                long leafSeed = seed + blade * 104729L;
                GrassGeometry.bladeClipped(sink, leafSeed, GrassGeometry.random(leafSeed, 7), -0.012f,
                        GrassGeometry.random(leafSeed, 8), GrassGeometry.height(leafSeed, half < 0 ? 1 : 2), 2,
                        half == 1 ? 1 : -Float.MAX_VALUE, half == 0 ? 1 : Float.MAX_VALUE);
            }
            variants.add(List.copyOf(quads));
        }
        return List.copyOf(variants);
    }

    /** Shift every vertex Y of baked quads by dy so plants rest flush on sloped FramedBlocks. */
    static List<BakedQuad> shiftQuadsY(List<BakedQuad> source, float dy) {
        if (source.isEmpty() || dy >= -1e-4f) return source;
        List<BakedQuad> shifted = new ArrayList<>(source.size());
        for (BakedQuad quad : source) {
            int[] v = GrassGeometry.shiftQuadVerticesY(quad.getVertices(), dy);
            shifted.add(new BakedQuad(v, quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade()));
        }
        return shifted;
    }

    private static final class PlantModel extends BakedModelWrapper<BakedModel> {
        private final List<List<BakedQuad>> variants;
        private PlantModel(BakedModel original, List<List<BakedQuad>> variants) { super(original); this.variants = variants; }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            ModelData.Builder builder = originalModel.getModelData(level, pos, state, data).derive()
                    .with(HIDDEN, NaturalGrassRenderer.covers(pos) || NaturalGrassRenderer.hidesPlant(pos, state));
            if (FRAMED_BLOCKS) {
                float dy = FramedGrassCompat.plantGroundOffset(level, pos, state);
                if (dy < -1e-4f) builder.with(GROUND_OFFSET, dy);
            }
            return builder.build();
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return side == null ? variants.get(random.nextInt(variants.size())) : List.of();
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
            if (Boolean.TRUE.equals(data.get(HIDDEN)) || (type != null && type != RenderType.cutoutMipped())) return List.of();
            if (side != null) return List.of();
            // Tall halves share a single variant; Y-dependent block seeds cannot move their stems apart.
            List<BakedQuad> quads = variants.get(state != null && (state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN))
                    ? 0 : random.nextInt(variants.size()));
            Float dy = data.get(GROUND_OFFSET);
            return dy != null && dy < -1e-4f ? shiftQuadsY(quads, dy) : quads;
        }

        @Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) { return LAYER; }
        @Override public boolean useAmbientOcclusion() { return false; }
        @Override public boolean useAmbientOcclusion(BlockState state, RenderType type) { return false; }
    }

    /** Lowers fern, large_fern, dead_bush and wildflowers onto the exact height of a FramedBlock slope beneath them. */
    private static final class SlopedPlantModel extends BakedModelWrapper<BakedModel> {
        private SlopedPlantModel(BakedModel original) { super(original); }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            ModelData base = originalModel.getModelData(level, pos, state, data);
            float dy = FramedGrassCompat.plantGroundOffset(level, pos, state);
            return dy < -1e-4f ? base.derive().with(GROUND_OFFSET, dy).build() : base;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
            List<BakedQuad> quads = originalModel.getQuads(state, side, random, data, type);
            Float dy = data.get(GROUND_OFFSET);
            return dy != null && dy < -1e-4f ? shiftQuadsY(quads, dy) : quads;
        }
    }
}
