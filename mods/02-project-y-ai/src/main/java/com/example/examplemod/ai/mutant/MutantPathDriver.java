package com.example.examplemod.ai.mutant;

import net.minecraft.core.BlockPos;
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

        // Distant attackers are reached through overlapping local segments.
        Vec3 delta = destination.subtract(mob.position());
        Vec3 waypoint = delta.lengthSqr() > 24 * 24
                ? mob.position().add(delta.normalize().scale(24)) : destination;
        Path path = navigation.createPath(BlockPos.containing(waypoint), 0);
        if ((!useful(path) || stalled) && !"charge".equals(movementMode)) {
            Vec3 detour = DefaultRandomPos.getPosTowards(mob, 12, 6, destination, Math.PI / 2);
            if (detour != null) {
                Path alternative = navigation.createPath(BlockPos.containing(detour), 0);
                if (useful(alternative)) path = alternative;
            }
        }
        boolean found = useful(path) && navigation.moveTo(path, speed);
        requested = destination;
        mode = movementMode;
        refreshAt = now + 6;
        if (found) {
            failures = 0;
            retryAt = 0;
            if (stalled) { progress = mob.position(); progressAt = now; }
        } else {
            retryAt = now + Math.min(12, 4 + failures++ * 2);
        }
        return found || !navigation.isDone();
    }

    private boolean useful(Path path) {
        return path != null && !path.isDone() && path.getEndNode() != null
                && mob.position().distanceToSqr(path.getEndNode().asVec3()) > 1;
    }
}
