package com.raidpack.hideout.client;

import com.raidpack.armor.ArmorProgression.Branch;

/** Design coordinates shared by painting and hit testing. */
public final class WorkshopLayout {
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 720;
    public static final int RADIAL_CENTER_X = 688;
    public static final int RADIAL_CENTER_Y = 358;
    public static final int RADIAL_INNER_RADIUS = 236;
    public static final int RADIAL_OUTER_RADIUS = 310;
    public static final int RADIAL_NODE_RADIUS = 31;
    public static final int RADIAL_LABEL_RADIUS = 166;
    public static final int STATS_LEFT = 46;
    public static final int STATS_TOP = 196;
    public static final int STATS_WIDTH = 164;
    public static final int SPEC_LEFT = 1020;
    public static final int SPEC_TOP = 198;
    public static final int SPEC_WIDTH = 214;
    public static final int SPEC_CARDS_TOP = 246;
    public static final int SPEC_CARD_HEIGHT = 76;
    public static final int SPEC_CARD_STEP = 88;

    public static Rect specCard(int index) {
        return new Rect(SPEC_LEFT, SPEC_CARDS_TOP + index * SPEC_CARD_STEP, SPEC_WIDTH, SPEC_CARD_HEIGHT);
    }

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public int centerX() { return x + width / 2; }
        public int centerY() { return y + height / 2; }
        public boolean contains(double px, double py) { return px >= x && px < x + width && py >= y && py < y + height; }
    }

    public record RadialPoint(float x, float y, float angleDeg) {
        public boolean contains(double px, double py, float radius) {
            return Math.hypot(px - x, py - y) <= radius;
        }
        public Rect bounds(int radius) {
            return new Rect(Math.round(x - radius), Math.round(y - radius), radius * 2, radius * 2);
        }
    }

    private WorkshopLayout() { }

    public static RadialPoint radialNode(Branch branch, int branches, int tier, int choice, boolean fork) {
        float angle = nodeAngle(branch, tier, choice, fork);
        int radius = tier == 3 && fork && choice == 1 ? RADIAL_OUTER_RADIUS : RADIAL_INNER_RADIUS;
        double rad = Math.toRadians(angle);
        return new RadialPoint(
                RADIAL_CENTER_X + radius * (float) Math.cos(rad),
                RADIAL_CENTER_Y + radius * (float) Math.sin(rad),
                angle);
    }

    public static RadialPoint branchLabelPoint(Branch branch, int branches) {
        float angle = switch (branch) {
            case BALLISTICS -> 220F;
            case MUTANTS -> 141F;
            case ANOMALY -> 320F;
            case UTILITY -> 39F;
        };
        double rad = Math.toRadians(angle);
        return new RadialPoint(
                RADIAL_CENTER_X + RADIAL_LABEL_RADIUS * (float) Math.cos(rad),
                RADIAL_CENTER_Y + RADIAL_LABEL_RADIUS * (float) Math.sin(rad),
                angle);
    }

    public static float arcStart(Branch branch, int branches) {
        return switch (branch) {
            case BALLISTICS -> 198F;
            case MUTANTS -> 116F;
            case ANOMALY -> 294F;
            case UTILITY -> 18F;
        };
    }

    public static float arcEnd(Branch branch, int branches, boolean fork) {
        return switch (branch) {
            case BALLISTICS -> 246F;
            case MUTANTS -> 162F;
            case ANOMALY -> 342F;
            case UTILITY -> 64F;
        };
    }

    private static float nodeAngle(Branch branch, int tier, int choice, boolean fork) {
        return switch (branch) {
            case BALLISTICS -> switch (tier) {
                case 1 -> 198F;
                case 2 -> 222F;
                default -> fork && choice == 1 ? 218F : 246F;
            };
            case ANOMALY -> switch (tier) {
                case 1 -> 342F;
                case 2 -> 318F;
                default -> fork && choice == 1 ? 322F : 294F;
            };
            case MUTANTS -> switch (tier) {
                case 1 -> 162F;
                case 2 -> 139F;
                default -> fork && choice == 1 ? 143F : 116F;
            };
            case UTILITY -> switch (tier) {
                case 1 -> 18F;
                case 2 -> 41F;
                default -> fork && choice == 1 ? 37F : 64F;
            };
        };
    }

    public static final Rect HEADER = new Rect(20, 20, 1240, 59);
    public static final Rect FOOTER = new Rect(20, 632, 1240, 68);
    public static final Rect ARMOR_TAB = new Rect(422, 24, 136, 54);
    public static final Rect GUN_TAB = new Rect(570, 24, 136, 54);
    public static final Rect STORAGE_TAB = new Rect(718, 24, 152, 54);
    public static final Rect INSTALL = new Rect(1071, 647, 173, 38);
    public static final Rect REPAIR = new Rect(RADIAL_CENTER_X - 66, 566, 132, 26);
    public static final Rect CLOSE = new Rect(36, 647, 130, 38);
}
