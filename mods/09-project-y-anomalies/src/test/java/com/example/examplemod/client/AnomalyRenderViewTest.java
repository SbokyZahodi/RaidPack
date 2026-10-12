package com.example.examplemod.client;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Offline regression for the late Forge render pass; no client or GL context. */
public final class AnomalyRenderViewTest {
    public static void main(String[] args) {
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
        System.out.println("Anomaly render view tests passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
