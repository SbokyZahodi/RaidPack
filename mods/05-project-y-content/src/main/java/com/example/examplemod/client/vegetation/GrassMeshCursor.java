package com.example.examplemod.client.vegetation;

import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;

/** Resumable, deterministic root enumeration. It does not publish partial geometry. */
final class GrassMeshCursor {
    record Site(int x, int y, int z, int kind, int color, int light, GrassSurface surface, boolean plantGround) { }
    @FunctionalInterface
    interface Sink {
        void blade(Site site, long seed, float x, float y, float z, int slot, int segments, GrassSurface.Point normal);
    }

    private final List<Site> sites;
    private final int segments;
    private final int bareCount, plantCount, bareSlots, plantSlots;
    private final Map<GrassSurface.Triangle, GrassSurface.Point> normals = new IdentityHashMap<>();
    private final GrassSurface.Probe probe = new GrassSurface.Probe();
    private Site currentSite;
    private long siteSeed;
    private int siteX, siteY, siteZ;
    private final int x0, y0, z0;
    private int siteIndex, bladeIndex, slots;

    GrassMeshCursor(List<Site> sites, int lod, double density, int x0, int y0, int z0) {
        this.sites = List.copyOf(sites);
        segments = lod == 0 ? 3 : lod == 1 ? 2 : 1;
        bareCount = GrassDensity.count(lod, 0, density);
        plantCount = GrassDensity.count(lod, 1, density);
        bareSlots = GrassDensity.count(0, 0, density);
        plantSlots = GrassDensity.count(0, 1, density);
        this.x0 = x0; this.y0 = y0; this.z0 = z0;
    }

    boolean advance(GrassWorkBudget budget, Sink sink) {
        while (siteIndex < sites.size()) {
            Site site = sites.get(siteIndex);
            if (site != currentSite) {
                currentSite = site;
                siteSeed = GrassGeometry.seed(site.x, site.y + (site.plantGround ? 0 : 1), site.z);
                siteX = site.x - x0; siteY = site.y - y0; siteZ = site.z - z0;
            }
            int count = site.kind > 0 ? plantCount : bareCount;
            if (bladeIndex == count) {
                slots += site.kind > 0 ? plantSlots : bareSlots;
                siteIndex++;
                bladeIndex = 0;
                continue;
            }
            if (!budget.take()) return false;
            long seed = siteSeed + bladeIndex * 104729L;
            int slot = slots + bladeIndex++;
            float x = GrassGeometry.random(seed, 7), z = GrassGeometry.random(seed, 8);
            if (!GrassPatch.keep(site.x() + x, site.z() + z, seed, site.kind())) continue;
            if (!site.surface.sample(x, z, probe)) continue;
            sink.blade(site, seed, siteX + x, siteY + probe.height - 0.012f,
                    siteZ + z, slot, segments,
                    normals.computeIfAbsent(probe.triangle, GrassSurface.Triangle::normal));
        }
        return true;
    }

    int slots() { return slots; }
}
