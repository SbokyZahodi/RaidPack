package com.projecty.bluemap;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.*;
import de.bluecolored.bluemap.core.map.hires.block.*;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.*;
import de.bluecolored.bluemap.core.world.biome.Biome;
import de.bluecolored.bluemap.core.world.block.*;

public final class FrameRenderer implements BlockRenderer {
    private final ResourcePack resources;
    private final RenderSettings settings;
    private final ResourceModelRenderer fallback;
    private final BlockStateModelRenderer materialRenderer;
    private final ArrayTileModel scratch = new ArrayTileModel(32);
    private final TileModelView scratchView = new TileModelView(scratch);
    private MaterialNeighborhood materialBlock;

    public FrameRenderer(ResourcePack resources, TextureGallery textures, RenderSettings settings) {
        this.resources = resources;
        this.settings = settings;
        fallback = new ResourceModelRenderer(resources, textures, settings);
        materialRenderer = new BlockStateModelRenderer(resources, textures, settings);
    }

    @Override public void render(BlockNeighborhood block, Variant variant, TileModelView output, Color color) {
        if (!(block.getBlockEntity() instanceof FramedBlocksAddon.FrameEntity entity)
                || entity.camo == null || !"framedblocks:block".equals(entity.camo.type)
                || entity.camo.state == null || entity.camo.state.getId().getNamespace().equals("framedblocks")
                || entity.reinforced) {
            fallback.render(block, variant, output, color);
            return;
        }
        FrameShape shape = FrameShape.from(block.getBlockState(), entity);
        if (shape == null) {
            fallback.render(block, variant, output, color);
            return;
        }
        if (materialBlock == null) materialBlock = new MaterialNeighborhood(block);
        materialBlock.source = block;
        materialBlock.state = entity.camo.state;
        scratch.clear();
        materialRenderer.render(materialBlock, entity.camo.state, scratchView.initialize(scratch), color);
        if (scratch.size() == 0 || !FrameMesh.canDeform(scratch, shape)) {
            fallback.render(block, variant, output, color);
            return;
        }
        FrameMesh.emit(scratch, output, shape, entity.glowing);
    }

    /** Keep host location, lighting and biome, but calculate material tints using the camo state. */
    private final class MaterialNeighborhood extends BlockNeighborhood {
        BlockNeighborhood source;
        BlockState state = BlockState.AIR;
        final Neighbor[] neighbors = new Neighbor[27];

        MaterialNeighborhood(BlockNeighborhood source) {
            super(source, resources, settings, source.getDimensionType());
            this.source = source;
        }
        @Override public int getX() { return source.getX(); }
        @Override public int getY() { return source.getY(); }
        @Override public int getZ() { return source.getZ(); }
        @Override public BlockState getBlockState() { return state; }
        @Override public BlockProperties getProperties() { return resources.getBlockProperties(state); }
        @Override public LightData getLightData() { return source.getLightData(); }
        @Override public Biome getBiome() { return source.getBiome(); }
        @Override public boolean isRemoveIfCave() { return source.isRemoveIfCave(); }
        @Override public ExtendedBlock getNeighborBlock(int x, int y, int z) {
            ExtendedBlock neighbor = source.getNeighborBlock(x, y, z);
            // Cull only after accounting for the actual deformed geometry.
            // A full neighboring cube can hide the source cube face even
            // though the deformed roof/panel is separated from that neighbor.
            // Retain the material's faces before deformation; depth testing
            // still hides faces that really remain inside solid neighbors.
            if (Math.abs(x)>1 || Math.abs(y)>1 || Math.abs(z)>1) return neighbor;
            int index = (x+1)*9+(y+1)*3+z+1;
            if (neighbors[index] == null) neighbors[index] = new Neighbor(neighbor);
            neighbors[index].source = neighbor;
            return neighbors[index];
        }
    }

    private final class Neighbor extends ExtendedBlock {
        ExtendedBlock source;
        Neighbor(ExtendedBlock source) {
            super(source, resources, settings, source.getDimensionType());
            this.source = source;
        }
        @Override public BlockProperties getProperties() { return resources.getBlockProperties(BlockState.AIR); }
        @Override public LightData getLightData() { return source.getLightData(); }
        @Override public BlockState getBlockState() { return source.getBlockState(); }
    }
}
