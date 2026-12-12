package com.raidpack.client;

/** Projection math only: no game, UI, GLFW or OpenGL is started. */
public final class PdaMapViewportTest {
    public static void main(String[] args) {
        PdaMapViewport map = new PdaMapViewport();
        map.centerOn(-123.5, -456.25);
        near(map.worldX(map.offsetX(-90.5)), -90.5, "X projection round trip");
        near(map.worldZ(map.offsetZ(-400.25)), -400.25, "Z projection round trip");
        double anchorX = map.worldX(170), anchorZ = map.worldZ(-60);
        map.zoom(2, 170, -60);
        near(map.worldX(170), anchorX, "Zoom keeps the pointer X location");
        near(map.worldZ(-60), anchorZ, "Zoom keeps the pointer Z location");
        double oldX = map.centerX(), oldZ = map.centerZ(), scale = map.scale();
        map.pan(30, -20);
        near(map.centerX(), oldX - 30 / scale, "Dragging moves terrain with the pointer on X");
        near(map.centerZ(), oldZ + 20 / scale, "Dragging moves terrain with the pointer on Z");
        map.zoom(-100, 0, 0);
        near(map.scale(), .25, "Minimum zoom bounds texture allocation");
        require(!map.canZoomOut() && map.canZoomIn(), "Minimum zoom disables zoom-out and keeps zoom-in");
        for (double x : new double[]{-5000, -16, -.01, 0, 15.99, 4000}) {
            map.centerOn(x, x);
            require(map.minChunkX(778) * 16 <= map.worldX(-389), "Negative X chunk coverage");
            require((map.maxChunkX(778) + 1) * 16 >= map.worldX(389), "Positive X chunk coverage");
            require(map.minChunkZ(302) * 16 <= map.worldZ(-151), "Negative Z chunk coverage");
            require((map.maxChunkZ(302) + 1) * 16 >= map.worldZ(151), "Positive Z chunk coverage");
            require((map.maxChunkX(778) - map.minChunkX(778) + 1) * 16 <= 3200,
                    "The largest requested image stays bounded");
        }
        map.zoom(100, 50, 60);
        near(map.scale(), 4, "Maximum zoom");
        require(map.canZoomOut() && !map.canZoomIn(), "Maximum zoom disables zoom-in and keeps zoom-out");
        double x = map.worldX(50), z = map.worldZ(60);
        map.zoom(100, 50, 60);
        near(map.worldX(50), x, "Clamped zoom does not drift on X");
        near(map.worldZ(60), z, "Clamped zoom does not drift on Z");
        require("M".equals(PdaClient.formatKeySym(org.lwjgl.glfw.GLFW.GLFW_KEY_M)),
                "Map hotkey formats as Latin M regardless of OS layout");
        require("P".equals(PdaClient.formatKeySym(org.lwjgl.glfw.GLFW.GLFW_KEY_P)),
                "PDA hotkey formats as Latin P regardless of OS layout");
        require("F8".equals(PdaClient.formatKeySym(org.lwjgl.glfw.GLFW.GLFW_KEY_F8)),
                "Function keys format cleanly");
        require("Tab".equals(PdaClient.formatKeySym(org.lwjgl.glfw.GLFW.GLFW_KEY_TAB)),
                "Tab key formats cleanly");
        System.out.println("PDA map projection, zoom limits and layout-independent key hints passed.");
    }

    private static void near(double actual, double expected, String message) {
        require(Math.abs(actual - expected) < .0001, message + ": " + actual + " != " + expected);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
