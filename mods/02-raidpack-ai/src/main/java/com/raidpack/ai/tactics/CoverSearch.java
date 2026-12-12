package com.raidpack.ai.tactics;

/**
 * Peek-cover and squad-spread scoring. Minecraft-free: the caller supplies
 * standability, line of sight and solid columns.
 */
public final class CoverSearch {
    public static final double START_DISTANCE = 4.0;
    private static final double RING_RADIUS = 7.0;
    private static final double FLANK_RADIUS = 10.0;
    private static final double SCORE_MARGIN = 6.0;

    public record Query(double x, double y, double z,
                        double targetX, double targetY, double targetZ,
                        double healthRatio, int salt) {
        public Query {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Double.isFinite(targetX) || !Double.isFinite(targetY) || !Double.isFinite(targetZ)
                    || !Double.isFinite(healthRatio) || healthRatio < 0 || healthRatio > 1) {
                throw new IllegalArgumentException("Invalid cover query");
            }
        }
    }

    public record Candidate(double x, double y, double z, double score) {
    }

    public record Shelter(Candidate hidden, Candidate firing) {}

    @FunctionalInterface
    public interface PositionFilter {
        boolean test(double x, double z);
    }

    /** A protected body position paired with a nearby, standable shooting lane. */
    public static Shelter findShelter(Query query, World world) {
        return findTacticalShelter(query, world, 4, -1.0, 0, null, null);
    }

    /**
     * Expanded tactical cover search supporting larger radii (e.g. 8-10 blocks),
     * squad reservation avoidance, compromised-cover avoidance, weapon-range
     * preference and flank sector weighting.
     */
    public static Shelter findTacticalShelter(Query query, World world, int maxRadius,
                                              double preferredRange, int flankSign,
                                              PositionFilter reservedByAlly,
                                              PositionFilter compromised) {
        Shelter best = null;
        double bestScore = -Double.MAX_VALUE;
        int radius = Math.max(4, Math.min(12, maxRadius));
        int ox = (int) Math.floor(query.x()), oz = (int) Math.floor(query.z());
        double toTargetX = query.targetX() - query.x();
        double toTargetZ = query.targetZ() - query.z();
        double toTargetLen = Math.hypot(toTargetX, toTargetZ);
        double rightX = toTargetLen > 0.1 ? -toTargetZ / toTargetLen : 0.0;
        double rightZ = toTargetLen > 0.1 ? toTargetX / toTargetLen : 0.0;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int distSq = dx * dx + dz * dz;
                if (distSq > radius * radius) continue;
                // Sample outer ring every 2 blocks to keep server-tick search fast.
                if (distSq > 25 && ((dx & 1) != 0 || (dz & 1) != 0)) continue;
                int x = ox + dx, z = oz + dz, y = world.groundY(x, z);
                if (y == Integer.MIN_VALUE || Math.abs(y - query.y()) > 3
                        || world.restricted(x, y, z) || !world.standable(x, y, z)) continue;
                double hx = x + .5, hz = z + .5;
                if (reservedByAlly != null && reservedByAlly.test(hx, hz)) continue;
                if (!protectedAt(world, hx, y, hz, query)) continue;
                double compromisedPenalty = compromised != null && compromised.test(hx, hz) ? 14.0 : 0.0;

                for (int px = -2; px <= 2; px++) {
                    for (int pz = -2; pz <= 2; pz++) {
                        if (px == 0 && pz == 0 || px * px + pz * pz > 4) continue;
                        int fx = x + px, fz = z + pz, fy = world.groundY(fx, fz);
                        if (fy == Integer.MIN_VALUE || Math.abs(fy - y) > 1
                                || world.restricted(fx, fy, fz) || !world.standable(fx, fy, fz)
                                || !world.los(fx + .5, fy + 1.5, fz + .5,
                                        query.targetX(), query.targetY() + 1.4, query.targetZ())) continue;
                        double travel = Math.hypot(hx - query.x(), hz - query.z());
                        double peekStep = Math.hypot(px, pz);
                        double score = -travel - peekStep * 0.5 - compromisedPenalty;
                        // Prefer firing lanes with clean shoulder clearance past a wall corner.
                        if (world.los(fx + .25, fy + 1.5, fz + .5, query.targetX(), query.targetY() + 1.4, query.targetZ())
                                && world.los(fx + .75, fy + 1.5, fz + .5, query.targetX(), query.targetY() + 1.4, query.targetZ())
                                && world.los(fx + .5, fy + 1.5, fz + .25, query.targetX(), query.targetY() + 1.4, query.targetZ())
                                && world.los(fx + .5, fy + 1.5, fz + .75, query.targetX(), query.targetY() + 1.4, query.targetZ())) {
                            score += 1.4;
                        }
                        if (preferredRange > 0.0) {
                            double rangeAtFiring = Math.hypot(query.targetX() - (fx + .5), query.targetZ() - (fz + .5));
                            score -= Math.abs(rangeAtFiring - preferredRange) * 0.25;
                        }
                        if (flankSign != 0 && toTargetLen > 0.1) {
                            double lateral = (hx - query.x()) * rightX + (hz - query.z()) * rightZ;
                            score += Math.max(-4.0, Math.min(4.0, lateral * flankSign)) * 0.45;
                        }
                        if (score > bestScore) {
                            bestScore = score;
                            best = new Shelter(
                                    new Candidate(hx, y, hz, score),
                                    new Candidate(fx + .5, fy, fz + .5, score));
                        }
                    }
                }
            }
        }
        return best;
    }

    public static boolean protectedAt(World world, double x, double y, double z, Query query) {
        for (double height : new double[]{.9, 1.6}) {
            for (double offset : new double[]{-.3, 0, .3}) {
                if (world.los(x + offset, y + height, z, query.targetX(), query.targetY() + 1.5, query.targetZ())
                        || world.los(x, y + height, z + offset, query.targetX(), query.targetY() + 1.5, query.targetZ())) return false;
            }
        }
        return true;
    }

    public interface World {
        int groundY(int x, int z);
        boolean standable(int x, int y, int z);
        boolean restricted(int x, int y, int z);
        boolean los(double x, double y, double z, double tx, double ty, double tz);
        boolean solid(int x, int y, int z);
    }

    private CoverSearch() {
    }

    public static Candidate find(Query query, World world) {
        if (query == null || world == null) {
            throw new IllegalArgumentException("Cover search requires a query and a world");
        }
        double current = score(query, world, query.x(), query.y(), query.z());
        Candidate best = null;
        int[][] samples = samples(query);
        for (int[] xz : samples) {
            int gx = xz[0];
            int gz = xz[1];
            if (world.restricted(gx, (int) Math.floor(query.y()), gz)) {
                continue;
            }
            int gy = world.groundY(gx, gz);
            if (gy == Integer.MIN_VALUE || !world.standable(gx, gy, gz)) {
                continue;
            }
            double cx = gx + 0.5;
            double cz = gz + 0.5;
            double value = score(query, world, cx, gy, cz);
            if (best == null || value > best.score()) {
                best = new Candidate(cx, gy, cz, value);
            }
        }
        if (best == null || best.score() < current + SCORE_MARGIN) {
            return null;
        }
        double dx = best.x() - query.x();
        double dz = best.z() - query.z();
        if (dx * dx + dz * dz < START_DISTANCE * START_DISTANCE) {
            return null;
        }
        return best;
    }

    static double score(Query query, World world, double x, double y, double z) {
        if (!world.los(x, y + 1.5, z, query.targetX(), query.targetY() + 1.4, query.targetZ())) {
            return -1_000_000;
        }
        boolean peek = peekCover(world, x, y, z, query.targetX(), query.targetZ());
        double distTarget = Math.hypot(query.targetX() - x, query.targetZ() - z);
        double distMob = Math.hypot(query.x() - x, query.z() - z);
        double preferred = query.healthRatio() < 0.4 ? 18 : 12;
        double value = 20 - Math.abs(distTarget - preferred);
        value -= distMob * 0.2;
        if (peek) {
            value += 28;
        }
        double base = Math.atan2(query.z() - query.targetZ(), query.x() - query.targetX());
        double actual = Math.atan2(z - query.targetZ(), x - query.targetX());
        double desired = (Math.floorMod(query.salt(), 3) - 1) * (Math.PI / 3.0);
        double error = angleAbs(actual - base - desired);
        value += (1.0 - Math.min(1.0, error / Math.PI)) * 10;
        return value;
    }

    static boolean peekCover(World world, double x, double y, double z, double targetX, double targetZ) {
        int fx = (int) Math.floor(x);
        int fy = (int) Math.floor(y) + 1;
        int fz = (int) Math.floor(z);
        double tdx = targetX - x;
        double tdz = targetZ - z;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                if (!world.solid(fx + dx, fy, fz + dz)) {
                    continue;
                }
                if (dx * tdx + dz * tdz > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    static int[][] samples(Query query) {
        int[][] out = new int[14][2];
        int n = 0;
        for (int i = 0; i < 4; i++) {
            double angle = i * Math.PI / 2.0;
            out[n][0] = (int) Math.floor(query.x() + Math.cos(angle) * RING_RADIUS);
            out[n][1] = (int) Math.floor(query.z() + Math.sin(angle) * RING_RADIUS);
            n++;
        }
        double tdx = query.targetX() - query.x();
        double tdz = query.targetZ() - query.z();
        double length = Math.hypot(tdx, tdz);
        if (length > 1) {
            double nx = tdx / length;
            double nz = tdz / length;
            double px = -nz;
            double pz = nx;
            double[] along = {5, 8};
            double[] sides = {-4, -3, 3, 4};
            for (double distance : along) {
                for (double side : sides) {
                    out[n][0] = (int) Math.floor(query.x() + nx * distance + px * side);
                    out[n][1] = (int) Math.floor(query.z() + nz * distance + pz * side);
                    n++;
                }
            }
        }
        double base = Math.atan2(query.z() - query.targetZ(), query.x() - query.targetX());
        out[n][0] = (int) Math.floor(query.targetX() + Math.cos(base + Math.PI / 2.0) * FLANK_RADIUS);
        out[n][1] = (int) Math.floor(query.targetZ() + Math.sin(base + Math.PI / 2.0) * FLANK_RADIUS);
        n++;
        out[n][0] = (int) Math.floor(query.targetX() + Math.cos(base - Math.PI / 2.0) * FLANK_RADIUS);
        out[n][1] = (int) Math.floor(query.targetZ() + Math.sin(base - Math.PI / 2.0) * FLANK_RADIUS);
        n++;
        int[][] trimmed = new int[n][2];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    static double angleAbs(double angle) {
        double wrapped = angle;
        while (wrapped > Math.PI) {
            wrapped -= Math.PI * 2.0;
        }
        while (wrapped < -Math.PI) {
            wrapped += Math.PI * 2.0;
        }
        return Math.abs(wrapped);
    }
}
