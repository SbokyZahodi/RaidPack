package com.raidpack.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Built-in pre-rendered aerial orthophoto atlas for Project Y's PDA map.
 * Keeps sector metadata, tile culling, and pan clamping pure and testable
 * without requiring JourneyMap or an active OpenGL context.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PdaMapAtlas {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final ResourceLocation INDEX_LOCATION = new ResourceLocation(ExampleMod.MODID, "pda_map/index.json");
    private static final double ANCHOR_BOUNDARY_MARGIN = 96.0;
    private static final double PAN_BOUNDARY_MARGIN = 120.0;

    private static volatile PdaMapAtlas cached;
    private static volatile boolean loadAttempted;

    private final List<Sector> sectors;

    public record TileCoord(int tx, int ty) { }

    public record TileQuad(int tx, int ty, float x0, float y0, float x1, float y1) { }

    public record Bounds(double minX, double maxX, double minZ, double maxZ) {
        public boolean contains(double x, double z, double margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    public static final class Sector {
        private final String id;
        private final String name;
        private final String dimension;
        private final double minX;
        private final double minZ;
        private final double widthBlocks;
        private final double heightBlocks;
        private final int pixelsPerBlock;
        private final int tileSize;
        private final int cols;
        private final int rows;
        private final Set<Long> presentTiles;
        private final Bounds boundaryBounds;

        public Sector(String id, String name, String dimension,
                      double minX, double minZ, double widthBlocks, double heightBlocks,
                      int pixelsPerBlock, int tileSize, int cols, int rows,
                      List<TileCoord> tiles, Bounds boundaryBounds) {
            this.id = id;
            this.name = name;
            this.dimension = dimension;
            this.minX = minX;
            this.minZ = minZ;
            this.widthBlocks = widthBlocks;
            this.heightBlocks = heightBlocks;
            this.pixelsPerBlock = Math.max(1, pixelsPerBlock);
            this.tileSize = Math.max(16, tileSize);
            this.cols = Math.max(0, cols);
            this.rows = Math.max(0, rows);
            Set<Long> set = new HashSet<>(tiles.size() * 2 + 1);
            for (TileCoord tile : tiles) {
                set.add(tileKey(tile.tx(), tile.ty()));
            }
            this.presentTiles = Set.copyOf(set);
            this.boundaryBounds = boundaryBounds;
        }

        public String id() { return id; }
        public String name() { return name; }
        public String dimension() { return dimension; }
        public double minX() { return minX; }
        public double minZ() { return minZ; }
        public double maxX() { return minX + widthBlocks; }
        public double maxZ() { return minZ + heightBlocks; }
        public double widthBlocks() { return widthBlocks; }
        public double heightBlocks() { return heightBlocks; }
        public int pixelsPerBlock() { return pixelsPerBlock; }
        public int tileSize() { return tileSize; }
        public int cols() { return cols; }
        public int rows() { return rows; }
        public Bounds boundaryBounds() { return boundaryBounds; }
        public double tileBlocks() { return tileSize / (double) pixelsPerBlock; }

        public boolean hasTile(int tx, int ty) {
            return presentTiles.contains(tileKey(tx, ty));
        }

        public int tileCount() {
            return presentTiles.size();
        }

        public boolean coversPoint(double x, double z) {
            return x >= minX && x <= maxX() && z >= minZ && z <= maxZ();
        }

        public Bounds panClampBounds() {
            double clampMinX = Math.max(minX, boundaryBounds.minX() - PAN_BOUNDARY_MARGIN);
            double clampMaxX = Math.min(maxX(), boundaryBounds.maxX() + PAN_BOUNDARY_MARGIN);
            double clampMinZ = Math.max(minZ, boundaryBounds.minZ() - PAN_BOUNDARY_MARGIN);
            double clampMaxZ = Math.min(maxZ(), boundaryBounds.maxZ() + PAN_BOUNDARY_MARGIN);
            if (clampMinX > clampMaxX) {
                double mid = (minX + maxX()) * 0.5;
                clampMinX = mid;
                clampMaxX = mid;
            }
            if (clampMinZ > clampMaxZ) {
                double mid = (minZ + maxZ()) * 0.5;
                clampMinZ = mid;
                clampMaxZ = mid;
            }
            return new Bounds(clampMinX, clampMaxX, clampMinZ, clampMaxZ);
        }

        public ResourceLocation tileTexture(int tx, int ty) {
            return new ResourceLocation(ExampleMod.MODID,
                    "textures/gui/pda/map/" + id + "/tile_" + tx + "_" + ty + ".png");
        }

        /** Compute exact screen-space quads for every present tile intersecting the viewport. */
        public List<TileQuad> visibleTiles(double centerX, double centerZ, double scale,
                                           int left, int top, int width, int height) {
            if (scale <= 0 || width <= 0 || height <= 0 || presentTiles.isEmpty()) {
                return List.of();
            }
            double halfW = width * 0.5 / scale;
            double halfH = height * 0.5 / scale;
            double viewMinX = centerX - halfW;
            double viewMaxX = centerX + halfW;
            double viewMinZ = centerZ - halfH;
            double viewMaxZ = centerZ + halfH;

            double step = tileBlocks();
            int tx0 = Math.max(0, (int) Math.floor((viewMinX - minX) / step));
            int tx1 = Math.min(cols - 1, (int) Math.floor((viewMaxX - minX) / step));
            int ty0 = Math.max(0, (int) Math.floor((viewMinZ - minZ) / step));
            int ty1 = Math.min(rows - 1, (int) Math.floor((viewMaxZ - minZ) / step));
            if (tx0 > tx1 || ty0 > ty1) {
                return List.of();
            }

            float midX = left + width * 0.5f;
            float midY = top + height * 0.5f;
            List<TileQuad> quads = new ArrayList<>((tx1 - tx0 + 1) * (ty1 - ty0 + 1));
            for (int ty = ty0; ty <= ty1; ty++) {
                double wz0 = minZ + ty * step;
                double wz1 = wz0 + step;
                float sy0 = midY + (float) ((wz0 - centerZ) * scale);
                float sy1 = midY + (float) ((wz1 - centerZ) * scale);
                for (int tx = tx0; tx <= tx1; tx++) {
                    if (!hasTile(tx, ty)) continue;
                    double wx0 = minX + tx * step;
                    double wx1 = wx0 + step;
                    float sx0 = midX + (float) ((wx0 - centerX) * scale);
                    float sx1 = midX + (float) ((wx1 - centerX) * scale);
                    quads.add(new TileQuad(tx, ty, sx0, sy0, sx1, sy1));
                }
            }
            return quads;
        }

        private static long tileKey(int tx, int ty) {
            return (((long) tx) << 32) | (ty & 0xffffffffL);
        }
    }

    public PdaMapAtlas(List<Sector> sectors) {
        this.sectors = List.copyOf(sectors);
    }

    public static PdaMapAtlas empty() {
        return new PdaMapAtlas(List.of());
    }

    public List<Sector> sectors() {
        return sectors;
    }

    public boolean isEmpty() {
        return sectors.isEmpty();
    }

    /**
     * Pick a single active sector so neighboring outer-blur margins never overlap.
     * Prefers the sector containing the player anchor while the viewport stays within
     * that sector's bounds; switches cleanly when centering on a task in another sector.
     */
    public Sector selectSector(String dimensionId, double anchorX, double anchorZ,
                               double focusX, double focusZ, boolean hasAnchor) {
        if (dimensionId == null || sectors.isEmpty()) return null;

        Sector anchorSector = null;
        if (hasAnchor) {
            for (Sector sector : sectors) {
                if (!dimensionId.equals(sector.dimension())) continue;
                if (sector.boundaryBounds().contains(anchorX, anchorZ, ANCHOR_BOUNDARY_MARGIN)) {
                    anchorSector = sector;
                    break;
                }
            }
            if (anchorSector != null && anchorSector.coversPoint(focusX, focusZ)) {
                return anchorSector;
            }
        }

        for (Sector sector : sectors) {
            if (!dimensionId.equals(sector.dimension())) continue;
            if (sector.boundaryBounds().contains(focusX, focusZ, 40.0)) {
                return sector;
            }
        }

        for (Sector sector : sectors) {
            if (!dimensionId.equals(sector.dimension())) continue;
            if (sector.coversPoint(focusX, focusZ)) {
                return sector;
            }
        }

        return anchorSector;
    }

    public static PdaMapAtlas parse(Reader reader) {
        JsonElement rootElem = JsonParser.parseReader(reader);
        if (!rootElem.isJsonObject()) return empty();
        JsonObject root = rootElem.getAsJsonObject();
        JsonArray arr = root.getAsJsonArray("sectors");
        if (arr == null || arr.isEmpty()) return empty();

        List<Sector> parsed = new ArrayList<>(arr.size());
        for (JsonElement elem : arr) {
            if (!elem.isJsonObject()) continue;
            JsonObject obj = elem.getAsJsonObject();
            String id = stringOr(obj, "id", "");
            if (id.isBlank()) continue;
            String name = stringOr(obj, "name", id);
            String dimension = stringOr(obj, "dimension", "minecraft:overworld");
            double minX = doubleOr(obj, "minX", 0.0);
            double minZ = doubleOr(obj, "minZ", 0.0);
            double widthBlocks = doubleOr(obj, "widthBlocks", 0.0);
            double heightBlocks = doubleOr(obj, "heightBlocks", 0.0);
            int pps = intOr(obj, "pixelsPerBlock", 2);
            int tileSize = intOr(obj, "tileSize", 512);
            int cols = intOr(obj, "cols", 0);
            int rows = intOr(obj, "rows", 0);

            List<TileCoord> tiles = new ArrayList<>();
            JsonArray tilesArr = obj.getAsJsonArray("tiles");
            if (tilesArr != null) {
                for (JsonElement tileElem : tilesArr) {
                    if (!tileElem.isJsonArray()) continue;
                    JsonArray pair = tileElem.getAsJsonArray();
                    if (pair.size() >= 2) {
                        tiles.add(new TileCoord(pair.get(0).getAsInt(), pair.get(1).getAsInt()));
                    }
                }
            }

            Bounds boundary;
            JsonObject bObj = obj.getAsJsonObject("boundaryBounds");
            if (bObj != null) {
                boundary = new Bounds(
                        doubleOr(bObj, "minX", minX),
                        doubleOr(bObj, "maxX", minX + widthBlocks),
                        doubleOr(bObj, "minZ", minZ),
                        doubleOr(bObj, "maxZ", minZ + heightBlocks));
            } else {
                boundary = new Bounds(minX, minX + widthBlocks, minZ, minZ + heightBlocks);
            }

            parsed.add(new Sector(id, name, dimension, minX, minZ, widthBlocks, heightBlocks,
                    pps, tileSize, cols, rows, tiles, boundary));
        }
        return new PdaMapAtlas(parsed);
    }

    public static PdaMapAtlas current() {
        PdaMapAtlas atlas = cached;
        if (atlas != null || loadAttempted) {
            return atlas != null ? atlas : empty();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            return empty();
        }
        loadFromResources(mc.getResourceManager());
        return cached != null ? cached : empty();
    }

    public static boolean hasSectors() {
        return !current().isEmpty();
    }

    private static void loadFromResources(ResourceManager resources) {
        loadAttempted = true;
        Optional<Resource> res = resources.getResource(INDEX_LOCATION);
        if (res.isEmpty()) {
            cached = empty();
            return;
        }
        try (Reader reader = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
            PdaMapAtlas loaded = parse(reader);
            cached = loaded;
            LOGGER.info("Loaded built-in PDA map atlas with {} sector(s)", loaded.sectors().size());
        } catch (IOException | RuntimeException error) {
            cached = empty();
            LOGGER.warn("Failed to load built-in PDA map atlas {}", INDEX_LOCATION, error);
        }
    }

    @SubscribeEvent
    public static void onAtlasReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            PdaAtlasTerrain.clearTextureCache();
            loadFromResources(resources);
        });
    }

    private static String stringOr(JsonObject obj, String key, String fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static double doubleOr(JsonObject obj, String key, double fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsDouble() : fallback;
    }

    private static int intOr(JsonObject obj, String key, int fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : fallback;
    }
}
