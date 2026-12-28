package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Pure geometry and timing rules of the convoy interception event. The squad
 * exists virtually between visits, so the route never depends on entities or
 * loaded terrain.
 */
public final class ConvoyEventRules {
    /** Blocks per second while the squad is on the move. */
    public static final double SPEED = 1.8;
    /** Desired distance between route waypoints. */
    public static final int POINT_SPACING = 48;
    /** Sideways deviation of intermediate waypoints. */
    public static final double SIDE_JITTER = 10;
    /** Both edge endpoints are pulled this far into the raid box. */
    public static final int EDGE_INSET = 40;
    /** Horizontal sample spacing used to verify route legs stay clear of blocked zones. */
    public static final double CLEARANCE_STEP = 4.0;
    /** Horizontal buffer around safe zones so the squad never marches through or skirts bases. */
    public static final double SAFE_ZONE_MARGIN = 24.0;
    /** Horizontal buffer around extraction zones. */
    public static final double EXTRACTION_MARGIN = 12.0;
    /** The squad never starts within this horizontal distance of a player. */
    public static final double START_PLAYER_DISTANCE = 96;
    /** A player this close makes the virtual squad physical. */
    public static final double MATERIALIZE_DISTANCE = 192;
    /** Every player must be farther than this before the squad turns virtual again. */
    public static final double DEMATERIALIZE_DISTANCE = 288;
    /** Horizontal tolerance that counts as reaching the final edge point. */
    public static final double ARRIVAL_DISTANCE = 10;
    public static final int SQUAD_SIZE = 5;
    public static final int REST_MIN_TICKS = 15 * 20;
    public static final int REST_MAX_TICKS = 25 * 20;
    public static final int REST_MIN_STOPS = 2;
    public static final int REST_MAX_STOPS = 3;
    /** A carrier outside combat that moved less than this in the window skips a waypoint. */
    public static final int STUCK_TICKS = 15 * 20;
    public static final double STUCK_DISTANCE = 2;
    /** All players must stay beyond the dematerialize radius this long. */
    public static final int CALM_TICKS = 30 * 20;
    /** A wounded squad waits this long after the last hit before it may vanish. */
    public static final int CALM_AFTER_HURT_TICKS = 10 * 20;
    public static final int MARKER_REFRESH_TICKS = 100;
    public static final int MATERIALIZE_RETRY_TICKS = 100;
    /** Chance per minute after the initial delay. */
    public static final int SPAWN_CHANCE_BPS = 1500;
    public static final long FIRST_CHECK_DELAY = 2 * RaidEventRules.MINUTE;

    private ConvoyEventRules() {
    }

    public enum Side {
        NORTH("северной", "g4.convoy.adj_north", "север", "g4.convoy.dir_north"),
        EAST("восточной", "g4.convoy.adj_east", "восток", "g4.convoy.dir_east"),
        SOUTH("южной", "g4.convoy.adj_south", "юг", "g4.convoy.dir_south"),
        WEST("западной", "g4.convoy.adj_west", "запад", "g4.convoy.dir_west");

        private final String adjective;
        private final String adjectiveKey;
        private final String direction;
        private final String directionKey;

        Side(String adjective, String adjectiveKey, String direction, String directionKey) {
            this.adjective = adjective;
            this.adjectiveKey = adjectiveKey;
            this.direction = direction;
            this.directionKey = directionKey;
        }

        /** Genitive form for "у ... кромки". */
        public String adjective() {
            return adjective;
        }

        /** Accusative form for "Держат курс на ...". */
        public String direction() {
            return direction;
        }

        /** Localized genitive form for "у ... кромки". */
        public Component adjectiveComponent() {
            return Component.translatableWithFallback(adjectiveKey, adjective);
        }

        /** Localized accusative form for "Держат курс на ...". */
        public Component directionComponent() {
            return Component.translatableWithFallback(directionKey, direction);
        }

        public Side opposite() {
            return switch (this) {
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
                case EAST -> WEST;
                case WEST -> EAST;
            };
        }

        boolean vertical() {
            return this == NORTH || this == SOUTH;
        }
    }

    /** Horizontal raid boundary box, inclusive. */
    public record Box(int minX, int maxX, int minZ, int maxZ) {
        public Box {
            if (maxX <= minX || maxZ <= minZ) throw new IllegalArgumentException("Empty raid box");
        }

        public double clampX(double x) {
            return Math.max(minX, Math.min(maxX, x));
        }

        public double clampZ(double z) {
            return Math.max(minZ, Math.min(maxZ, z));
        }

        public boolean contains(double x, double z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    public record Spot(double x, double z) {
        public double distance(Point point) {
            return Math.hypot(x - point.x(), z - point.z());
        }
    }

    public record Point(double x, double z) {
        public double distance(Point other) {
            return Math.hypot(x - other.x(), z - other.z());
        }
    }

    public record Route(List<Point> points, Side from, Side to, Map<Integer, Integer> rests) {
        public Route {
            points = List.copyOf(points);
            rests = Collections.unmodifiableMap(new LinkedHashMap<>(rests));
        }

        public Point start() {
            return points.get(0);
        }

        public Point end() {
            return points.get(points.size() - 1);
        }

        public String startAdjective() {
            return from.adjective();
        }

        public String targetDirection() {
            return to.direction();
        }
    }

    /**
     * Picks a random pair of opposite edges and builds a route across the box.
     * Returns {@code null} when no start column is far enough from every player
     * or the box is too narrow for the inset.
     */
    public static Route route(Box box, Random random, List<Spot> players) {
        return route(box, random, players, null);
    }

    /**
     * Picks a random pair of opposite edges and builds a route across the box
     * whose waypoints and connecting segments avoid every point matching
     * {@code blocked} (such as safe zones and extraction areas).
     */
    public static Route route(Box box, Random random, List<Spot> players, Predicate<Point> blocked) {
        int minSpan = EDGE_INSET * 2 + 16;
        if (box.maxX() - box.minX() < minSpan || box.maxZ() - box.minZ() < minSpan) return null;
        Side from = Side.values()[random.nextInt(Side.values().length)];
        Side to = from.opposite();
        for (int attempt = 0; attempt < 96; attempt++) {
            double startLateral = lateral(from, box, random.nextDouble());
            Point start = edgePoint(from, startLateral, box);
            boolean clear = players.stream()
                    .allMatch(player -> player.distance(start) >= START_PLAYER_DISTANCE);
            if (!clear) {
                from = Side.values()[random.nextInt(Side.values().length)];
                to = from.opposite();
                continue;
            }
            double endLateral = attempt < 64 ? startLateral : lateral(to, box, random.nextDouble());
            Point end = edgePoint(to, endLateral, box);
            List<Point> points = line(start, end, box, random);
            if (!routeClear(points, blocked)) {
                from = Side.values()[random.nextInt(Side.values().length)];
                to = from.opposite();
                continue;
            }
            Map<Integer, Integer> rests = rests(points.size(), random);
            return new Route(points, from, to, rests);
        }
        return null;
    }

    /** True when no waypoint or sampled segment point enters {@code blocked}. */
    public static boolean routeClear(List<Point> points, Predicate<Point> blocked) {
        if (blocked == null || points == null || points.isEmpty()) return true;
        if (blocked.test(points.get(0))) return false;
        for (int i = 1; i < points.size(); i++) {
            if (!segmentClear(points.get(i - 1), points.get(i), blocked)) return false;
        }
        return true;
    }

    /** True when the straight segment from {@code from} to {@code to} stays clear of {@code blocked}. */
    public static boolean segmentClear(Point from, Point to, Predicate<Point> blocked) {
        if (blocked == null) return true;
        double length = from.distance(to);
        int steps = Math.max(1, (int) Math.ceil(length / CLEARANCE_STEP));
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double x = from.x() + (to.x() - from.x()) * t;
            double z = from.z() + (to.z() - from.z()) * t;
            if (blocked.test(new Point(x, z))) return false;
        }
        return true;
    }

    private static double lateral(Side edge, Box box, double t) {
        double min = (edge.vertical() ? box.minX() : box.minZ()) + EDGE_INSET;
        double max = (edge.vertical() ? box.maxX() : box.maxZ()) - EDGE_INSET;
        return min + Math.max(0, Math.min(1, t)) * (max - min);
    }

    private static Point edgePoint(Side edge, double lateral, Box box) {
        return switch (edge) {
            case NORTH -> new Point(lateral, box.minZ() + EDGE_INSET);
            case SOUTH -> new Point(lateral, box.maxZ() - EDGE_INSET);
            case WEST -> new Point(box.minX() + EDGE_INSET, lateral);
            case EAST -> new Point(box.maxX() - EDGE_INSET, lateral);
        };
    }

    private static List<Point> line(Point start, Point end, Box box, Random random) {
        List<Point> points = new ArrayList<>();
        points.add(start);
        double length = start.distance(end);
        double dx = end.x() - start.x();
        double dz = end.z() - start.z();
        double nx = -dz / length;
        double nz = dx / length;
        for (double walked = POINT_SPACING; walked < length - POINT_SPACING / 2; walked += POINT_SPACING) {
            double t = walked / length;
            double jitter = (random.nextDouble() * 2 - 1) * SIDE_JITTER;
            points.add(new Point(box.clampX(start.x() + dx * t + nx * jitter),
                    box.clampZ(start.z() + dz * t + nz * jitter)));
        }
        points.add(end);
        return points;
    }

    private static Map<Integer, Integer> rests(int pointCount, Random random) {
        Map<Integer, Integer> rests = new LinkedHashMap<>();
        int available = Math.max(0, pointCount - 2);
        if (available == 0) return rests;
        int count = Math.min(available, REST_MIN_STOPS
                + random.nextInt(REST_MAX_STOPS - REST_MIN_STOPS + 1));
        List<Integer> indices = new ArrayList<>();
        for (int i = 1; i < pointCount - 1; i++) indices.add(i);
        Collections.shuffle(indices, random);
        for (int i = 0; i < count; i++) {
            rests.put(indices.get(i), REST_MIN_TICKS
                    + random.nextInt(REST_MAX_TICKS - REST_MIN_TICKS + 1));
        }
        return rests;
    }

    /** Carrier is a veteran; four escorts are scaled by the raid location. */
    public static SquadRank carrierRank() {
        return SquadRank.VETERAN;
    }

    /**
     * Four escort ranks. Tier 1 keeps two experienced mercenaries and adds a
     * second veteran so the squad stays at five; tier 2 keeps two veterans and
     * adds a third so a master can lead the escort.
     */
    public static List<SquadRank> escortRanks(int locationLevel) {
        return locationLevel >= 2
                ? List.of(SquadRank.VETERAN, SquadRank.VETERAN, SquadRank.VETERAN, SquadRank.MASTER)
                : List.of(SquadRank.SKILLED, SquadRank.SKILLED, SquadRank.VETERAN, SquadRank.VETERAN);
    }

    public static String startRadio(Side from, Side to) {
        return startRadioComponent(from, to).getString();
    }

    public static String lostRadio(Side reached) {
        return lostRadioComponent(reached).getString();
    }

    public static Component startRadioComponent(Side from, Side to) {
        return Component.translatableWithFallback("g4.convoy.start",
                "Сталкер, у %s кромки прошла пятёрка наёмников. Один тащит контейнер — такой груз просто так не носят. Держат курс на %s.",
                from.adjectiveComponent(), to.directionComponent());
    }

    public static Component lostRadioComponent(Side reached) {
        return Component.translatableWithFallback("g4.convoy.lost",
                "Всё, дошли наёмники до %s кромки. Ушли с контейнером.",
                reached.adjectiveComponent());
    }

    /**
     * Virtual position along the route. {@link #advance(int, boolean)} drives
     * free movement; {@link #follow(double, double, int)} mirrors a living
     * carrier and only advances a waypoint when he actually arrives.
     */
    public static final class March {
        private final Route route;
        private double x, z;
        private int target;
        private int rest;

        public March(Route route) {
            this.route = route;
            Point start = route.start();
            x = start.x();
            z = start.z();
            target = route.points().size() > 1 ? 1 : 0;
        }

        public void advance(int ticks) {
            advance(ticks, false);
        }

        /** A blowout pauses the whole column without accumulating rest or travel. */
        public void advance(int ticks, boolean paused) {
            if (paused || ticks <= 0) return;
            int remaining = ticks;
            int guard = 0;
            while (remaining > 0 && guard++ < 10_000) {
                if (rest > 0) {
                    int used = Math.min(rest, remaining);
                    rest -= used;
                    remaining -= used;
                    continue;
                }
                if (target >= route.points().size()) return;
                Point goal = route.points().get(target);
                double distance = Math.hypot(goal.x() - x, goal.z() - z);
                double step = SPEED * remaining / 20.0;
                if (step + 1e-9 < distance) {
                    double fraction = step / distance;
                    x += (goal.x() - x) * fraction;
                    z += (goal.z() - z) * fraction;
                    return;
                }
                x = goal.x();
                z = goal.z();
                int used = (int) Math.ceil(distance / SPEED * 20.0);
                remaining -= Math.max(0, used);
                target++;
                Integer pause = route.rests().get(target - 1);
                if (pause != null) rest = pause;
            }
        }

        public void follow(double carrierX, double carrierZ, int ticks) {
            x = carrierX;
            z = carrierZ;
            if (rest > 0) {
                rest = Math.max(0, rest - Math.max(0, ticks));
                return;
            }
            if (target >= route.points().size()) return;
            if (Math.hypot(route.points().get(target).x() - x, route.points().get(target).z() - z) <= 4) {
                target++;
                Integer pause = route.rests().get(target - 1);
                if (pause != null) rest = pause;
            }
        }

        /** The carrier is stuck; take the next waypoint instead of pushing forever. */
        public void skip() {
            if (target < route.points().size() - 1) target++;
        }

        public boolean arrived() {
            return Math.hypot(route.end().x() - x, route.end().z() - z) <= ARRIVAL_DISTANCE;
        }

        public boolean resting() {
            return rest > 0;
        }

        public Point targetPoint() {
            return route.points().get(Math.min(target, route.points().size() - 1));
        }

        public int targetIndex() {
            return target;
        }

        public double x() {
            return x;
        }

        public double z() {
            return z;
        }

        public Route route() {
            return route;
        }
    }
}
