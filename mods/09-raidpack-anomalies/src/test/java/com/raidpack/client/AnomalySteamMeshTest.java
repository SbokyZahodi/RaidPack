package com.raidpack.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Offline mesh checks: degenerate camera directions, bounds, terrain and day-clock wrap. */
public final class AnomalySteamMeshTest {
    public static void main(String[] args) {
        for (Vec3 camera : new Vec3[]{new Vec3(5, 1, 0), new Vec3(-5, 1, 0),
                new Vec3(0, 8, 0), new Vec3(0, -8, 0), Vec3.ZERO}) {
            for (double time : new double[]{0, .1, 119.99, 120, 23999.9, 24000}) {
                Recorder base = new Recorder(), raised = new Recorder();
                AnomalySteamMesh.idle(base, new Matrix4f(), camera, time, 918, 1, (x, z) -> 0);
                // Translating terrain and camera together must translate every condensation vertex.
                AnomalySteamMesh.idle(raised, new Matrix4f(), camera.add(0, .3, 0), time, 918, 1, (x, z) -> .3);
                require(base.count > 0 && base.count <= 54 * 4 && base.count % 4 == 0, "unbounded idle mesh");
                require(base.count == raised.count, "terrain changed wisp count");
                for (int i = 0; i < base.count; i++) {
                    require(Math.abs(raised.y[i] - base.y[i] - .3) < 1e-5, "wisps lost local terrain support");
                }
                Recorder acid = new Recorder(), acidRaised = new Recorder(), wrapped = new Recorder();
                AnomalySteamMesh.kissel(acid, new Matrix4f(), camera, time, 918, 1, (x, z) -> 0);
                AnomalySteamMesh.kissel(acidRaised, new Matrix4f(), camera.add(0, .3, 0),
                        time, 918, 1, (x, z) -> .3);
                AnomalySteamMesh.kissel(wrapped, new Matrix4f(), camera, time + 24000, 918, 1, (x, z) -> 0);
                require(acid.count > 0 && acid.count <= 18 * 4 && acid.count % 4 == 0,
                        "unbounded acid vapor mesh");
                require(acid.count == acidRaised.count && acid.count == wrapped.count,
                        "acid wisps changed across terrain or clock wrap");
                for (int i = 0; i < acid.count; i++) {
                    require(acid.y[i] >= 0 && acid.y[i] < .31, "acid vapor escaped low pool layer");
                    require(Math.abs(acidRaised.y[i] - acid.y[i] - .3) < 1e-5,
                            "acid vapor lost terrain support");
                    require(Math.abs(acid.x[i] - wrapped.x[i]) < 1e-5
                                    && Math.abs(acid.y[i] - wrapped.y[i]) < 1e-5
                                    && Math.abs(acid.z[i] - wrapped.z[i]) < 1e-5,
                            "acid vapor jumps at day-clock wrap");
                    // Floating-point cycle error can cross an integer alpha boundary (1/255).
                    require(acid.alpha[i] <= 44 && Math.abs(acid.alpha[i] - wrapped.alpha[i]) <= 1,
                            "acid vapor opacity exceeds budget or jumps at clock wrap");
                }
                Recorder burst = new Recorder();
                AnomalySteamMesh.burst(burst, new Matrix4f(), camera, .5F, 918);
                require(burst.count <= 35 * 4 && burst.count % 4 == 0, "unbounded discharge mesh");
                Recorder zharka = new Recorder(), zharkaRaised = new Recorder(), zharkaWrapped = new Recorder();
                AnomalySteamMesh.zharkaIdle(zharka, new Matrix4f(), camera, time, 918, 1, (x, z) -> 0);
                AnomalySteamMesh.zharkaIdle(zharkaRaised, new Matrix4f(), camera.add(0, .3, 0),
                        time, 918, 1, (x, z) -> .3);
                AnomalySteamMesh.zharkaIdle(zharkaWrapped, new Matrix4f(), camera, time + 24000, 918, 1, (x, z) -> 0);
                require(zharka.count > 0 && zharka.count <= 6 * 4 && zharka.count % 4 == 0,
                        "unbounded burner smoke mesh");
                require(zharka.count == zharkaRaised.count && zharka.count == zharkaWrapped.count,
                        "burner smoke changed across terrain or clock wrap");
                for (int i = 0; i < zharka.count; i++) {
                    require(Math.abs(zharkaRaised.y[i] - zharka.y[i] - .3) < 1e-5,
                            "burner smoke lost terrain support");
                    require(Math.abs(zharka.x[i] - zharkaWrapped.x[i]) < 1e-5
                                    && Math.abs(zharka.y[i] - zharkaWrapped.y[i]) < 1e-5
                                    && Math.abs(zharka.z[i] - zharkaWrapped.z[i]) < 1e-5,
                            "burner smoke jumps at day-clock wrap");
                    require(zharka.alpha[i] <= 28 && Math.abs(zharka.alpha[i] - zharkaWrapped.alpha[i]) <= 1,
                            "burner smoke opacity exceeds budget or jumps at clock wrap");
                }
                Recorder zharkaBurst = new Recorder();
                AnomalySteamMesh.zharkaBurst(zharkaBurst, new Matrix4f(), camera, .5F, 918);
                require(zharkaBurst.count > 0 && zharkaBurst.count <= 10 * 4 && zharkaBurst.count % 4 == 0,
                        "unbounded burner burst smoke mesh");
            }
        }
        for (int vent = 0; vent < 5; vent++) {
            for (int wisp = 0; wisp < 9; wisp++) {
                require(Math.abs(AnomalySteamMesh.cycle(.25, vent, wisp)
                        - AnomalySteamMesh.cycle(24000.25, vent, wisp)) < 1e-10, "day-clock seam");
            }
        }
        Recorder invisible = new Recorder();
        AnomalySteamMesh.idle(invisible, new Matrix4f(), Vec3.ZERO, 10, 918, 0, (x, z) -> 0);
        require(invisible.count == 0, "fully faded field submits cloud geometry");
        AnomalySteamMesh.kissel(invisible, new Matrix4f(), Vec3.ZERO, 10, 918, 0, (x, z) -> 0);
        require(invisible.count == 0, "fully faded acid submits vapor geometry");
        AnomalySteamMesh.zharkaIdle(invisible, new Matrix4f(), Vec3.ZERO, 10, 918, 0, (x, z) -> 0);
        require(invisible.count == 0, "fully faded burner submits smoke geometry");
        AnomalySteamMesh.zharkaBurst(invisible, new Matrix4f(), Vec3.ZERO, 0.0F, 918);
        AnomalySteamMesh.zharkaBurst(invisible, new Matrix4f(), Vec3.ZERO, 1.0F, 918);
        require(invisible.count == 0, "inactive burner burst submits smoke geometry");
        System.out.println("Steam/acid vapor: camera poles, finite vertices, low acid layer, opacity, terrain, quad budget and clock wrap passed (no game started).");
    }

    private static final class Recorder implements VertexConsumer {
        int count;
        final double[] y = new double[54 * 4];
        final double[] x = new double[54 * 4], z = new double[54 * 4];
        final int[] alpha = new int[54 * 4];
        @Override public VertexConsumer vertex(double x, double y, double z) {
            require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z), "invalid cloud vertex");
            require(Math.abs(x) < 2 && Math.abs(y) < 3 && Math.abs(z) < 2, "cloud escaped field");
            this.y[count] = y;
            this.x[count] = x;
            this.z[count] = z;
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            require(a >= 0 && a <= 65, "opaque smoke blob returned");
            alpha[count] = a;
            return this;
        }
        @Override public VertexConsumer uv(float u, float v) {
            require(Float.isFinite(u) && v >= 0 && v <= 1 && u >= 0 && u <= 109, "invalid vapor shader coordinates");
            return this;
        }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void endVertex() { count++; }
        @Override public void defaultColor(int r, int g, int b, int a) { }
        @Override public void unsetDefaultColor() { }
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
