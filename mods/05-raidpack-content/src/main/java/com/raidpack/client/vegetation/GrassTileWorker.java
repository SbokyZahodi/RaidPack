package com.raidpack.client.vegetation;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.raidpack.client.vegetation.GrassMeshCursor.Site;
import com.raidpack.region.ZoneRegion;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/** Builds tile meshes on background threads; the render thread only validates and uploads. */
final class GrassTileWorker {
    private static final int THREADS = 2;
    private static final int SLICE_NANOS = 4_000_000, SLICE_UNITS = 1 << 15;

    enum Kind { MESH, UNCHANGED, CANCELLED, FAILED }

    static final class Done {
        final Job job;
        final Kind kind;
        Done(Job job, Kind kind) { this.job = job; this.kind = kind; }
        NaturalGrassRenderer.TileKey key() { return job.key; }
    }

    /** One resumable tile build with its own builders, confined to one builder thread. */
    static final class Job implements AutoCloseable {
        final BufferBuilder mesh = new BufferBuilder(1 << 21);
        final BufferBuilder roots = new BufferBuilder(1 << 19);
        final GrassVertexBatch batch = new GrassVertexBatch(1024, mesh::putBulkData);
        final GrassBladeMesh leaf = new GrassBladeMesh();
        final GrassMeshCursor.Sink bladeSink = this::blade;
        final BlockPos.MutableBlockPos scanPos = new BlockPos.MutableBlockPos();
        final List<Site> sites = new ArrayList<>();
        final GrassMeshBounds bounds = new GrassMeshBounds();
        GrassMeshCursor cursor;
        NaturalGrassRenderer.TileKey key;
        ClientLevel level;
        int lod, x0, y0, z0;
        GrassVerticalRange range;
        double density;
        long previousFingerprint;
        int previousLod;
        GrassVerticalRange previousRange;
        volatile boolean cancelled;
        int column, sectionY, rootCount, light;
        long fingerprint = 1;
        int red, green, blue;
        Site vertexSite;
        int endSection;
        int albedo;
        boolean tinted;
        List<ZoneRegion> footprints = List.of();

        Job() {
            if (GrassVertexFormat.FORMAT.getVertexSize() != GrassVertexBatch.STRIDE)
                throw new IllegalStateException("Grass vertex format was extended unexpectedly");
        }

        /** Re-arms a pooled job for a new tile; must be called on the dispatching thread. */
        void reset(ClientLevel level, NaturalGrassRenderer.TileKey key, int lod, GrassVerticalRange range, double density,
                   long previousFingerprint, int previousLod, GrassVerticalRange previousRange, int albedo, boolean tinted,
                   List<ZoneRegion> footprints) {
            this.level = level; this.key = key; this.lod = lod; this.range = range; this.density = density;
            this.previousFingerprint = previousFingerprint; this.previousLod = previousLod; this.previousRange = previousRange;
            this.albedo = albedo; this.tinted = tinted;
            this.footprints = footprints;
            x0 = key.x() * NaturalGrassRenderer.TILE_SIZE; z0 = key.z() * NaturalGrassRenderer.TILE_SIZE;
            y0 = range.minY();
            sectionY = Math.floorDiv(Math.max(level.getMinBuildHeight(), y0), 16);
            endSection = Math.floorDiv(Math.min(level.getMaxBuildHeight(), range.maxY()) + 15, 16);
            cursor = null; cancelled = false;
            column = 0; rootCount = 0; light = 0; fingerprint = 1; vertexSite = null;
            sites.clear();
            bounds.clear();
        }

        /** One cooperative slice on a builder thread; null means later slices are still needed. */
        Kind advance(GrassWorkBudget budget) {
            LevelChunk chunk = sectionY < endSection ? level.getChunk(Math.floorDiv(x0, 16), Math.floorDiv(z0, 16)) : null;
            while (sectionY < endSection) {
                if (!budget.take()) return null;
                if (column == 0) {
                    var section = chunk.getSection(level.getSectionIndex(sectionY * 16));
                    if (section.hasOnlyAir() || !section.maybeHas(NaturalGrassRenderer::candidate)) {
                        sectionY++;
                        continue;
                    }
                }
                int start = sites.size();
                NaturalGrassRenderer.scanColumn(level, chunk, scanPos, key, range, sectionY, column++, sites, albedo, tinted,
                        footprints);
                for (int i = start; i < sites.size(); i++)
                    fingerprint = fingerprint * 31 + NaturalGrassRenderer.siteHash(sites.get(i));
                if (column == NaturalGrassRenderer.TILE_SIZE * NaturalGrassRenderer.TILE_SIZE) { sectionY++; column = 0; }
            }
            if (cursor == null) {
                if (previousFingerprint == fingerprint && previousLod == lod
                        && previousRange != null && previousRange.equals(range))
                    return Kind.UNCHANGED;
                cursor = new GrassMeshCursor(sites, lod, density, x0, y0, z0);
                mesh.begin(VertexFormat.Mode.QUADS, GrassVertexFormat.FORMAT);
                roots.begin(VertexFormat.Mode.TRIANGLES, GrassVertexFormat.LIGHT);
            }
            boolean complete = cursor.advance(budget, bladeSink);
            batch.flush();
            return complete ? Kind.MESH : null;
        }

        private void blade(Site site, long seed, float x, float y, float z, int slot, int segments, GrassSurface.Point normal) {
            bounds.root(y);
            if (site != vertexSite) {
                vertexSite = site;
                red = (site.color() >> 16) & 255;
                green = (site.color() >> 8) & 255;
                blue = site.color() & 255;
                this.light = site.light();
            }
            roots.vertex(x, y + 0.012f, z).color(red, green, blue, 255).uv(slot, 0).uv2(light);
            roots.normal(normal.x(), normal.y(), normal.z()).endVertex();
            rootCount++;
            batch.blade(site.color(), light, x, y, z, slot);
            float wx = x0 + x, wz = z0 + z;
            float height = GrassGeometry.height(seed, site.kind(), GrassPatch.cover(wx, wz), GrassPatch.dryness(wx, wz));
            leaf.write(batch, seed, x, y, z, height, segments);
        }

        /** Releases partial work so the builder buffers can be reused. */
        void closeQuietly() {
            batch.clear();
            try {
                if (mesh.building()) mesh.end().release();
                if (roots.building()) roots.end().release();
            } catch (RuntimeException | LinkageError ignored) { }
        }

        @Override public void close() { closeQuietly(); }
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS, task -> {
        Thread thread = new Thread(task, "RaidPack Grass Builder");
        thread.setDaemon(true);
        return thread;
    });
    private final ConcurrentLinkedQueue<Done> finished = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Job> recycled = new ConcurrentLinkedQueue<>();
    private final Map<NaturalGrassRenderer.TileKey, Job> pendingJobs = new HashMap<>();

    boolean contains(NaturalGrassRenderer.TileKey key) { return pendingJobs.containsKey(key); }

    /** Starts a mesh build on a builder thread. */
    void submit(Job job) {
        pendingJobs.put(job.key, job);
        pool.execute(() -> run(job));
    }

    /** Tracks an inline (render-thread) job so candidates cannot duplicate it. */
    void track(Job job) { pendingJobs.put(job.key, job); }

    /** Retires a finished inline job. */
    void finish(Job job) {
        pendingJobs.remove(job.key);
        job.close();
        recycled.add(job);
    }

    Done poll() { return finished.poll(); }

    /** Cancels builds that left the wanted set or lost their chunk. */
    void prune(ClientLevel level, Set<NaturalGrassRenderer.TileKey> desired) {
        for (Job job : pendingJobs.values()) {
            if (!desired.contains(job.key) || !level.hasChunk(NaturalGrassRenderer.chunkCoord(job.key.x()),
                    NaturalGrassRenderer.chunkCoord(job.key.z())))
                job.cancelled = true;
        }
    }

    void cancelAll() {
        for (Job job : pendingJobs.values()) job.cancelled = true;
        pendingJobs.clear();
    }

    void cancel(Predicate<NaturalGrassRenderer.TileKey> affected) {
        pendingJobs.entrySet().removeIf(entry -> {
            if (!affected.test(entry.getKey())) return false;
            entry.getValue().cancelled = true;
            return true;
        });
    }

    /** Retires a drained background result and pools its buffers. */
    void release(Done done) {
        pendingJobs.remove(done.key(), done.job);
        done.job.close();
        recycled.add(done.job);
    }

    Job acquire() { return recycled.poll(); }

    /** Builder-thread loop: slice until a result, a cancellation or any error. */
    private void run(Job job) {
        try {
            while (!job.cancelled) {
                Kind kind = job.advance(new GrassWorkBudget(SLICE_NANOS, SLICE_UNITS));
                if (kind != null) { finished.add(new Done(job, kind)); return; }
            }
            finished.add(new Done(job, Kind.CANCELLED));
        } catch (Throwable error) {
            // A torn read during a concurrent block update drops the tile; a later rescan rebuilds it.
            finished.add(new Done(job, Kind.FAILED));
        }
    }
}
