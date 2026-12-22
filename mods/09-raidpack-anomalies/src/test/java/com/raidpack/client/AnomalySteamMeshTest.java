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
        AnomalyRadiationMesh.emitAsh(invisible, new Matrix4f(), 10, 918, 0.0F, 14.0F, true, (x, z) -> 0);
        AnomalyRadiationMesh.emitIonization(invisible, new Matrix4f(), Vec3.ZERO, 10, 918, 0.0F, 14.0F, true, (x, z) -> 0);
        AnomalyRadiationMesh.emitAsh(invisible, new Matrix4f(), 10, 918, 1.0F, 14.0F, true, (x, z) -> Double.NaN);
        AnomalyRadiationMesh.emitIonization(invisible, new Matrix4f(), Vec3.ZERO, 10, 918, 1.0F, 14.0F, true, (x, z) -> Double.NaN);
        require(invisible.count == 0, "inactive burner burst, faded radiation, or roof-blocked pocket submits geometry");
        testRadiationField();
        System.out.println("Steam/acid vapor & radiation ash/ionization: camera poles, finite vertices, palette, roof skip, terrain, quad budget and clock wrap passed (no game started).");
    }

    private static void testRadiationField() {
        for (Vec3 camera : new Vec3[]{new Vec3(18, 2, 0), new Vec3(0, 12, 0), Vec3.ZERO}) {
            for (double time : new double[]{0, 120.5, 23999.5}) {
                WideRecorder ash1 = new WideRecorder(84, false), ash2 = new WideRecorder(84, false),
                        ash2Raised = new WideRecorder(84, false), ash2Wrapped = new WideRecorder(84, false);
                AnomalyRadiationMesh.emitAsh(ash1, new Matrix4f(), time, 421L, 1.0F, 16.0F, false, (x, z) -> 0);
                AnomalyRadiationMesh.emitAsh(ash2, new Matrix4f(), time, 421L, 1.0F, 16.0F, true, (x, z) -> 0);
                AnomalyRadiationMesh.emitAsh(ash2Raised, new Matrix4f(), time, 421L, 1.0F, 16.0F, true, (x, z) -> 1.5);
                AnomalyRadiationMesh.emitAsh(ash2Wrapped, new Matrix4f(), time + 24000.0,
                        421L, 1.0F, 16.0F, true, (x, z) -> 0);
                require(ash1.count > 0 && ash1.count <= 52 * 4 && ash1.count % 4 == 0,
                        "T1 radiation ash exceeded 52-quad budget: " + ash1.count);
                require(ash2.count > ash1.count && ash2.count <= 78 * 4 && ash2.count % 4 == 0,
                        "T2 radiation ash exceeded 78-quad budget: " + ash2.count);
                require(ash2.count == ash2Raised.count && ash2.count == ash2Wrapped.count,
                        "Radiation ash count changed across terrain or day-clock wrap");
                for (int i = 0; i < ash2.count; i++) {
                    require(Math.abs(ash2Raised.y[i] - ash2.y[i] - 1.5) < 1e-4,
                            "Radiation ash lost terrain support");
                    require(Math.abs(ash2.x[i] - ash2Wrapped.x[i]) < 1e-4
                                    && Math.abs(ash2.y[i] - ash2Wrapped.y[i]) < 1e-4
                                    && Math.abs(ash2.z[i] - ash2Wrapped.z[i]) < 1e-4,
                            "Radiation ash jumped at day-clock wrap");
                    require(ash2.alpha[i] <= 148 && Math.abs(ash2.alpha[i] - ash2Wrapped.alpha[i]) <= 1,
                            "Radiation ash opacity exceeded budget or jumped at wrap");
                }

                WideRecorder ion1 = new WideRecorder(48, true), ion2 = new WideRecorder(48, true),
                        ion2Raised = new WideRecorder(48, true), ion2Wrapped = new WideRecorder(48, true);
                AnomalyRadiationMesh.emitIonization(ion1, new Matrix4f(), camera, time, 421L, 1.0F, 16.0F, false, (x, z) -> 0);
                AnomalyRadiationMesh.emitIonization(ion2, new Matrix4f(), camera, time, 421L, 1.0F, 16.0F, true, (x, z) -> 0);
                AnomalyRadiationMesh.emitIonization(ion2Raised, new Matrix4f(), camera.add(0, 1.5, 0),
                        time, 421L, 1.0F, 16.0F, true, (x, z) -> 1.5);
                AnomalyRadiationMesh.emitIonization(ion2Wrapped, new Matrix4f(), camera, time + 24000.0,
                        421L, 1.0F, 16.0F, true, (x, z) -> 0);
                require(ion1.count <= 28 * 4 && ion1.count % 4 == 0,
                        "T1 ionization exceeded 28-quad budget: " + ion1.count);
                require(ion2.count <= 44 * 4 && ion2.count % 4 == 0,
                        "T2 ionization exceeded 44-quad budget: " + ion2.count);
                require(ion2.count == ion2Raised.count && ion2.count == ion2Wrapped.count,
                        "Ionization count changed across terrain or day-clock wrap");
                for (int i = 0; i < ion2.count; i++) {
                    require(Math.abs(ion2Raised.y[i] - ion2.y[i] - 1.5) < 1e-4,
                            "Ionization lost terrain support");
                    require(Math.abs(ion2.x[i] - ion2Wrapped.x[i]) < 1e-4
                                    && Math.abs(ion2.y[i] - ion2Wrapped.y[i]) < 1e-4
                                    && Math.abs(ion2.z[i] - ion2Wrapped.z[i]) < 1e-4,
                            "Ionization jumped at day-clock wrap");
                    require(ion2.alpha[i] <= 210 && Math.abs(ion2.alpha[i] - ion2Wrapped.alpha[i]) <= 1,
                            "Ionization opacity exceeded budget or jumped at wrap");
                }
            }
        }
        // Ionization flashes must be sparse over time (not permanently glowing fireflies), yet present.
        int ionSamples = 0;
        int maxConcurrentQuads = 0;
        for (int t = 0; t < 200; t += 5) {
            WideRecorder probe = new WideRecorder(48, true);
            AnomalyRadiationMesh.emitIonization(probe, new Matrix4f(), new Vec3(14, 2, 0),
                    t, 421L, 1.0F, 16.0F, true, (x, z) -> 0);
            int quads = probe.count / 4;
            ionSamples += quads;
            if (quads > maxConcurrentQuads) maxConcurrentQuads = quads;
        }
        require(ionSamples > 0, "Ionization flashes never appeared across 200 ticks");
        require(maxConcurrentQuads <= 18, "Ionization flashes are too dense at once: " + maxConcurrentQuads);

        // Partial roof/structure mask (x > 0 blocked) must skip particles over blocked cells.
        WideRecorder halfAsh = new WideRecorder(84, false);
        AnomalyRadiationMesh.emitAsh(halfAsh, new Matrix4f(), 50.0, 421L, 1.0F, 16.0F, true,
                (x, z) -> x > 0.0 ? Double.NaN : 0.0);
        require(halfAsh.count > 0 && halfAsh.count < 78 * 4,
                "Partial roof mask must skip blocked ash cells while drawing open ones");
    }

    private static final class WideRecorder implements VertexConsumer {
        int count;
        final boolean ionization;
        final double[] x, y, z;
        final int[] alpha;

        WideRecorder(int maxQuads, boolean ionization) {
            this.ionization = ionization;
            this.x = new double[maxQuads * 4];
            this.y = new double[maxQuads * 4];
            this.z = new double[maxQuads * 4];
            this.alpha = new int[maxQuads * 4];
        }

        @Override public VertexConsumer vertex(double x, double y, double z) {
            require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z), "invalid radiation vertex");
            this.x[count] = x;
            this.y[count] = y;
            this.z[count] = z;
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            if (ionization) {
                require(a >= 0 && a <= 210, "opaque ionization vertex");
                require(b >= g && g >= r, "ionization flash must stay cold blue-white, not green");
            } else {
                require(a >= 0 && a <= 148, "opaque ash vertex");
                require(Math.abs(r - g) <= 8 && Math.abs(g - b) <= 10, "ash must stay neutral grey, not green");
            }
            this.alpha[count] = a;
            return this;
        }
        @Override public VertexConsumer uv(float u, float v) {
            require(Float.isFinite(u) && u >= 4.0F && u <= 5.0F && v >= 0 && v <= 1,
                    "radiation particle UV must stay in shard/orb [4, 5] range");
            return this;
        }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void endVertex() { count++; }
        @Override public void defaultColor(int r, int g, int b, int a) { }
        @Override public void unsetDefaultColor() { }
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
