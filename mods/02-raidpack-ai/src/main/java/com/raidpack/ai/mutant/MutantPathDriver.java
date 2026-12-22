package com.raidpack.ai.mutant;

import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Continuous, bounded path planning. Failed searches never discard a usable route. */
final class MutantPathDriver {
    private final MutantEntity mob;
    private Vec3 requested, progress;
    private String mode = "";
    private long refreshAt, retryAt, progressAt;
    private int failures;

    MutantPathDriver(MutantEntity mob) { this.mob = mob; }

    void reset() {
        requested = progress = null;
        mode = "";
        refreshAt = retryAt = 0;
        failures = 0;
    }

    boolean move(Vec3 destination, double speed, String movementMode) {
        long now = mob.level().getGameTime();
        var navigation = mob.getNavigation();
        navigation.setSpeedModifier(speed);
        if (progress == null || mob.position().distanceToSqr(progress) >= .35 * .35) {
            progress = mob.position();
            progressAt = now;
        }
        boolean stalled = now - progressAt >= 20;
        Path current = navigation.getPath();
        boolean done = navigation.isDone();
        boolean changed = requested == null || !mode.equals(movementMode);
        double shift = requested == null ? 0 : requested.distanceToSqr(destination);
        boolean nearEnd = !done && current != null && current.getEndNode() != null
                && mob.position().distanceToSqr(current.getEndNode().asVec3()) < 9
                && mob.position().distanceToSqr(destination) > 9;
        if (!MutantCombatRules.refreshPath((int) Math.max(0, refreshAt - now),
                (int) Math.max(0, retryAt - now), done, changed, shift, stalled || nearEnd))
            return !done;

        // Distant attackers are reached through overlapping local segments snapped to real ground.
        Vec3 delta = destination.subtract(mob.position());
        boolean segmented = delta.lengthSqr() > 24 * 24;
        Vec3 waypoint = segmented ? snapToGround(mob.position().add(delta.normalize().scale(24))) : destination;
        boolean escapingAnomaly = "anomaly_escape".equals(movementMode);
        // When stalled, skip the doomed straight A* and search lateral/detour paths directly.
        Path path = null;
        if (!stalled || "charge".equals(movementMode)) {
            boolean allowed = waypoint != null
                    && (escapingAnomaly || !mob.inAnomalyZone(waypoint.x, waypoint.y, waypoint.z, 0))
                    && mob.withinTerritory(waypoint.x, waypoint.y, waypoint.z);
            if (allowed) {
                path = navigation.createPath(BlockPos.containing(waypoint), 0);
            }
        }
        if ((!useful(path) || stalled) && !"charge".equals(movementMode)) {
            int flankBudget = 2;
            if (!escapingAnomaly && delta.horizontalDistanceSqr() > 4) {
                Vec3 dir = new Vec3(delta.x, 0, delta.z).normalize();
                Vec3 tangent = new Vec3(-dir.z, 0, dir.x);
                double step = Math.min(18, Math.max(8, delta.horizontalDistance() * 0.6));
                for (double side : new double[]{8, -8, 14, -14}) {
                    if (flankBudget <= 0) break;
                    Vec3 raw = mob.position().add(dir.scale(step)).add(tangent.scale(side));
                    Vec3 flanking = snapToGround(raw);
                    if (flanking == null) continue;
                    if (mob.inAnomalyZone(flanking.x, flanking.y, flanking.z, 0)) continue;
                    if (!mob.withinTerritory(flanking.x, flanking.y, flanking.z)) continue;
                    flankBudget--;
                    Path alternative = navigation.createPath(BlockPos.containing(flanking), 0);
                    if (useful(alternative)) {
                        path = alternative;
                        break;
                    }
                }
            }
            if (!useful(path)) {
                int detourBudget = 2;
                for (int attempt = 0; attempt < 4 && detourBudget > 0; attempt++) {
                    Vec3 detour = DefaultRandomPos.getPosTowards(mob, 12, 6, destination, Math.PI / 2);
                    if (detour == null) continue;
                    if (!escapingAnomaly && mob.inAnomalyZone(detour.x, detour.y, detour.z, 0)) continue;
                    if (!mob.withinTerritory(detour.x, detour.y, detour.z)) continue;
                    detourBudget--;
                    Path alternative = navigation.createPath(BlockPos.containing(detour), 0);
                    if (useful(alternative)) {
                        path = alternative;
                        break;
                    }
                }
            }
        }
        boolean found = useful(path) && navigation.moveTo(path, speed);
        requested = destination;
        mode = movementMode;
        double distSqr = mob.position().distanceToSqr(destination);
        refreshAt = now + (distSqr > 100 ? 10 : distSqr > 36 ? 5 : 3);
        if (found) {
            failures = 0;
            retryAt = 0;
            if (stalled) { progress = mob.position(); progressAt = now; }
        } else {
            retryAt = now + Math.min(12, 4 + failures++ * 2);
        }
        return found || !navigation.isDone();
    }

    private Vec3 snapToGround(Vec3 candidate) {
        if (!(mob.level() instanceof ServerLevel server)) return candidate;
        var ground = TaczSimulationAdapter.findWalkableGround(server, mob, candidate.x, candidate.y, candidate.z);
        return ground != null ? new Vec3(ground.x(), ground.y(), ground.z()) : null;
    }

    private boolean useful(Path path) {
        return path != null && !path.isDone() && path.getEndNode() != null
                && mob.position().distanceToSqr(path.getEndNode().asVec3()) > .25;
    }
}
