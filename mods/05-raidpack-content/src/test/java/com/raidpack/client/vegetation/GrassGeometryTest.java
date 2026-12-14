package com.raidpack.client.vegetation;

import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.region.ZoneRegion;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.shaders.BlendMode;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Verifies the physical leaf/wind contracts without Minecraft or an OpenGL context. */
public final class GrassGeometryTest {
    private record Point(float x, float y, float z, float t, float height, float nx, float ny, float nz) { }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.00002; }

    private static JsonObject shaderResource(String path) {
        try (InputStream stream = GrassGeometryTest.class.getResourceAsStream(path)) {
            require(stream != null, "Missing shader resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException exception) {
            throw new AssertionError("Cannot read shader resource: " + path, exception);
        }
    }

    /** The vignette configures multiplication before applying position_tex.
     * Its shader must equal the cached grass BlendMode so apply() keeps that
     * multiplication instead of drawing the black vignette with alpha blending.
     * Parsing/equality needs no OpenGL context; never call BlendMode.apply here. */
    private static void vignetteBlendRegression() {
        BlendMode grass = ShaderInstance.parseBlendNode(shaderResource(
                "/assets/raidpack/shaders/core/grass_wind.json").getAsJsonObject("blend"));
        BlendMode gui = ShaderInstance.parseBlendNode(shaderResource(
                "/assets/minecraft/shaders/core/position_tex.json").getAsJsonObject("blend"));
        require(gui.equals(grass), "Grass blend cache would override vanilla vignette multiplication");
        BlendMode oldPremultiplied = ShaderInstance.parseBlendNode(JsonParser.parseString(
                "{\"func\":\"add\",\"srcrgb\":\"one\",\"dstrgb\":\"1-srcalpha\","
                        + "\"srcalpha\":\"one\",\"dstalpha\":\"1-srcalpha\"}").getAsJsonObject());
        require(!gui.equals(oldPremultiplied), "Regression probe must detect the old incompatible mode");
    }

    private static List<Point> leaf(long seed, float height, int segments, float min, float max) {
        List<Point> points = new ArrayList<>();
        GrassGeometry.bladeClipped((x, y, z, t, h, nx, ny, nz, shade, dry) ->
                points.add(new Point(x, y, z, t, h, nx, ny, nz)), seed, 0.3f, 0, 0.7f, height, segments, min, max);
        return points;
    }

    private static void meshBoundsRegression() {
        GrassMeshBounds bounds = new GrassMeshBounds();
        var empty = bounds.box(-128, -64, 256);
        require(Double.isFinite(empty.minY + empty.maxY), "Empty mesh bounds must be finite");
        bounds.root(12);
        bounds.root(52);
        var stacked = bounds.box(-128, -64, 256);
        require(stacked.minY <= -52 && stacked.maxY >= -10, "Bounds lost a stacked grass surface");
        bounds.clear();
        bounds.root(5);
        var box = bounds.box(-128, -64, 256);
        require(box.maxY - box.minY == 4, "Recycled job retained the previous height window");
        // Probe all LODs, the tallest blades, tile edges (including far 16x16 edges),
        // heavy rain, peak blowout hurricane, and maximum player pressure.
        double[][] states = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
        for (int i = 0; i < 500; i++) {
            long seed = GrassGeometry.seed(i, 71, -i);
            float height = GrassGeometry.height(seed, i % 3);
            float x = i % 2 == 0 ? 0 : NaturalGrassRenderer.TILE_SIZE;
            float z = i % 3 == 0 ? 0 : NaturalGrassRenderer.TILE_SIZE;
            GrassGeometry.blade((px, py, pz, t, h, nx, ny, nz, shade, dry) -> {
                for (double[] state : states) {
                    for (int time = 0; time < 20; time++) {
                        double[] offset = GrassGeometry.windOffset(x - 128, z + 256, time * 0.7, t, h, state[0], state[1]);
                        double contact = t * t * Math.min(h, .7) * .55;
                        double wx = -128 + px + offset[0];
                        double wy = -64 + py + offset[1] - h * t * t * .16;
                        double wz = 256 + pz + offset[2];
                        require(wx - contact >= box.minX && wx + contact <= box.maxX
                                        && wz - contact >= box.minZ && wz + contact <= box.maxZ
                                        && wy >= box.minY && wy <= box.maxY,
                                "Animated blade escaped frustum bounds");
                        require(wy >= -64 + 5 - 1e-6, "Wind bent blade beneath its root plane");
                    }
                }
            }, seed, x, 5, z, height, 1 + i % 3);
        }
    }

    private static void anomalyMaskRegression() {
        String dimension = "minecraft:overworld";
        BlockPos min = new BlockPos(-2, 64, -2);
        BlockPos max = new BlockPos(2, 66, 2);
        var kissel = new ZoneRegion("az_client_7", "anomaly_kissel", dimension, min, max);
        var movedIndex = new ZoneRegion("az_client_9", "anomaly_kissel", dimension, min, max);
        var lighter = new ZoneRegion("lighter", "anomaly_lighter", dimension, min.offset(8, 0, 0), max.offset(8, 0, 0));
        var nether = new ZoneRegion("nether", "anomaly_lighter", "minecraft:the_nether", min, max);
        var fields = GrassAnomalyMask.footprints(List.of(new AnomalyInstance(kissel, AnomalyType.KISSEL),
                new AnomalyInstance(movedIndex, AnomalyType.KISSEL),
                new AnomalyInstance(lighter, AnomalyType.LIGHTER),
                new AnomalyInstance(kissel, AnomalyType.STEAM),
                new AnomalyInstance(nether, AnomalyType.LIGHTER)), dimension);
        require(fields.size() == 2, "Only distinct Kissel and Lighter footprints in the current dimension affect grass");
        require(GrassAnomalyMask.footprints(List.of(new AnomalyInstance(kissel, AnomalyType.STEAM)), dimension).isEmpty(),
                "Steam must keep its grass");
        require(GrassAnomalyMask.footprints(List.of(new AnomalyInstance(nether, AnomalyType.LIGHTER)), dimension).isEmpty(),
                "A field from another dimension must keep local grass");
        require(fields.stream().anyMatch(field -> GrassAnomalyMask.containsColumn(field, new BlockPos(0, 64, 0))),
                "Kissel must clear its center");
        require(fields.stream().anyMatch(field -> GrassAnomalyMask.containsColumn(field, new BlockPos(8, 64, 0))),
                "Lighter must clear its center");
        require(!GrassAnomalyMask.containsColumn(kissel, min), "Grass must remain outside the elliptical footprint");
        require(GrassAnomalyMask.sameSurface(64.5, 64) && !GrassAnomalyMask.sameSurface(65, 64),
                "A stepped slope may lose grass, while a different floor must keep it");
    }

    public static void main(String[] args) {
        anomalyMaskRegression();
        meshBoundsRegression();
        GrassAtlasLayoutTest.run();
        var windSamplers = shaderResource("/assets/raidpack/shaders/core/grass_wind.json").getAsJsonArray("samplers");
        require(windSamplers.get(0).getAsJsonObject().get("name").getAsString().equals("RootLight")
                && windSamplers.get(1).getAsJsonObject().get("name").getAsString().equals("Sampler2"),
                "GrassDrawBatch requires RootLight on unit 0 and Minecraft lightmap on unit 1");
        for (String shaderPath : new String[]{"/assets/raidpack/shaders/core/grass_wind.json",
                "/assets/raidpack/shaders/core/grass_hysteria.json"}) {
            boolean hasBlowout = false;
            for (var uniform : shaderResource(shaderPath).getAsJsonArray("uniforms")) {
                if ("Blowout".equals(uniform.getAsJsonObject().get("name").getAsString())) hasBlowout = true;
            }
            require(hasBlowout, shaderPath + " must declare the Blowout uniform");
        }
        GrassBuildTest.run();
        GrassGeometryReferenceTest.run();
        GrassBladeMeshTest.run();
        GrassVertexBatchTest.run();
        GrassVerticalRangeTest.run();
        cameraProjectionRegression();
        normalMatrixRegression();
        windClockRegression();
        surfaceRegression();
        slopedPlantOffsetRegression();
        lightingPlaneRegression();
        densityRegression();
        appearanceRegression();
        vertexFormatRegression();
        vignetteBlendRegression();
        for (int i = 0; i < 500; i++) {
            long seed = GrassGeometry.seed(i - 250, 71, i * 3 - 750);
            float height = GrassGeometry.height(seed, i % 3);
            List<Point> points = leaf(seed, height, 3, -10, 10);
            Point rootA = points.get(0), rootB = points.get(1);
            require(near((rootA.x + rootB.x) * 0.5f, 0.3f) && near((rootA.z + rootB.z) * 0.5f, 0.7f), "Root drift");
            require(rootA.y == 0 && rootB.y == 0, "Floating root");
            require(Math.hypot(rootA.x - rootB.x, rootA.z - rootB.z) <= 0.0301, "Leaf is a wide texture card");
            Point tipA = points.get(points.size() - 2), tipB = points.get(points.size() - 1);
            require(near(tipA.x, tipB.x) && near(tipA.z, tipB.z), "Blunt rectangular tip");
            require(near(tipA.y, height), "Invalid leaf height");
            for (Point point : points) {
                require(Float.isFinite(point.x + point.y + point.z), "Non-finite position");
                require(Math.abs(point.nx * point.nx + point.ny * point.ny + point.nz * point.nz - 1) < 0.0001, "Invalid normal");
                require(point.y >= 0 && point.y <= height + 0.00001, "Leaf escaped height bounds");
            }
            List<Point> lower = leaf(seed, 1.4f, 3, -10, 1);
            List<Point> upper = leaf(seed, 1.4f, 3, 1, 10);
            Point loA = lower.get(lower.size() - 1), loB = lower.get(lower.size() - 2);
            Point upA = upper.get(0), upB = upper.get(1);
            require(near(loA.x, upA.x) && near(loA.z, upA.z) && near(loB.x, upB.x) && near(loB.z, upB.z), "Tall halves disconnect");
            require(near(loA.y, 1) && near(upA.y, 1), "Tall join is not at the block boundary");
            double maxDry = 0, maxRain = 0, maxBlowout = 0;
            for (int time = 0; time < 40; time++) {
                double wt = time * 0.45;
                double[] rootWind = GrassGeometry.windOffset(i, -i, wt, 0, height, 1, 1);
                require(rootWind[0] == 0 && rootWind[1] == 0 && rootWind[2] == 0, "Wind uproots the blade");
                double[] dry = GrassGeometry.windOffset(i, -i, wt, 1, height, 0, 0);
                double[] rain = GrassGeometry.windOffset(i, -i, wt, 1, height, 0.85, 0);
                double[] blowout = GrassGeometry.windOffset(i, -i, wt, 1, height, 0, 1);
                double dryLen = Math.hypot(dry[0], dry[2]);
                double rainLen = Math.hypot(rain[0], rain[2]);
                double blowoutLen = Math.hypot(blowout[0], blowout[2]);
                require(dryLen < height * 0.30, "Dry breeze exceeded calm range");
                require(rainLen < height * 0.98, "Rain wind stretched past arc length");
                require(blowoutLen < height * 0.98, "Blowout wind stretched past arc length");
                require(height + blowout[1] > height * 0.20, "Blowout bent blade into the ground");
                maxDry = Math.max(maxDry, dryLen);
                maxRain = Math.max(maxRain, rainLen);
                maxBlowout = Math.max(maxBlowout, blowoutLen);
            }
            require(maxRain > maxDry * 2.2, "Rain gusts are not dramatically stronger than dry breeze");
            require(maxBlowout > maxRain * 1.05, "Blowout hurricane is not stronger than rain gusts");
        }
        double first = GrassGeometry.wind(10, 20, 1, 1, 1, 0), second = GrassGeometry.wind(10, 20, 2, 1, 1, 0);
        require(Math.abs(first - second) > 0.01, "Wind is static");
        require(Math.abs(first - GrassGeometry.wind(10.01, 20, 1, 1, 1, 0)) < 0.01, "Neighbouring blades have unrelated gusts");
        double[] stormA = GrassGeometry.windOffset(10, 20, 3.5, 1, 1, 0.85, 1);
        double[] stormB = GrassGeometry.windOffset(10.01, 20, 3.5, 1, 1, 0.85, 1);
        require(Math.hypot(stormA[0] - stormB[0], stormA[2] - stormB[2]) < 0.03,
                "Neighbouring blades have incoherent storm gusts");
        List<Point> fine = leaf(11, 0.7f, 3, -10, 10), coarse = leaf(11, 0.7f, 1, -10, 10);
        require(fine.get(0).equals(coarse.get(0)) && fine.get(fine.size() - 1).equals(coarse.get(coarse.size() - 1)), "LOD changes root or tip");
        System.out.println("Grass geometry passed: slope lighting/occlusion, texture/biome palette, continuous tile fade, analytic subpixel coverage/area, frame clock/pause, density, surface roots/occlusion, camera matrices and 500 curved leaves (no Minecraft started).");
    }

    private static void windClockRegression() {
        // At this world age the old float(worldTick + partialTick) loses every sub-frame.
        long worldTick = 100_000_000L;
        require((worldTick + 0.1f) / 20f == (worldTick + 0.9f) / 20f, "Fixture must reproduce the old clock quantization");
        GrassWindClock clock = new GrassWindClock();
        long start = 8_000_000_000_000_000L;
        float previous = clock.seconds(start, false);
        for (int frame = 1; frame <= 600; frame++) {
            float next = clock.seconds(start + frame * 16_666_667L, false);
            require(next > previous && Math.abs(next - previous - 1f / 60) < 0.000002, "Wind skips a rendered frame");
            previous = next;
        }
        float pause = clock.seconds(start + 20_000_000_000L, true);
        require(pause == previous && clock.seconds(start + 50_000_000_000L, true) == pause, "Wind runs during pause");
        require(clock.seconds(start + 60_000_000_000L, false) == pause, "Wind jumps when resuming");
        require(clock.seconds(start + 60_016_666_667L, false) > pause, "Wind stays frozen after pause");

        // Storm speed modulation must accelerate smoothly without phase jumps.
        GrassWindClock stormClock = new GrassWindClock();
        long t0 = 1_000_000_000L;
        stormClock.seconds(t0, false, 0f, 0f);
        float prevPhase = stormClock.windTime();
        for (int frame = 1; frame <= 120; frame++) {
            stormClock.seconds(t0 + frame * 16_666_667L, false, 0.85f, 0f);
            float nextPhase = stormClock.windTime();
            float step = nextPhase - prevPhase;
            require(step > 1f / 60 * 0.99f && step < 1f / 60 * 2.1f, "Rain transition caused a wind phase jump");
            prevPhase = nextPhase;
        }
        require(stormClock.rain() > 0.80f && stormClock.windTime() > stormClock.current() * 1.25f,
                "Rain did not accelerate wind phase smoothly");
        for (int frame = 121; frame <= 240; frame++) {
            stormClock.seconds(t0 + frame * 16_666_667L, false, 0f, 1f);
            float nextPhase = stormClock.windTime();
            float step = nextPhase - prevPhase;
            require(step > 1f / 60 * 1.2f && step < 1f / 60 * 2.1f, "Blowout transition caused a wind phase jump");
            prevPhase = nextPhase;
        }
        require(stormClock.blowout() > 0.95f && stormClock.rain() < 0.05f,
                "Wind clock did not smoothly hand off from rain to blowout");
        require(GrassWindClock.blowoutWind(BlowoutPhase.IDLE, 0.5f) == 0f, "IDLE should have zero blowout wind");
        require(GrassWindClock.blowoutWind(BlowoutPhase.WARNING, 0f) > 0.2f
                && GrassWindClock.blowoutWind(BlowoutPhase.WARNING, 1f) > 0.85f,
                "WARNING must ramp wind across the warning window");
        require(GrassWindClock.blowoutWind(BlowoutPhase.STRIKE, 0.5f) > 0.98f,
                "STRIKE must sustain full hurricane wind");
        require(GrassWindClock.blowoutWind(BlowoutPhase.FADING, 0f) > 0.95f
                && GrassWindClock.blowoutWind(BlowoutPhase.FADING, 1f) == 0f,
                "FADING must smoothly decay blowout wind to zero");
    }

    private static void appearanceRegression() {
        for (double distance : new double[]{19.9, 20.0, 20.1}) {
            require(GrassAppearance.detail(distance * distance, 0) == 0
                    && GrassAppearance.detail(distance * distance, 1) == 1, "LOD toggles back and forth at the boundary");
        }
        require(GrassAppearance.detail(23 * 23, 0) == 1 && GrassAppearance.detail(17 * 17, 1) == 0,
                "LOD hysteresis never releases the previous detail");
        require(GrassAppearance.tint(0x808080, 0x60a040) == 0x305020, "Palette ignores the ground texture albedo");
        require(GrassAppearance.tint(0x808080, 0x000000) == 0, "Unlit ground emits its own color");
        require(GrassAppearance.arrival(-1) == 0 && GrassAppearance.arrival(0) == 0
                && GrassAppearance.arrival(1) == 1, "Tiles pop in fully visible or never complete fading");
        float last = 0;
        for (int frame = 0; frame <= 45; frame++) {
            float next = GrassAppearance.arrival(frame / 60f);
            require(next >= last && next - last < 0.034, "Tile fade has a step");
            last = next;
        }
        for (int i = 1; i <= 100; i++) {
            float width = i / 100f;
            float center = GrassAppearance.coverage(width, 0);
            require(center > 0 && center <= 1 && center <= width * 2 + 1e-6, "Subpixel leaf is an opaque pixel");
            require(GrassAppearance.coverage(width, width + 0.51f) == 0, "AA fringe extends outside a pixel");
            require(GrassAppearance.coverage(width, 0.2f) == GrassAppearance.coverage(width, -0.2f), "AA is asymmetric");
        }
        require(GrassAppearance.coverage(0, 0) == 0, "Pointed tip has nonzero pixel area");
        for (float halfWidth : new float[]{0.02f, 0.1f, 0.3f, 0.7f, 1.4f}) {
            double area = 0;
            for (int step = -2000; step <= 2000; step++) area += GrassAppearance.coverage(halfWidth, step * 0.001f) * 0.001;
            require(Math.abs(area - 2 * halfWidth) < 0.001, "Filtering changes the energy of thin blades");
        }
    }

    private static void vertexFormatRegression() {
        // CPU-only BufferBuilder: verify the real engine's attribute layout, without upload or GL context.
        var format = GrassVertexFormat.FORMAT;
        require(format.getVertexSize() == 56 && format.getOffset(4) == 28 && format.getOffset(5) == 44,
                "Root/width attribute offsets changed");
        var builder = new com.mojang.blaze3d.vertex.BufferBuilder(256);
        builder.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, format);
        for (int vertex = 0; vertex < 4; vertex++) {
            builder.vertex(vertex, 2, 3).color(51, 102, 153, 255).uv(0.25f, 0.75f).uv2(32, 240);
            builder.putFloat(0, 4); builder.putFloat(4, 5); builder.putFloat(8, 6); builder.putFloat(12, 123); builder.nextElement();
            builder.putFloat(0, 0.01f); builder.putFloat(4, 0.02f); builder.putFloat(8, vertex % 2 == 0 ? -1 : 1); builder.nextElement();
            builder.endVertex();
        }
        var mesh = builder.end();
        var bytes = mesh.vertexBuffer().order(java.nio.ByteOrder.nativeOrder());
        require(mesh.drawState().vertexCount() == 4 && bytes.remaining() == 224, "Incorrect grass vertex stride");
        for (int vertex = 0; vertex < 4; vertex++) {
            int offset = vertex * 56;
            require(near(bytes.getFloat(offset), vertex) && near(bytes.getFloat(offset + 28), 4)
                    && near(bytes.getFloat(offset + 32), 5) && near(bytes.getFloat(offset + 36), 6), "Root overwrites another vertex attribute");
            require(bytes.getShort(offset + 24) == 32 && bytes.getShort(offset + 26) == 240, "Light coordinates are corrupted");
            require(near(bytes.getFloat(offset + 44), 0.01f) && near(bytes.getFloat(offset + 48), 0.02f)
                    && near(bytes.getFloat(offset + 52), vertex % 2 == 0 ? -1 : 1), "Blade width or side is corrupted");
        }
        require(bytes.getFloat(40) == 123, "Root light index overlaps blade edge");
        mesh.release();
        require(GrassVertexFormat.LIGHT != com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,
                "Oculus must not extend root probes as terrain triangles");
        builder.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES,
                GrassVertexFormat.LIGHT);
        // Sparse IDs retain their positions through LOD and triangular camo clipping.
        for (int id : new int[]{0, 7, 88, 95, 264}) {
            builder.vertex(1, 2, 3).color(51, 102, 153, 255).uv(id, 0).uv2(32, 240);
            builder.normal(-0.70710677f, 0.70710677f, 0).endVertex();
        }
        var points = builder.end();
        require(points.drawState().vertexCount() == 5, "Point-light upload truncates to complete triangles");
        var rootBytes = points.vertexBuffer().order(java.nio.ByteOrder.nativeOrder());
        int stride = GrassVertexFormat.LIGHT.getVertexSize();
        require(stride == 32, "Light probe must retain its surface normal without terrain extensions");
        int[] ids = {0, 7, 88, 95, 264};
        for (int i = 0; i < ids.length; i++)
            require(rootBytes.getFloat(i * stride + 16) == ids[i], "Cache lighting root IDs are packed incorrectly");
        for (int i = 0; i < ids.length; i++) {
            int offset = i * stride;
            require(rootBytes.get(offset + 28) < -88 && rootBytes.get(offset + 29) > 88
                    && rootBytes.get(offset + 30) == 0, "Light probe lost its slope normal");
        }
        points.release();
    }

    private static void surfaceRegression() {
        var a = new GrassSurface.Point(0, 0, 0);
        var b = new GrassSurface.Point(1, 1, 0);
        var c = new GrassSurface.Point(1, 1, 1);
        var d = new GrassSurface.Point(0, 0, 1);
        GrassSurface slope = new GrassSurface(List.of(new GrassSurface.Triangle(a, b, c, true),
                new GrassSurface.Triangle(a, c, d, true)));
        for (int i = 0; i < 500; i++) {
            float x = GrassGeometry.random(i, 7), z = GrassGeometry.random(i, 8);
            require(near(slope.height(x, z), x), "Root follows collision steps instead of the slope");
            GrassSurface.Point normal = slope.grassTriangle(x, z).normal();
            require(near(normal.x(), -0.70710677f) && near(normal.y(), 0.70710677f) && near(normal.z(), 0),
                    "Slope lighting plane differs from its rendered surface");
            require(near(GrassSurface.flat(0.5f).height(x, z), 0.5f), "Slab roots float");
        }
        require(Float.isNaN(slope.height(-0.1f, 0.5f)), "Roots outside the slope footprint");
        GrassSurface stoneTop = new GrassSurface(List.of(new GrassSurface.Triangle(a, b, c, true),
                new GrassSurface.Triangle(new GrassSurface.Point(0, 1, 0), b, c, false)));
        require(Float.isNaN(stoneTop.height(0.75f, 0.25f)), "Grass grows through the stone camo component");
        require(stoneTop.grassTriangle(0.75f, 0.25f) == null, "Lighting probe goes through stone camo");
        GrassSurface triangle = new GrassSurface(List.of(new GrassSurface.Triangle(a, b, c, true)));
        require(Float.isNaN(triangle.height(0.1f, 0.9f)), "Roots outside corner slope triangle");
    }

    private static void lightingPlaneRegression() {
        // Synthetic pixel-centre rays hitting the same plane as a blade root.
        // The old Z-only check must fail for real grazing samples, while a hand,
        // slab or remote coplanar patch must not become a lighting source.
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(80), 16f / 9, 0.05f, 256);
        Matrix4f inverse = new Matrix4f(projection).invert();
        boolean reproduced = false;
        for (int direction = 0; direction < 4; direction++) {
            GrassSurface.Point a = new GrassSurface.Point(0, 0, 0);
            GrassSurface.Point b = new GrassSurface.Point(1, direction == 0 ? 1 : direction == 1 ? -1 : 0, 0);
            GrassSurface.Point c = new GrassSurface.Point(0, direction == 2 ? 1 : direction == 3 ? -1 : 0, 1);
            GrassSurface.Point n = new GrassSurface.Triangle(a, b, c, true).normal();
            // Exercise the actual signed-byte precision used by root probe vertices.
            Vector3f normal = new Vector3f((byte) (n.x() * 127) / 127f,
                    (byte) (n.y() * 127) / 127f, (byte) (n.z() * 127) / 127f).normalize();
            for (float distance : new float[]{8, 24, 48, 60, 84, 92}) {
                Vector3f root = new Vector3f(0.13f, -1.6f, -distance);
                Vector4f clip = projection.transform(new Vector4f(root, 1));
                float px = (clip.x / clip.w * 0.5f + 0.5f) * 1920;
                float py = (clip.y / clip.w * 0.5f + 0.5f) * 1080;
                for (int tap = 0; tap < 5; tap++) {
                    float x = (float) Math.floor(px + (tap == 1 ? 2 : tap == 2 ? -2 : 0)) + 0.5f;
                    float y = (float) Math.floor(py + (tap == 3 ? 2 : tap == 4 ? -2 : 0)) + 0.5f;
                    Vector4f ray4 = inverse.transform(new Vector4f(x / 1920 * 2 - 1, y / 1080 * 2 - 1, -1, 1));
                    Vector3f ray = new Vector3f(ray4.x, ray4.y, ray4.z).normalize();
                    Vector3f hit = new Vector3f(ray).mul(normal.dot(root) / normal.dot(ray));
                    if (hit.z >= 0 || hit.distanceSquared(root) > 4) continue;
                    // Simulate the depth texture and inverse projection, including
                    // pixel snapping and float roundoff across the 96-block range.
                    Vector4f hitClip = projection.transform(new Vector4f(hit, 1));
                    Vector4f unprojected = inverse.transform(new Vector4f(x / 1920 * 2 - 1,
                            y / 1080 * 2 - 1, hitClip.z / hitClip.w, 1));
                    Vector3f sampled = new Vector3f(unprojected.x, unprojected.y, unprojected.z).div(unprojected.w);
                    Vector3f delta = new Vector3f(sampled).sub(root);
                    require(Math.abs(normal.dot(delta)) < 0.08, "Valid distant slope pixel rejected");
                    if (Math.abs(sampled.z - root.z) > Math.max(0.08, distance * 0.005)) reproduced = true;
                    // Off-plane depth, even at identical Z, is an occluder.
                    for (float height : new float[]{0.25f, 0.5f, 1}) {
                        Vector3f occluder = new Vector3f(root).add(0, height, 0).sub(root);
                        require(Math.abs(normal.dot(occluder)) > 0.08, "Hand/slab accepted as ground light");
                    }

                }
                Vector3f remote = new Vector3f(normal.z, 0, -normal.x).normalize().mul(3);
                if (Float.isFinite(remote.x)) require(remote.lengthSquared() > 4, "Remote coplanar source accepted");
            }
        }
        // Flat grazing ground exhibits the same problem, independently of camo.
        Vector3f root = new Vector3f(0, -1.6f, -48), hit = new Vector3f(0, -1.6f, -49);
        require(Math.abs(hit.z - root.z) > 48 * 0.005 && new Vector3f(hit).sub(root).y == 0,
                "Flat grazing fixture no longer reproduces the old depth rejection");
        require(reproduced, "Slope fixtures no longer reproduce the black-grass regression");
    }

    private static void slopedPlantOffsetRegression() {
        // Non-grass sloped camo (e.g. podzol/moss/coarse_dirt) must still report exact center height via anyHeight()
        GrassSurface.Point nw = new GrassSurface.Point(0, 0.25f, 0);
        GrassSurface.Point sw = new GrassSurface.Point(0, 0.25f, 1);
        GrassSurface.Point se = new GrassSurface.Point(1, 0.75f, 1);
        GrassSurface.Point ne = new GrassSurface.Point(1, 0.75f, 0);
        GrassSurface nonGrassSlope = new GrassSurface(List.of(
                new GrassSurface.Triangle(nw, sw, se, false),
                new GrassSurface.Triangle(nw, se, ne, false)));
        require(!nonGrassSlope.hasGrass(), "Non-grass slope must not report grassy surface");
        require(Float.isNaN(nonGrassSlope.height(0.5f, 0.5f)), "height() must ignore non-grass camo");
        require(near(nonGrassSlope.anyHeight(0.5f, 0.5f), 0.5f), "anyHeight() must return exact sloped center height");
        // Verify vertex Y-shifting lowers every vertex cleanly without mutating the source buffer
        int[] srcVerts = new int[32];
        for (int i = 0; i < 4; i++) {
            srcVerts[i * 8] = Float.floatToRawIntBits(i < 2 ? 0f : 1f);
            srcVerts[i * 8 + 1] = Float.floatToRawIntBits(i % 2 == 0 ? 0f : 1f);
            srcVerts[i * 8 + 2] = Float.floatToRawIntBits(0.5f);
        }
        int[] outVerts = GrassGeometry.shiftQuadVerticesY(srcVerts, -0.5f);
        require(near(Float.intBitsToFloat(outVerts[1]), -0.5f) && near(Float.intBitsToFloat(outVerts[9]), 0.5f),
                "shiftQuadVerticesY did not offset vertex Y by expected amount");
        require(near(Float.intBitsToFloat(srcVerts[1]), 0f), "shiftQuadVerticesY mutated source vertex buffer");
    }

    private static void densityRegression() {
        require(GrassDensity.count(0, 0, GrassDensity.DEFAULT) == 132, "Default must provide dense nearby ground cover");
        for (int kind = 0; kind < 3; kind++) {
            for (int lod = 0; lod < 3; lod++) {
                int low = GrassDensity.count(lod, kind, 0.5), high = GrassDensity.count(lod, kind, 3);
                require(high == low * 6 && low > 0, "Density multiplier does not apply across LOD/plants");
            }
            require(GrassDensity.count(0, kind, 2) > GrassDensity.count(1, kind, 2)
                    && GrassDensity.count(1, kind, 2) > GrassDensity.count(2, kind, 2), "Distance no longer reduces density");
        }
    }

    private static void normalMatrixRegression() {
        Matrix3f reused = new Matrix3f();
        for (int camera = 0; camera < 12; camera++) {
            Matrix4f worldView = new Matrix4f().rotateXYZ(camera * .12f, camera * .27f, camera * .04f)
                    .scale(1.2f, .85f, 1.1f).translate(10, -2, 30);
            GrassRenderView view = new GrassRenderView(worldView, new Matrix4f());
            require(view.normalMatrix(reused) == reused, "Normal matrix allocates a new destination");
            for (float sx : new float[] {-1, 0, 1}) for (float sz : new float[] {-1, 0, 1}) {
                Vector3f a = new Vector3f(1, sx, 0), b = new Vector3f(0, sz, 1);
                Vector3f normal = new Vector3f(b).cross(a).normalize();
                Vector3f transformed = reused.transform(new Vector3f(normal)).normalize();
                Vector3f av = worldView.transformDirection(new Vector3f(a)).normalize();
                Vector3f bv = worldView.transformDirection(new Vector3f(b)).normalize();
                require(Math.abs(transformed.dot(av)) < 0.00001f && Math.abs(transformed.dot(bv)) < 0.00001f,
                        "Cached normal no longer matches the rendered slope plane");
                for (int tile = 0; tile < 4; tile++) {
                    Matrix4f matrix = view.tileMatrix(-5000 + tile * 8, tile * 16, 2500, -4970, 80, 2520);
                    Vector3f prior = new Matrix3f(matrix).invert().transpose().transform(new Vector3f(normal)).normalize();
                    require(prior.distance(transformed) < 0.00001f, "Tile translation changes the shared normal transform");
                }
            }
            view.update(new Matrix4f().rotateY(.6f), new Matrix4f());
            require(view.normalMatrix(reused).transform(new Vector3f(0, 1, 0)).distance(new Vector3f(0, 1, 0)) < .00001f,
                    "Normal matrix retained an earlier frame's scale/rotation");
        }
        System.out.println("Grass normal matrix passed: 12 camera transforms, 9 slope planes, 4 tile origins and frame reuse; no game or GL context.");
    }

    private static void cameraProjectionRegression() {
        Matrix4f worldView = new Matrix4f().rotateY(0.4f).rotateX(0.2f);
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(80), 16f / 9, 0.05f, 256);
        GrassRenderView view = new GrassRenderView(worldView, projection);
        Vector4f leaf = new Vector4f(2, 49, 5, 1);
        Vector4f expected = new Vector4f(leaf).add(-4, -48, -15, 0);
        worldView.transform(expected);
        Vector4f actual = view.tileMatrix(-5360, 16, 2712, -5356, 64, 2727).transform(new Vector4f(leaf));
        require(actual.distance(expected) < 0.0001, "Grass does not follow the world camera");
        Matrix4f reused = new Matrix4f().scale(9).translate(500, 20, -100);
        require(view.tileMatrix(reused, -5360, 16, 2712, -5356, 64, 2727) == reused,
                "Tile matrix allocates instead of reusing its destination");
        require(reused.transform(new Vector4f(leaf)).distance(expected) < 0.0001,
                "Reused tile matrix retains an earlier tile transform");
        Vector4f expectedClip = projection.transform(new Vector4f(expected));
        Vector4f actualClip = view.projection().transform(new Vector4f(actual));
        require(actualClip.distance(expectedClip) < 0.0001, "Projection was applied twice");
        require(actualClip.w > 0 && Math.abs(actualClip.x) < actualClip.w && Math.abs(actualClip.y) < actualClip.w,
                "A nearby blade is outside the camera frustum");
        // Forge's late event pose already contains projection. The old code
        // used it as ModelViewMat and then multiplied by ProjMat a second time.
        Vector4f oldClip = new Matrix4f(projection).mul(projection)
                .transform(new Vector4f(leaf).add(-4, -48, -15, 0));
        require(oldClip.w < 0, "Regression fixture no longer reproduces the disappearing geometry");
        worldView.identity();
        projection.identity();
        Vector4f unchanged = view.projection().transform(view.tileMatrix(-5360, 16, 2712, -5356, 64, 2727).transform(new Vector4f(leaf)));
        require(unchanged.distance(expectedClip) < 0.0001, "Captured view changed with the caller's pose stack");
        view.update(worldView, projection);
        Vector4f updated = view.tileMatrix(reused, 10, 20, 30, 8, 16, 24).transform(new Vector4f(leaf));
        require(updated.distance(new Vector4f(leaf).add(2, 4, 6, 0)) < 0.0001,
                "Reused view keeps the previous frame's camera matrix");
    }
}
