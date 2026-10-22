package com.example.examplemod.compat.journeymap;

import com.example.examplemod.client.PdaTaskMap;
import com.mojang.blaze3d.vertex.BufferBuilder;
import journeymap.api.v2.common.Context;
import journeymap.client.io.FileHandler;
import journeymap.client.model.map.MapState;
import journeymap.client.model.map.MapType;
import journeymap.client.render.map.MapRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.awt.geom.Rectangle2D;
import java.io.File;

/** JourneyMap's live terrain renderer embedded in the PDA; no export or second screen. */
final class PdaJourneyMapTerrain implements PdaTaskMap.Terrain {
    // Keep Oculus' world buffer routing out of the private PDA framebuffer.
    private static final MultiBufferSource.BufferSource BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(256 * 1024));
    private TerrainState state;
    private TerrainRenderer renderer;
    private boolean closed;
    private boolean initialized;

    @Override
    public PdaTaskMap.View render(GuiGraphics graphics, ResourceKey<Level> dimension,
                                  PdaTaskMap.View view, int left, int top) {
        if (closed) return null;
        Minecraft mc = Minecraft.getInstance();
        MapType type = MapType.day(dimension);
        if (!type.isAllowed()) return null;
        if (renderer == null) {
            state = new TerrainState(FileHandler.getJMWorldDir(mc), type);
            renderer = new TerrainRenderer();
            renderer.setContext(state);
        }
        renderer.resize(view.width(), view.height());
        // JourneyMap zoom is the displayed size of a 512-block region tile.
        int zoom = (int) Math.round(view.scale() * 512);
        renderer.setZoom(zoom);
        renderer.center(state.getWorldDir(), type, view.centerX(), view.centerZ(), zoom);
        // Match Fullscreen's first refresh: it starts the asynchronous file index
        // even when this map type has not yet populated JourneyMap's LOD registry.
        renderer.updateTiles(type, zoom, !initialized);
        initialized = true;

        graphics.pose().pushPose();
        try {
            // JourneyMap uses screen pixels, independently of Minecraft GUI scale.
            // The PDA pose already supplies its own scale; translate the native
            // screen center into this design rectangle without scaling it again.
            graphics.pose().translate(left + view.width() * .5 - mc.getWindow().getScreenWidth() / 2,
                    top + view.height() * .5 - mc.getWindow().getScreenHeight() / 2, 1);
            try {
                renderer.render(graphics, BUFFERS, 0, 0, 1, false);
            } finally {
                // Submit before restoring the PDA framebuffer, scissor and render state.
                BUFFERS.endBatch();
            }
        } finally {
            graphics.pose().popPose();
        }
        return new PdaTaskMap.View(renderer.getCenterBlockX(), renderer.getCenterBlockZ(),
                renderer.getZoom() / 512.0, view.width(), view.height());
    }

    @Override
    public void close() {
        closed = true;
        if (renderer != null) renderer.clear();
        renderer = null;
        state = null;
    }

    /** Own only the map context. Fullscreen preferences and follow/zoom settings are untouched. */
    private static final class TerrainState extends MapState {
        private final File directory;
        private final MapType type;

        private TerrainState(File directory, MapType type) {
            this.directory = directory;
            this.type = type;
        }

        @Override public File getWorldDir() { return directory; }
        @Override public MapType getMapType() { return type; }
        @Override public ResourceKey<Level> getDimension() { return type.dimension; }
    }

    private static final class TerrainRenderer extends MapRenderer {
        private int width, height;

        private TerrainRenderer() { super(Context.UI.Fullscreen); }

        private void resize(int width, int height) {
            if (this.width == width && this.height == height) return;
            this.width = width;
            this.height = height;
            setViewPortBounds(new Rectangle2D.Double(0, 0, width, height));
        }

        @Override
        public int getCalculatedGridSize(int zoom) {
            // Limit native tile loading to this pane, including a neighboring region at each edge.
            int size = (int) Math.ceil(Math.max(width, height) / (double) Math.max(2, zoom)) + 2;
            return size % 2 == 0 ? size + 1 : size;
        }
    }
}
