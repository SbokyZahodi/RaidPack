package com.projecty.bluemap;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.block.BlockRenderer;
import de.bluecolored.bluemap.core.map.hires.block.ResourceModelRenderer;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.block.ExtendedBlock;

/** Lowers ground plants (grass, tall_grass, fern, large_fern, dead_bush) flush onto sloped FramedBlocks. */
public final class SlopedPlantRenderer implements BlockRenderer {
    private final ResourceModelRenderer fallback;

    public SlopedPlantRenderer(ResourcePack resources, TextureGallery textures, RenderSettings settings) {
        this.fallback = new ResourceModelRenderer(resources, textures, settings);
    }

    @Override
    public void render(BlockNeighborhood block, Variant variant, TileModelView output, Color color) {
        fallback.render(block, variant, output, color);
        boolean upper = "upper".equals(block.getBlockState().getProperties().get("half"));
        ExtendedBlock support = block.getNeighborBlock(0, upper ? -2 : -1, 0);
        if (!(support.getBlockEntity() instanceof FramedBlocksAddon.FrameEntity entity)) return;
        FrameShape shape = FrameShape.from(support.getBlockState(), entity);
        if (shape == null || shape.face != 1) return;
        float centerH = 0.25f * (shape.depth[0] + shape.depth[1] + shape.depth[2] + shape.depth[3]);
        float dy = Math.max(-1f, Math.min(0f, centerH - 1f));
        if (dy < -1e-4f) {
            output.translate(0f, dy, 0f);
        }
    }
}
