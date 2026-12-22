package com.raidpack.client;

/** North-up map projection in display pixels; independent of Minecraft and the renderer. */
public final class PdaMapViewport {
    public static final double MIN_SCALE = 0.25;
    public static final double MAX_SCALE = 4.0;
    private double centerX;
    private double centerZ;
    private double scale = 0.75;

    public double scale() { return scale; }
    public double centerX() { return centerX; }
    public double centerZ() { return centerZ; }
    public boolean canZoomIn() { return scale < MAX_SCALE - 1e-6; }
    public boolean canZoomOut() { return scale > MIN_SCALE + 1e-6; }

    public void centerOn(double x, double z) {
        centerX = x;
        centerZ = z;
    }

    public double worldX(double offset) { return centerX + offset / scale; }
    public double worldZ(double offset) { return centerZ + offset / scale; }
    public float offsetX(double x) { return (float) ((x - centerX) * scale); }
    public float offsetZ(double z) { return (float) ((z - centerZ) * scale); }

    public void pan(double dx, double dy) {
        centerX -= dx / scale;
        centerZ -= dy / scale;
    }

    public void clamp(double minX, double maxX, double minZ, double maxZ) {
        if (minX <= maxX) {
            centerX = Math.max(minX, Math.min(maxX, centerX));
        }
        if (minZ <= maxZ) {
            centerZ = Math.max(minZ, Math.min(maxZ, centerZ));
        }
    }

    /** Keep the location under the pointer fixed while changing zoom. */
    public void zoom(double steps, double anchorX, double anchorY) {
        double x = worldX(anchorX), z = worldZ(anchorY);
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * Math.pow(1.4, steps)));
        centerX = x - anchorX / scale;
        centerZ = z - anchorY / scale;
    }

    public int minChunkX(int width) { return chunk(worldX(-width * .5)) - 2; }
    public int minChunkZ(int height) { return chunk(worldZ(-height * .5)) - 2; }
    public int maxChunkX(int width) { return chunk(worldX(width * .5)) + 2; }
    public int maxChunkZ(int height) { return chunk(worldZ(height * .5)) + 2; }

    private static int chunk(double coordinate) { return (int) Math.floor(coordinate / 16); }
}
