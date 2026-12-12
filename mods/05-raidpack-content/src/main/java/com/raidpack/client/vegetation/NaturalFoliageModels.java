package com.raidpack.client.vegetation;

import com.raidpack.ExampleMod;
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
import net.minecraft.world.level.block.Block;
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
    private static final ResourceLocation[] SPRUCE_MATERIALS = {
            material("spruce_spray"), material("spruce_spray_2"), material("spruce_spray_3")
    };
    private static final ResourceLocation[] LEAF_MATERIALS = {
            material("leaf_spray"), material("leaf_spray_2"), material("leaf_spray_3")
    };
    private static final ModelProperty<Integer> EXPOSED = new ModelProperty<>();
    private static final ChunkRenderTypeSet LAYER = ChunkRenderTypeSet.of(RenderType.cutoutMipped());
    private static final int UP_BIT = 1 << Direction.UP.get3DDataValue();

    private NaturalFoliageModels() { }

    private static ResourceLocation material(String name) {
        return new ResourceLocation(ExampleMod.MODID, "block/vegetation/" + name + "_material");
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional event) {
        for (ResourceLocation id : SPRUCE_MATERIALS) event.register(id);
        for (ResourceLocation id : LEAF_MATERIALS) event.register(id);
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        TextureAtlasSprite[] spruceSprites = resolveSprites(event, SPRUCE_MATERIALS);
        TextureAtlasSprite[] leafSprites = resolveSprites(event, LEAF_MATERIALS);
        if (spruceSprites == null || leafSprites == null) return;

        for (Block block : List.of(Blocks.OAK_LEAVES, Blocks.SPRUCE_LEAVES, Blocks.BIRCH_LEAVES,
                Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.MANGROVE_LEAVES,
                Blocks.CHERRY_LEAVES, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES)) {
            boolean conifer = block == Blocks.SPRUCE_LEAVES;
            boolean colored = block == Blocks.CHERRY_LEAVES || block == Blocks.AZALEA_LEAVES
                    || block == Blocks.FLOWERING_AZALEA_LEAVES;
            BakedModel first = event.getModels().get(BlockModelShaper.stateToModelLocation(block.defaultBlockState()));
            if (first == null) continue;

            TextureAtlasSprite[] sprites;
            if (conifer) {
                sprites = spruceSprites;
            } else if (colored) {
                TextureAtlasSprite s = first.getParticleIcon();
                sprites = new TextureAtlasSprite[]{s, s, s};
            } else {
                sprites = leafSprites;
            }
            float[] speciesMul = speciesColorMultiplier(block);
            List<List<List<BakedQuad>>> geometry = bakeMasks(sprites, conifer, conifer || colored ? -1 : 0, speciesMul);
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                var id = BlockModelShaper.stateToModelLocation(state);
                BakedModel original = event.getModels().get(id);
                if (original != null) event.getModels().put(id, new FoliageModel(original, sprites[0], geometry));
            }
        }
    }

    private static TextureAtlasSprite[] resolveSprites(ModelEvent.ModifyBakingResult event, ResourceLocation[] ids) {
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[ids.length];
        for (int i = 0; i < ids.length; i++) {
            BakedModel model = event.getModels().get(ids[i]);
            if (model == null) return null;
            sprites[i] = model.getParticleIcon();
        }
        return sprites;
    }

    /** Gently tones down bright vanilla broadleaf tints so tall birch/oak crowns fit overcast forests. */
    private static float[] speciesColorMultiplier(Block block) {
        if (block == Blocks.BIRCH_LEAVES) return new float[]{0.84f, 0.89f, 0.80f};
        if (block == Blocks.OAK_LEAVES || block == Blocks.JUNGLE_LEAVES || block == Blocks.ACACIA_LEAVES) {
            return new float[]{0.92f, 0.95f, 0.89f};
        }
        return new float[]{1.0f, 1.0f, 1.0f};
    }

    private static List<List<List<BakedQuad>>> bakeMasks(TextureAtlasSprite[] sprites, boolean conifer,
                                                         int tint, float[] speciesMul) {
        List<List<List<BakedQuad>>> variants = new ArrayList<>(FoliageGeometry.VARIANTS);
        for (int variant = 0; variant < FoliageGeometry.VARIANTS; variant++) {
            List<List<BakedQuad>> openFaces = bakeFaces(sprites, variant, conifer, false, tint, speciesMul);
            List<List<BakedQuad>> shadedFaces = bakeFaces(sprites, variant, conifer, true, tint, speciesMul);
            List<BakedQuad> openCore = bakeCore(sprites, variant, conifer, false, tint, speciesMul);
            List<BakedQuad> shadedCore = bakeCore(sprites, variant, conifer, true, tint, speciesMul);

            // Pre-bake all 64 exposure masks so chunk building does zero per-block allocations.
            List<List<BakedQuad>> masks = new ArrayList<>(64);
            for (int mask = 0; mask < 64; mask++) {
                if (mask == 0) {
                    masks.add(List.of());
                    continue;
                }
                boolean topOccluded = (mask & UP_BIT) == 0;
                List<List<BakedQuad>> faces = topOccluded ? shadedFaces : openFaces;
                List<BakedQuad> core = topOccluded ? shadedCore : openCore;
                List<BakedQuad> quads = new ArrayList<>(core.size() + 18);
                quads.addAll(core);
                for (int face = 0; face < 6; face++) {
                    if ((mask & (1 << face)) != 0) quads.addAll(faces.get(face));
                }
                masks.add(List.copyOf(quads));
            }
            variants.add(List.copyOf(masks));
        }
        return List.copyOf(variants);
    }

    private static List<List<BakedQuad>> bakeFaces(TextureAtlasSprite[] sprites, int variant, boolean conifer,
                                                   boolean topOccluded, int tint, float[] speciesMul) {
        List<List<BakedQuad>> faces = new ArrayList<>(6);
        for (Direction direction : Direction.values()) {
            List<BakedQuad> quads = new ArrayList<>(FoliageGeometry.QUADS_PER_FACE);
            QuadCollector collector = new QuadCollector(quads, sprites, tint, speciesMul);
            FoliageGeometry.face(collector, direction.get3DDataValue(), variant, conifer, topOccluded);
            faces.add(List.copyOf(quads));
        }
        return faces;
    }

    private static List<BakedQuad> bakeCore(TextureAtlasSprite[] sprites, int variant, boolean conifer,
                                            boolean topOccluded, int tint, float[] speciesMul) {
        List<BakedQuad> quads = new ArrayList<>(FoliageGeometry.CORE_QUADS);
        QuadCollector collector = new QuadCollector(quads, sprites, tint, speciesMul);
        FoliageGeometry.core(collector, variant, conifer, topOccluded);
        return List.copyOf(quads);
    }

    private static final class QuadCollector implements FoliageGeometry.Sink {
        private final List<BakedQuad> out;
        private final TextureAtlasSprite[] sprites;
        private final int tint;
        private final float[] speciesMul;
        private final int[] data = new int[32];
        private int vertex;

        QuadCollector(List<BakedQuad> out, TextureAtlasSprite[] sprites, int tint, float[] speciesMul) {
            this.out = out;
            this.sprites = sprites;
            this.tint = tint;
            this.speciesMul = speciesMul;
        }

        @Override
        public void vertex(float x, float y, float z, float u, float v,
                           float nx, float ny, float nz,
                           float r, float g, float b, int sprayIndex) {
            TextureAtlasSprite sprite = sprites[Math.floorMod(sprayIndex, sprites.length)];
            int offset = vertex * 8;
            data[offset] = Float.floatToRawIntBits(x);
            data[offset + 1] = Float.floatToRawIntBits(y);
            data[offset + 2] = Float.floatToRawIntBits(z);
            int cr = clampByte(r * speciesMul[0]);
            int cg = clampByte(g * speciesMul[1]);
            int cb = clampByte(b * speciesMul[2]);
            // DefaultVertexFormat.BLOCK packs vertex color as ABGR (little-endian RGBA).
            data[offset + 3] = 0xff000000 | (cb << 16) | (cg << 8) | cr;
            data[offset + 4] = Float.floatToRawIntBits(sprite.getU(u * 16.0));
            data[offset + 5] = Float.floatToRawIntBits(sprite.getV(v * 16.0));
            data[offset + 6] = 0;
            data[offset + 7] = ((byte) (nx * 127) & 255)
                    | (((byte) (ny * 127) & 255) << 8)
                    | (((byte) (nz * 127) & 255) << 16);
            if (++vertex == 4) {
                // Disable harsh per-card cubic face shade; smooth canopy depth shading is baked in vertex RGB.
                out.add(new BakedQuad(data.clone(), tint, Direction.getNearest(nx, ny, nz), sprite, false));
                vertex = 0;
            }
        }

        private static int clampByte(float v) {
            int n = Math.round(v * 255f);
            return n < 0 ? 0 : (n > 255 ? 255 : n);
        }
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

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return getQuads(state, side, random, ModelData.EMPTY, null);
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                        ModelData data, RenderType type) {
            if (side != null || (type != null && type != RenderType.cutoutMipped())) return List.of();
            Integer exposed = data.get(EXPOSED);
            return variants.get(random.nextInt(variants.size())).get(exposed == null ? 63 : exposed);
        }

        @Override
        public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
            return LAYER;
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return sprite;
        }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) {
            return sprite;
        }
    }
}
