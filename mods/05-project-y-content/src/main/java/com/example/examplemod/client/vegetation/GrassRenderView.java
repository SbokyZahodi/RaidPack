package com.example.examplemod.client.vegetation;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Matrix3f;

/** Keeps the world camera matrix separate from the projection-bearing AFTER_LEVEL pose stack. */
final class GrassRenderView {
    private final Matrix4f worldView;
    private final Matrix4f projection;

    GrassRenderView(Matrix4fc worldView, Matrix4fc projection) {
        this.worldView = new Matrix4f(worldView);
        this.projection = new Matrix4f(projection);
    }

    void update(Matrix4fc worldView, Matrix4fc projection) {
        this.worldView.set(worldView);
        this.projection.set(projection);
    }

    Matrix4f tileMatrix(double originX, double originY, double originZ,
                        double cameraX, double cameraY, double cameraZ) {
        return tileMatrix(new Matrix4f(), originX, originY, originZ, cameraX, cameraY, cameraZ);
    }

    Matrix4f tileMatrix(Matrix4f destination, double originX, double originY, double originZ,
                        double cameraX, double cameraY, double cameraZ) {
        return destination.set(worldView).translate((float) (originX - cameraX),
                (float) (originY - cameraY), (float) (originZ - cameraZ));
    }

    Matrix4fc projection() { return projection; }

    /** Tile origins change translation only; every root shares this normal transform for the frame. */
    Matrix3f normalMatrix(Matrix3f destination) { return destination.set(worldView).invert().transpose(); }
}
