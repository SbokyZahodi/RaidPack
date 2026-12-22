package com.raidpack.anomalies;

import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Offline collision fixtures; never starts a world, client or game test server. */
public final class AnomalyGroundTest {
    public static void main(String[] args) {
        near(AnomalyGround.columnTop(Shapes.block(), 0.5, 0.5), 1, "full cube");
        near(AnomalyGround.columnTop(Shapes.box(0, 0, 0, 1, .5, 1), .2, .9), .5, "slab");
        require(!Double.isFinite(AnomalyGround.columnTop(Shapes.empty(), .5, .5)), "empty collision");
        VoxelShape narrow = Shapes.box(0, 0, 0, .25, .9, 1);
        require(!Double.isFinite(AnomalyGround.columnTop(narrow, .8, .5)), "missing column must not use shape maximum");
        for (int direction = 0; direction < 4; direction++) {
            VoxelShape slope = Shapes.empty();
            for (int i = 0; i < 16; i++) {
                double low = i / 16.0, high = (i + 1) / 16.0;
                double height = (direction % 2 == 0 ? i + 1 : 16 - i) / 16.0;
                slope = Shapes.or(slope, direction < 2
                        ? Shapes.box(low, 0, 0, high, height, 1)
                        : Shapes.box(0, 0, low, 1, height, high));
            }
            VoxelShape shape = slope;
            for (int i = 0; i < 16; i++) {
                double local = (i + .5) / 16.0;
                double x = direction < 2 ? local : .5, z = direction < 2 ? .5 : local;
                double expected = 63 + (direction % 2 == 0 ? i + 1 : 16 - i) / 16.0;
                double ground = AnomalyGround.surface(x, z, 64, y -> y == 63 ? shape : Shapes.empty());
                near(ground, expected, "rotated stair-step slope");
                require(AnomalyContact.vertical(ground, ground + 1.8, ground, .35), "standing feet on slope");
                require(!AnomalyContact.vertical(ground + 1, ground + 2.8, ground, .35), "jump over low pool");
                require(!AnomalyContact.vertical(ground - 2, ground - .2, ground, 3), "floor below field");
            }
        }
        near(AnomalyGround.surface(.5, .5, 64, y -> y == 63 || y == 64 ? Shapes.block() : Shapes.empty()),
                65, "buried tops must not hide raised terrain");
        near(AnomalyGround.surface(.5, .5, 64, y -> y == 63 || y == 68 ? Shapes.block() : Shapes.empty()),
                64, "local floor wins over roof");
        require(AnomalyContact.horizontal(4.6, 0, 0, 0, 5, 1, .95), "long field axis");
        require(!AnomalyContact.horizontal(0, 1.1, 0, 0, 5, 1, .95), "short axis must not become circle");
        require(!AnomalyContact.horizontal(4.5, .9, 0, 0, 5, 1, .95), "outside ellipse corner");
        require(AnomalyGround.descendBelowCanopy(72, -64, y -> y <= 71) == 72,
                "open terrain must stay on top surface");
        require(AnomalyGround.descendBelowCanopy(84, -64, y -> y <= 67) == 68,
                "tree canopy must step down to terrain surface");
        require(AnomalyGround.descendBelowCanopy(80, -64, y -> false) == -64,
                "empty column must fall back to min build height");
        require(AnomalyGround.descendOpenGround(82, 64, -64, y -> y <= 70 ? 1 : 0) == 71,
                "open ground beneath tree pass-through must resolve to ground surface");
        require(AnomalyGround.descendOpenGround(82, 64, -64, y -> (y == 74 || y <= 70) ? 1 : 0) == Integer.MIN_VALUE,
                "bus-stop roof with air underneath must be rejected");
        require(AnomalyGround.descendOpenGround(82, 64, -64, y -> y == 68 ? 2 : (y < 68 ? 1 : 0)) == Integer.MIN_VALUE,
                "fluid surface must be rejected for open radiation ground");
        require(AnomalyGround.descendOpenGround(82, 72, -64, y -> y <= 65 ? 1 : 0) == Integer.MIN_VALUE,
                "ground far below vertical slice must be rejected");
        System.out.println("AnomalyGroundTest: slabs, four slope directions, raised ground, roofs, canopy descent, open ground slice, ellipse and contact height passed");
    }

    private static void near(double actual, double expected, String message) {
        require(Math.abs(actual - expected) < 1e-6, message + ": " + actual + " != " + expected);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
