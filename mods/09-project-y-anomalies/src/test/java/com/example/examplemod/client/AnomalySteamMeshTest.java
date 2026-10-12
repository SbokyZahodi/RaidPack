package com.example.examplemod.client;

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
                Recorder burst = new Recorder();
                AnomalySteamMesh.burst(burst, new Matrix4f(), camera, .5F, 918);
                require(burst.count <= 35 * 4 && burst.count % 4 == 0, "unbounded discharge mesh");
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
        System.out.println("Steam mesh: camera poles, finite vertices, terrain support, quad budget and clock wrap passed (no game started).");
    }

    private static final class Recorder implements VertexConsumer {
        int count;
        final double[] y = new double[54 * 4];
        @Override public VertexConsumer vertex(double x, double y, double z) {
            require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z), "invalid cloud vertex");
            require(Math.abs(x) < 2 && Math.abs(y) < 3 && Math.abs(z) < 2, "cloud escaped field");
            this.y[count] = y;
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            require(a >= 0 && a <= 65, "opaque smoke blob returned");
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
