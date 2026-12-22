package com.raidpack.client;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Verifies the built-in PDA orthophoto atlas manifest, tile files, selection and quad math without OpenGL. */
public final class PdaMapAtlasTest {
    public static void main(String[] args) throws Exception {
        Path resourcesRoot = Path.of(args.length > 0
                ? args[0]
                : "../mods/01-raidpack-core/src/main/resources/assets/raidpack").toAbsolutePath().normalize();
        Path indexPath = resourcesRoot.resolve("pda_map/index.json");
        require(Files.isRegularFile(indexPath), "Missing built-in PDA map manifest: " + indexPath);

        PdaMapAtlas atlas;
        try (Reader reader = Files.newBufferedReader(indexPath, StandardCharsets.UTF_8)) {
            atlas = PdaMapAtlas.parse(reader);
        }
        require(!atlas.isEmpty(), "Atlas must contain at least Agroprom");

        PdaMapAtlas.Sector agroprom = atlas.sectors().stream()
                .filter(s -> "agroprom".equals(s.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing agroprom sector in atlas"));
        require(agroprom.tileCount() > 0, "Agroprom sector has no tiles");

        // Verify every referenced PNG tile in every sector actually exists on disk.
        for (PdaMapAtlas.Sector sector : atlas.sectors()) {
            int found = 0;
            for (int ty = 0; ty < sector.rows(); ty++) {
                for (int tx = 0; tx < sector.cols(); tx++) {
                    if (!sector.hasTile(tx, ty)) continue;
                    Path tileFile = resourcesRoot.resolve("textures/gui/pda/map/" + sector.id()
                            + "/tile_" + tx + "_" + ty + ".png");
                    require(Files.isRegularFile(tileFile), "Missing tile PNG: " + tileFile);
                    require(Files.size(tileFile) > 100, "Empty tile PNG: " + tileFile);
                    found++;
                }
            }
            require(found == sector.tileCount(), "Tile count mismatch in sector " + sector.id());
        }

        // Player starting at Agroprom base (-5419, 2653) selects Agroprom immediately.
        PdaMapAtlas.Sector start = atlas.selectSector("minecraft:overworld", -5419, 2653, -5419, 2653, true);
        require(start != null && "agroprom".equals(start.id()), "Agroprom base should select agroprom");

        // Panning to eastern edge of Agroprom must stay on Agroprom without flickering to Svalka.
        PdaMapAtlas.Sector eastEdge = atlas.selectSector("minecraft:overworld", -5419, 2653, -4680, 2400, true);
        require(eastEdge != null && "agroprom".equals(eastEdge.id()),
                "Panning inside Agroprom eastern fade should stay on agroprom");

        // Inspecting a Svalka task point switches cleanly to Svalka.
        PdaMapAtlas.Sector svalkaTask = atlas.selectSector("minecraft:overworld", -5419, 2653, -4100, 2250, true);
        require(svalkaTask != null && "svalka".equals(svalkaTask.id()),
                "Focusing a Svalka task should select svalka");

        // Outside all baked sectors returns null (allows optional fallback).
        PdaMapAtlas.Sector unbaked = atlas.selectSector("minecraft:overworld", 0, 0, 0, 0, true);
        require(unbaked == null, "Far unbaked coordinates should return null");

        // Different dimension returns null.
        PdaMapAtlas.Sector nether = atlas.selectSector("minecraft:the_nether", -5419, 2653, -5419, 2653, true);
        require(nether == null, "Non-overworld dimension should return null");

        // Verify exact seamless quad placement (adjacent tiles share identical boundary float coords).
        List<PdaMapAtlas.TileQuad> quads = agroprom.visibleTiles(-5250, 2480, 0.75, 32, 36, 896, 478);
        require(!quads.isEmpty(), "Center of Agroprom should produce visible tile quads");
        int centerTx = (int) Math.floor((-5250 - agroprom.minX()) / agroprom.tileBlocks());
        int centerTy = (int) Math.floor((2480 - agroprom.minZ()) / agroprom.tileBlocks());
        PdaMapAtlas.TileQuad q00 = findQuad(quads, centerTx, centerTy);
        PdaMapAtlas.TileQuad q10 = findQuad(quads, centerTx + 1, centerTy);
        PdaMapAtlas.TileQuad q01 = findQuad(quads, centerTx, centerTy + 1);
        require(q00 != null && q10 != null && q01 != null, "Expected adjacent interior Agroprom tiles");
        near(q00.x1(), q10.x0(), "Horizontally adjacent tiles must touch seamlessly");
        near(q00.y1(), q01.y0(), "Vertically adjacent tiles must touch seamlessly");

        // Verify viewport pan clamping keeps dragging within the sector's blurred fade bounds.
        PdaMapViewport viewport = new PdaMapViewport();
        viewport.centerOn(-99999, 99999);
        PdaMapAtlas.Bounds clamp = agroprom.panClampBounds();
        viewport.clamp(clamp.minX(), clamp.maxX(), clamp.minZ(), clamp.maxZ());
        require(viewport.centerX() >= agroprom.minX() && viewport.centerX() <= agroprom.maxX(),
                "Clamped X stays inside Agroprom atlas");
        require(viewport.centerZ() >= agroprom.minZ() && viewport.centerZ() <= agroprom.maxZ(),
                "Clamped Z stays inside Agroprom atlas");

        System.out.println("PDA map atlas manifest, tiles, sector selection, seam alignment and pan clamping passed.");
    }

    private static PdaMapAtlas.TileQuad findQuad(List<PdaMapAtlas.TileQuad> quads, int tx, int ty) {
        for (PdaMapAtlas.TileQuad q : quads) {
            if (q.tx() == tx && q.ty() == ty) return q;
        }
        return null;
    }

    private static void near(double a, double b, String msg) {
        require(Math.abs(a - b) < 1e-3, msg + ": " + a + " != " + b);
    }

    private static void require(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
