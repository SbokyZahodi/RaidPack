package com.example.examplemod.content;

/** Native cone checks without a Minecraft world or render context. */
public final class WeaponFlashlightBeamTest {
    public static void main(String[] args) {
        for (double[] look : new double[][] {{0, 0, 1}, {0, 1, 0}, {0, -1, 0}, {-3, 2, 8}, {1e-8, 1, 1e-8}}) {
            var rays = WeaponFlashlightBeam.rays(look[0], look[1], look[2]);
            require(rays.length == 9, "bounded cone ray count");
            var centre = rays[0];
            for (var ray : rays) {
                double norm = ray.x() * ray.x() + ray.y() * ray.y() + ray.z() * ray.z();
                require(Double.isFinite(norm) && Math.abs(norm - 1) < .000001, "finite unit direction including camera poles");
                double dot = centre.x() * ray.x() + centre.y() * ray.y() + centre.z() * ray.z();
                require(dot >= Math.cos(Math.toRadians(12.01)), "all rays stay in the beam cone");
            }
            require(rays.length + 3 <= WeaponFlashlightBeam.MAX_SOURCES_PER_PLAYER, "centre fill plus edge sources fit the cap");
        }
        require(WeaponFlashlightBeam.rays(0, 0, 0).length == 0, "invalid zero aim has no work");
        require(WeaponFlashlightBeam.rays(Double.NaN, 1, 0).length == 0, "non-finite aim has no work");
        int previous = 15;
        for (int distance = 0; distance <= 18; distance++) {
            int brightness = WeaponFlashlightBeam.brightness(distance);
            require(brightness >= 0 && brightness <= 15 && brightness <= previous, "bounded native light falls off with distance");
            previous = brightness;
        }
        require(WeaponFlashlightBeam.LIFETIME_TICKS > WeaponFlashlightBeam.UPDATE_TICKS, "lease survives refresh cadence");
        System.out.println("Native flashlight cone: poles, ray/source caps, finite aim, falloff and lease cadence passed (no game started).");
    }
    private static void require(boolean result, String message) { if (!result) throw new AssertionError(message); }
}
