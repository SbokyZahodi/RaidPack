package com.raidpack.client.vegetation;

import com.raidpack.ExampleMod;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Replaces bright pale cut-log end faces with matching side bark strictly for
 * log blocks embedded inside tree canopies (adjacent to leaves), leaving stumps,
 * firewood piles, and building logs untouched.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CanopyLogModels {
    private static final ModelProperty<Boolean> IN_CANOPY = new ModelProperty<>();

    @FunctionalInterface
    public interface LeafOffsetProbe {
        boolean isLeaf(int dx, int dy, int dz);
    }

    private CanopyLogModels() { }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        RandomSource random = RandomSource.create(42L);
        for (Block block : List.of(Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.JUNGLE_LOG,
                Blocks.ACACIA_LOG, Blocks.DARK_OAK_LOG, Blocks.MANGROVE_LOG, Blocks.CHERRY_LOG)) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (!state.hasProperty(RotatedPillarBlock.AXIS)) continue;
                var id = BlockModelShaper.stateToModelLocation(state);
                BakedModel original = event.getModels().get(id);
                if (original == null) continue;

                Direction.Axis axis = state.getValue(RotatedPillarBlock.AXIS);
                TextureAtlasSprite bark = findBarkSprite(original, state, axis, random);
                if (bark == null) continue;

                Map<Direction, List<BakedQuad>> endQuads = new EnumMap<>(Direction.class);
                for (Direction dir : Direction.values()) {
                    if (dir.getAxis() != axis) continue;
                    List<BakedQuad> source = original.getQuads(state, dir, random, ModelData.EMPTY, null);
                    if (!source.isEmpty()) endQuads.put(dir, remapQuads(source, bark));
                }

                List<BakedQuad> general = original.getQuads(state, null, random, ModelData.EMPTY, null);
                List<BakedQuad> remappedGeneral = null;
                if (!general.isEmpty()) {
                    List<BakedQuad> list = new ArrayList<>(general.size());
                    boolean changed = false;
                    for (BakedQuad q : general) {
                        if (q.getDirection().getAxis() == axis) {
                            list.add(remapQuadSprite(q, bark));
                            changed = true;
                        } else {
                            list.add(q);
                        }
                    }
                    if (changed) remappedGeneral = List.copyOf(list);
                }

                if (!endQuads.isEmpty() || remappedGeneral != null) {
                    event.getModels().put(id, new CanopyLogModel(original, axis, endQuads, remappedGeneral));
                }
            }
        }
    }

    private static TextureAtlasSprite findBarkSprite(BakedModel model, BlockState state,
                                                     Direction.Axis axis, RandomSource random) {
        for (Direction dir : Direction.values()) {
            if (dir.getAxis() == axis) continue;
            List<BakedQuad> quads = model.getQuads(state, dir, random, ModelData.EMPTY, null);
            if (!quads.isEmpty()) return quads.get(0).getSprite();
        }
        for (BakedQuad q : model.getQuads(state, null, random, ModelData.EMPTY, null)) {
            if (q.getDirection().getAxis() != axis) return q.getSprite();
        }
        return null;
    }

    private static List<BakedQuad> remapQuads(List<BakedQuad> quads, TextureAtlasSprite targetSprite) {
        List<BakedQuad> out = new ArrayList<>(quads.size());
        for (BakedQuad q : quads) out.add(remapQuadSprite(q, targetSprite));
        return List.copyOf(out);
    }

    private static BakedQuad remapQuadSprite(BakedQuad quad, TextureAtlasSprite targetSprite) {
        TextureAtlasSprite src = quad.getSprite();
        int[] data = quad.getVertices().clone();
        remapQuadUvs(data, src.getU0(), src.getU1(), src.getV0(), src.getV1(),
                targetSprite.getU0(), targetSprite.getU1(), targetSprite.getV0(), targetSprite.getV1());
        return new BakedQuad(data, quad.getTintIndex(), quad.getDirection(), targetSprite, quad.isShade());
    }

    /** Remaps atlas UVs of 4 vertices from one sprite rect to another, preserving orientation. */
    static void remapQuadUvs(int[] data,
                             float srcU0, float srcU1, float srcV0, float srcV1,
                             float dstU0, float dstU1, float dstV0, float dstV1) {
        float srcDu = srcU1 - srcU0;
        float srcDv = srcV1 - srcV0;
        float dstDu = dstU1 - dstU0;
        float dstDv = dstV1 - dstV0;
        for (int v = 0; v < 4; v++) {
            int offset = v * 8;
            float u = Float.intBitsToFloat(data[offset + 4]);
            float w = Float.intBitsToFloat(data[offset + 5]);
            float lu = srcDu == 0f ? 0f : clamp01((u - srcU0) / srcDu);
            float lv = srcDv == 0f ? 0f : clamp01((w - srcV0) / srcDv);
            data[offset + 4] = Float.floatToRawIntBits(dstU0 + lu * dstDu);
            data[offset + 5] = Float.floatToRawIntBits(dstV0 + lv * dstDv);
        }
    }

    /**
     * Returns true when a log block sits directly against leaves or has at least two
     * leaf blocks diagonally around/above it (branch stubs peeking just beneath a crown).
     */
    static boolean isCanopyBranch(LeafOffsetProbe probe) {
        if (probe.isLeaf(0, 1, 0) || probe.isLeaf(0, -1, 0)
                || probe.isLeaf(1, 0, 0) || probe.isLeaf(-1, 0, 0)
                || probe.isLeaf(0, 0, 1) || probe.isLeaf(0, 0, -1)) {
            return true;
        }
        int diagLeaves = 0;
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int manhattan = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (manhattan <= 1) continue;
                    if (probe.isLeaf(dx, dy, dz) && ++diagLeaves >= 2) return true;
                }
            }
        }
        return false;
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : (value > 1f ? 1f : value);
    }

    private static final class CanopyLogModel extends BakedModelWrapper<BakedModel> {
        private final Direction.Axis axis;
        private final Map<Direction, List<BakedQuad>> endQuads;
        private final List<BakedQuad> remappedGeneral;

        CanopyLogModel(BakedModel original, Direction.Axis axis,
                       Map<Direction, List<BakedQuad>> endQuads, List<BakedQuad> remappedGeneral) {
            super(original);
            this.axis = axis;
            this.endQuads = endQuads;
            this.remappedGeneral = remappedGeneral;
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            boolean inCanopy = isCanopyBranch((dx, dy, dz) -> {
                cursor.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                return level.getBlockState(cursor).is(BlockTags.LEAVES);
            });
            return originalModel.getModelData(level, pos, state, data).derive().with(IN_CANOPY, inCanopy).build();
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                        ModelData data, RenderType type) {
            if (Boolean.TRUE.equals(data.get(IN_CANOPY))) {
                if (side != null && side.getAxis() == axis) {
                    List<BakedQuad> replaced = endQuads.get(side);
                    if (replaced != null) return replaced;
                } else if (side == null && remappedGeneral != null) {
                    return remappedGeneral;
                }
            }
            return originalModel.getQuads(state, side, random, data, type);
        }
    }
}
