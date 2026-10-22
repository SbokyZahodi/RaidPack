package com.example.examplemod.client.watch;

/** Wrist cross-section in the same player-space coordinates as the rendered armor mesh. */
public record ArmorWristMount(float x, float y, float z, float halfWidth, float halfDepth) {
    public static final float WRIST_Y = 10F / 16F;
    // Covers the whole compact case and strap, not just a single line through a tapered sleeve.
    public static final float HALF_HEIGHT = .055F;
    public static final float STRAP_THICKNESS = .016F;
    public static final float CLEARANCE = .004F;

    /** Clip triangles to the wrist band, excluding unrelated wide shoulder/elbow geometry. */
    public static ArmorWristMount fit(float[] triangles) {
        if (triangles.length % 9 != 0) throw new IllegalArgumentException("Expected armor triangles");
        for (float value : triangles) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite armor vertex");
        Bounds bounds = new Bounds();
        float low = WRIST_Y - HALF_HEIGHT, high = WRIST_Y + HALF_HEIGHT;
        for (int triangle = 0; triangle < triangles.length; triangle += 9) {
            for (int corner = 0; corner < 3; corner++) {
                int a = triangle + corner * 3;
                int b = triangle + (corner + 1) % 3 * 3;
                float y = triangles[a + 1];
                if (y >= low && y <= high) bounds.add(triangles[a], triangles[a + 2]);
                intersect(triangles, a, b, low, bounds);
                intersect(triangles, a, b, high, bounds);
            }
        }
        if (!(bounds.maxX > bounds.minX && bounds.maxZ > bounds.minZ)) return null;
        float padding = CLEARANCE + STRAP_THICKNESS;
        return new ArmorWristMount((bounds.minX + bounds.maxX) * .5F, WRIST_Y,
                (bounds.minZ + bounds.maxZ) * .5F, (bounds.maxX - bounds.minX) * .5F + padding,
                (bounds.maxZ - bounds.minZ) * .5F + padding);
    }

    private static void intersect(float[] vertices, int a, int b, float plane, Bounds bounds) {
        float ay = vertices[a + 1], by = vertices[b + 1];
        if (!(ay < plane && by > plane || ay > plane && by < plane)) return;
        float t = (plane - ay) / (by - ay);
        bounds.add(vertices[a] + (vertices[b] - vertices[a]) * t,
                vertices[a + 2] + (vertices[b + 2] - vertices[a + 2]) * t);
    }

    private static final class Bounds {
        float minX = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        void add(float x, float z) {
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
    }
}
