package com.example.examplemod.client;

import org.joml.Matrix4f;

/** Exact world-to-clip inverse for the completed-world sky pass. */
final class BlowoutSkyView {
    private BlowoutSkyView() {
    }

    static Matrix4f inverseViewProjection(Matrix4f projection, Matrix4f worldView) {
        return new Matrix4f(projection).mul(worldView).invert();
    }
}
