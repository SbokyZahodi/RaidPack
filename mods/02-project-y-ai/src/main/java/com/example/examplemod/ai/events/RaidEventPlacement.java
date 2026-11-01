package com.example.examplemod.ai.events;

import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.anomalies.AnomalyManager;
import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.world.RaidSpawnSafety;
import com.example.examplemod.world.StandingSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Bounded, read-only placement in loaded terrain. Never generates or loads chunks. */
final class RaidEventPlacement {
    private final ServerLevel level;
    private final TaczSimulationAdapter adapter;
    RaidEventPlacement(ServerLevel level, TaczSimulationAdapter adapter) { this.level = level; this.adapter = adapter; }

    Vec3 ground(double x, double z, boolean outsidePoi) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        var found = StandingSurface.find(level, x, y, z, .8, 2).position();
        if (found == null) return null;
        BlockPos pos = BlockPos.containing(found.x(), found.y(), found.z());
        if (!allowed(pos, outsidePoi)) return null;
        return new Vec3(found.x(), found.y(), found.z());
    }
    boolean allowed(BlockPos pos, boolean outsidePoi) {
        if (!adapter.insideRaid(pos) || adapter.isRestricted(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || AnomalyManager.insideHazard(level, pos)) return false;
        if (outsidePoi) {
            String dimension = level.dimension().location().toString();
            for (var point : ZoneAnnotationStore.get(level).allPoints()) {
                if (point.type().equals("poi") && point.dimensionId().equals(dimension)
                        && horizontalSqr(pos, point.position()) < Math.pow(Math.max(56, point.radius() + 24), 2)) return false;
            }
            for (var marker : ZoneAnnotationStore.get(level).allMarkers()) {
                if (marker.type().equals("poi") && marker.dimensionId().equals(dimension)
                        && horizontalSqr(pos, marker.position()) < 56 * 56) return false;
            }
        }
        return true;
    }
    boolean canAppear(Vec3 position, boolean outsidePoi) {
        BlockPos pos = BlockPos.containing(position);
        if (!allowed(pos, outsidePoi) || RaidSpawnSafety.protectedSpawn(level, pos) || adapter.recentlyObserved(pos)) return false;
        for (var player : level.players()) {
            if (player.isSpectator()) continue;
            Vec3 eye = player.getEyePosition();
            for (double height : new double[]{.15, 1, 1.9}) {
                Vec3 target = position.add(0, height, 0);
                int samples = Math.max(1, (int) Math.ceil(eye.distanceTo(target) / 4));
                for (int i = 0; i <= samples; i++) {
                    BlockPos step = BlockPos.containing(eye.lerp(target, i / (double) samples));
                    if (!level.hasChunk(step.getX() >> 4, step.getZ() >> 4)) return false;
                }
                if (level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, null)).getType() == HitResult.Type.MISS) return false;
            }
        }
        return true;
    }
    boolean battleLine(Vec3 first, Vec3 second) {
        Vec3 from = first.add(0, 1.5, 0), to = second.add(0, 1.5, 0);
        int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / 4));
        for (int i = 0; i <= steps; i++) {
            BlockPos point = BlockPos.containing(from.lerp(to, i / (double) steps));
            if (!level.hasChunk(point.getX() >> 4, point.getZ() >> 4) || !allowed(point, false)) return false;
        }
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null))
                .getType() == HitResult.Type.MISS;
    }
    private static double horizontalSqr(BlockPos first, BlockPos second) {
        return Math.pow(first.getX() - second.getX(), 2) + Math.pow(first.getZ() - second.getZ(), 2);
    }
}
