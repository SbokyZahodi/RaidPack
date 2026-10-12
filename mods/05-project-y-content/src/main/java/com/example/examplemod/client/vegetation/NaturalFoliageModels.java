package com.example.examplemod.client.vegetation;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** Standard chunk geometry: Oculus animates and shadows the same canopy mesh. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NaturalFoliageModels {
    private static final ResourceLocation SPRUCE = material("spruce_spray");
    private static final ResourceLocation LEAF = material("leaf_spray");
    private static final ModelProperty<Integer> EXPOSED = new ModelProperty<>();
    private static final ChunkRenderTypeSet LAYER = ChunkRenderTypeSet.of(RenderType.cutoutMipped());

    private NaturalFoliageModels() { }
    private static ResourceLocation material(String name) {
        return new ResourceLocation(ExampleMod.MODID, "block/vegetation/" + name + "_material");
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        event.register(SPRUCE);
        event.register(LEAF);
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        BakedModel spruce = event.getModels().get(SPRUCE), leaf = event.getModels().get(LEAF);
        if (spruce == null || leaf == null) return;
        for (var block : List.of(Blocks.OAK_LEAVES, Blocks.SPRUCE_LEAVES, Blocks.BIRCH_LEAVES,
                Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.MANGROVE_LEAVES,
                Blocks.CHERRY_LEAVES, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES)) {
            boolean conifer = block == Blocks.SPRUCE_LEAVES;
            boolean colored = block == Blocks.CHERRY_LEAVES || block == Blocks.AZALEA_LEAVES
                    || block == Blocks.FLOWERING_AZALEA_LEAVES;
            // Cherry/azalea retain their resource-pack flowers and natural colors.
            BakedModel first = event.getModels().get(BlockModelShaper.stateToModelLocation(block.defaultBlockState()));
            if (first == null) continue;
            TextureAtlasSprite sprite = conifer ? spruce.getParticleIcon()
                    : colored ? first.getParticleIcon() : leaf.getParticleIcon();
            List<List<List<BakedQuad>>> geometry = bakeMasks(sprite, conifer, conifer || colored ? -1 : 0);
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                var id = BlockModelShaper.stateToModelLocation(state);
                BakedModel original = event.getModels().get(id);
                if (original != null) event.getModels().put(id, new FoliageModel(original, sprite, geometry));
            }
        }
    }

    private static List<List<List<BakedQuad>>> bakeMasks(TextureAtlasSprite sprite, boolean conifer, int tint) {
        List<List<List<BakedQuad>>> variants = new ArrayList<>();
        for (int variant = 0; variant < FoliageGeometry.VARIANTS; variant++) {
            List<List<BakedQuad>> faces = new ArrayList<>();
            for (Direction direction : Direction.values()) {
                List<BakedQuad> quads = new ArrayList<>();
                int[] data = new int[32];
                int[] vertex = {0};
                FoliageGeometry.face((x,y,z,u,v,nx,ny,nz,shade) -> {
                    int offset = vertex[0] * 8;
                    data[offset] = Float.floatToRawIntBits(x);
                    data[offset+1] = Float.floatToRawIntBits(y);
                    data[offset+2] = Float.floatToRawIntBits(z);
                    int color = Math.round(shade * 255);
                    data[offset+3] = 0xff000000 | color << 16 | color << 8 | color;
                    data[offset+4] = Float.floatToRawIntBits(sprite.getU(u * 16));
                    data[offset+5] = Float.floatToRawIntBits(sprite.getV(v * 16));
                    data[offset+6] = 0;
                    data[offset+7] = ((byte)(nx*127)&255) | ((byte)(ny*127)&255)<<8 | ((byte)(nz*127)&255)<<16;
                    if (++vertex[0] == 4) {
                        quads.add(new BakedQuad(data.clone(), tint, Direction.getNearest(nx,ny,nz), sprite, true));
                        vertex[0] = 0;
                    }
                }, direction.get3DDataValue(), variant, conifer);
                faces.add(List.copyOf(quads));
            }
            // No list assembly or geometry generation on chunk-builder hot paths.
            List<List<BakedQuad>> masks = new ArrayList<>();
            for (int mask = 0; mask < 64; mask++) {
                List<BakedQuad> quads = new ArrayList<>();
                for (int face = 0; face < 6; face++) if ((mask & (1<<face)) != 0) quads.addAll(faces.get(face));
                masks.add(List.copyOf(quads));
            }
            variants.add(List.copyOf(masks));
        }
        return List.copyOf(variants);
    }

    private static final class FoliageModel extends BakedModelWrapper<BakedModel> {
        private final TextureAtlasSprite sprite;
        private final List<List<List<BakedQuad>>> variants;
        FoliageModel(BakedModel original, TextureAtlasSprite sprite, List<List<List<BakedQuad>>> variants) {
            super(original);
            this.sprite = sprite;
            this.variants = variants;
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            int exposed = 0;
            for (Direction direction : Direction.values()) {
                BlockPos neighborPos = pos.relative(direction);
                BlockState neighbor = level.getBlockState(neighborPos);
                if (!neighbor.is(BlockTags.LEAVES) && !neighbor.isSolidRender(level, neighborPos)) {
                    exposed |= 1 << direction.get3DDataValue();
                }
            }
            return originalModel.getModelData(level, pos, state, data).derive().with(EXPOSED, exposed).build();
        }

        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return getQuads(state, side, random, ModelData.EMPTY, null);
        }

        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                                 ModelData data, RenderType type) {
            if (side != null || (type != null && type != RenderType.cutoutMipped())) return List.of();
            Integer exposed = data.get(EXPOSED);
            return variants.get(random.nextInt(variants.size())).get(exposed == null ? 63 : exposed);
        }

        @Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) { return LAYER; }
        @Override public TextureAtlasSprite getParticleIcon() { return sprite; }
        @Override public TextureAtlasSprite getParticleIcon(ModelData data) { return sprite; }
    }
}
