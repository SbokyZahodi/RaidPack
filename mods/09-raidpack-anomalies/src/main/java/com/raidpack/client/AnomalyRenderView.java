package com.raidpack.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.FrustumIntersection;

/** Camera and projection copied before Forge's late, projection-bearing stack. */
public final class AnomalyRenderView {
    private final Matrix4f worldView;
    private final Matrix4f projection;
    private final FrustumIntersection frustum;

    AnomalyRenderView(Matrix4fc worldView, Matrix4fc projection) {
        this.worldView = new Matrix4f(worldView);
        this.projection = new Matrix4f(projection);
        frustum = new FrustumIntersection(new Matrix4f(projection).mul(worldView));
    }

    /** Bounds must be camera-relative, just like the mesh vertices. */
    public boolean visible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return frustum.testAab((float) minX, (float) minY, (float) minZ,
                (float) maxX, (float) maxY, (float) maxZ);
    }

    PoseStack poses() {
        PoseStack poses = new PoseStack();
        poses.last().pose().set(worldView);
        return poses;
    }

    Matrix4f projection() { return new Matrix4f(projection); }

    public Matrix4f worldView() { return new Matrix4f(worldView); }
}
