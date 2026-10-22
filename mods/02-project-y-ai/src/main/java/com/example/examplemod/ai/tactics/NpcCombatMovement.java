package com.example.examplemod.ai.tactics;

/** Tactical waypoints and route commitment, independent of Minecraft navigation. */
public final class NpcCombatMovement {
    public record Point(double x, double z) {}
    public record Input(float forward, float lateral) {}

    private NpcCombatMovement() {}

    /** Follow a path in any direction while the operator's body faces the enemy. */
    public static Input input(double dx, double dz, float yaw) {
        double distance = Math.hypot(dx, dz);
        if (distance < .01) return new Input(0, 0);
        double angle = Math.toRadians(yaw);
        return new Input((float) ((-dx * Math.sin(angle) + dz * Math.cos(angle)) / distance),
                (float) ((dx * Math.cos(angle) + dz * Math.sin(angle)) / distance));
    }

    public static Point[] candidates(double x, double z, double targetX, double targetZ,
                                     double preferredRange, boolean visible, int side, int salt) {
        double dx = targetX - x, dz = targetZ - z;
        double distance = Math.hypot(dx, dz);
        double nx = distance > .01 ? dx / distance : 1;
        double nz = distance > .01 ? dz / distance : 0;
        float forward = NpcCombatTiming.forward(distance, preferredRange);
        double along = !visible ? Math.min(12, distance)
                : forward > 0 ? Math.min(10, distance - preferredRange)
                : forward < 0 ? -Math.min(6, Math.max(3, preferredRange - distance)) : 0;
        double lateral = (side < 0 ? -1 : 1) * (forward == 0 && visible
                ? 5.5 + Math.floorMod(salt, 3) * .75 : 3);
        Point straight = new Point(x + nx * along, z + nz * along);
        Point left = new Point(straight.x() - nz * lateral, straight.z() + nx * lateral);
        Point right = new Point(straight.x() + nz * lateral, straight.z() - nx * lateral);
        return visible ? new Point[]{left, right, straight} : new Point[]{straight, left, right};
    }

    /** Keep a useful route through short obstructions; replan after one second without progress. */
    public static final class Route {
        private double progressX, progressZ;
        private int age, stillTicks;
        private boolean active;

        public void start(double x, double z) {
            progressX = x;
            progressZ = z;
            age = stillTicks = 0;
            active = true;
        }

        public void clear() { active = false; }
        public boolean active() { return active; }
        public boolean stalled() { return stillTicks >= 20; }

        public boolean follow(double x, double z, boolean pathActive) {
            if (!active) return false;
            double dx = x - progressX, dz = z - progressZ;
            if (dx * dx + dz * dz >= .35 * .35) {
                progressX = x;
                progressZ = z;
                stillTicks = 0;
            } else {
                stillTicks++;
            }
            active = pathActive && ++age < 80 && !stalled();
            return active;
        }
    }
}
