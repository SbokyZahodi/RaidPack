package com.raidpack.client;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Offline regression for the late Forge render pass; no client or GL context. */
public final class AnomalyRenderViewTest {
    public static void main(String[] args) {
        horizontalRangeRegression();
        Matrix4f camera = new Matrix4f().rotateX(0.23F).rotateY(1.12F);
        Matrix4f projection = new Matrix4f().perspective(1.2F, 1.6F, 0.05F, 1000F);
        Matrix4f savedCamera = new Matrix4f(camera);
        Matrix4f savedProjection = new Matrix4f(projection);
        AnomalyRenderView view = new AnomalyRenderView(camera, projection);
        camera.identity();
        projection.identity();
        require(view.poses().last().pose().equals(savedCamera, 1e-6F), "Camera snapshot was mutated");
        require(view.projection().equals(savedProjection, 1e-6F), "Projection snapshot was mutated");

        // Geometry is camera-relative and projects exactly once, even far from origin.
        float dx = (float) (1000001.5D - 1000000D);
        float dy = (float) (66D - 64D);
        float dz = (float) (-1000005D - -1000000D);
        Matrix4f meshPose = view.poses().last().pose().translate(dx, dy, dz);
        Vector4f actual = view.projection().mul(meshPose).transform(new Vector4f(0, 0, 0, 1));
        Vector4f expected = new Matrix4f(savedProjection).mul(savedCamera)
                .transform(new Vector4f(dx, dy, dz, 1));
        require(actual.distance(expected) < 1e-5F, "Late pass changed world projection");
        view.projection().identity();
        meshPose.identity();
        require(view.poses().last().pose().equals(savedCamera, 1e-6F), "Mesh contaminated next field");
        require(view.projection().equals(savedProjection, 1e-6F), "Drawing contaminated projection");

        AnomalyRenderView straight = new AnomalyRenderView(new Matrix4f(), savedProjection);
        require(straight.visible(-1, -1, -6, 1, 1, -4), "Visible field culled");
        require(!straight.visible(-1, -1, 4, 1, 1, 6), "Field behind camera submitted");
        require(!straight.visible(100, -1, -6, 102, 1, -4), "Offscreen field submitted");
        require(straight.visible(-200, -1, -6, 200, 1, -4), "Large field crossing frustum culled");
        require(straight.visible(-2, -2, -2, 2, 2, 2), "Field containing camera culled");
        require(straight.visible(3, -1, -5, 7, 1, -4), "Partially visible plume culled");
        AnomalyRenderView turned = new AnomalyRenderView(new Matrix4f().rotateY((float) Math.PI), savedProjection);
        require(turned.visible(-1, -1, 4, 1, 1, 6), "Frustum ignored camera rotation");
        crowdBudgetRegression();
        System.out.println("Anomaly render view tests passed");
    }

    private static void crowdBudgetRegression() {
        // Small scenes and the 10 nearest fields never lose detail.
        require(AnomalyRenderBudget.effectiveDistance(10.0, 0, 12) == 10.0, "Small scene degraded");
        require(AnomalyRenderBudget.effectiveDistance(14.0, 9, 80) == 14.0, "Nearest crowd fields degraded");
        // Deeper rows in large clusters smoothly move to cheaper LOD tiers.
        double farCrowd = AnomalyRenderBudget.effectiveDistance(20.0, 45, 80);
        require(farCrowd > 56.0 && farCrowd <= AnomalyRenderBudget.RANGE, "Crowd scaling did not reduce deep rows");
        require(AnomalyRenderBudget.surfaceSteps(farCrowd) < AnomalyRenderBudget.surfaceSteps(20.0),
                "Deep crowd row kept full surface steps");
        require(AnomalyRenderBudget.maxVolumes(10) >= AnomalyRenderBudget.maxVolumes(30)
                && AnomalyRenderBudget.maxVolumes(30) >= AnomalyRenderBudget.maxVolumes(60),
                "Volume budget did not tighten with crowd size");
        require(AnomalyRenderBudget.steamVeilCount(8) < AnomalyRenderBudget.steamVeilCount(40)
                && AnomalyRenderBudget.steamVentCount(8) < AnomalyRenderBudget.steamVentCount(40)
                && AnomalyRenderBudget.steamWispsPerVent(8) < AnomalyRenderBudget.steamWispsPerVent(40),
                "Steam LOD did not reduce quad count");
    }

    private static void horizontalRangeRegression() {
        java.util.Random random = new java.util.Random(24596);
        for (int i = 0; i < 50000; i++) {
            int minX = random.nextInt(60000000) - 30000000, minZ = random.nextInt(60000000) - 30000000;
            int width = 1 + random.nextInt(2000), depth = 1 + random.nextInt(2000);
            int maxX = minX + width - 1, maxZ = minZ + depth - 1;
            double cameraX = minX - 150 + random.nextDouble() * (width + 300);
            double cameraZ = minZ - 150 + random.nextDouble() * (depth + 300);
            // Reference is the existing VisibleField distance, including a terrain-dependent Y.
            double dx = Math.max(0, Math.abs(cameraX - (minX + width / 2.0)) - width * .5F);
            double dz = Math.max(0, Math.abs(cameraZ - (minZ + depth / 2.0)) - depth * .5F);
            double dy = random.nextDouble() * 150;
            boolean before = Math.sqrt(dx * dx + dy * dy + dz * dz) < AnomalyRenderBudget.RANGE;
            boolean accepted = AnomalyRenderBudget.withinHorizontalRange(cameraX, cameraZ, minX, minZ, maxX, maxZ);
            require(!before || accepted, "Early range rejection hid a visible field");
            require(accepted == (dx * dx + dz * dz < AnomalyRenderBudget.RANGE * AnomalyRenderBudget.RANGE),
                    "Horizontal rejection changed field bounds");
        }
        require(AnomalyRenderBudget.withinHorizontalRange(0, 0, -1000, -1000, 1000, 1000), "Large field containing camera culled");
        require(!AnomalyRenderBudget.withinHorizontalRange(97, 0, 0, 0, 0, 0), "Zero-fade boundary submitted");
        require(AnomalyRenderBudget.withinHorizontalRange(96.999, 0, 0, 0, 0, 0), "Last-block edge lost");
        System.out.println("Anomaly early range: 50,000 reference comparisons, large/negative/world-limit bounds and range edges passed.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
