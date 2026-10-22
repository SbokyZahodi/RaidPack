package com.example.examplemod.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** One transform for the shell, glass, grip anchors and inverse mouse ray. */
final class PdaDeviceProjection {
    static final float DISTANCE = .40F;
    static final float GLASS_Z = .012F;
    static final float HALF_WIDTH = 8;
    static final float DESIGN_PER_UNIT = PdaScreenLayout.DISPLAY_WIDTH / (2 * HALF_WIDTH);
    static final float HALF_HEIGHT = PdaScreenLayout.DISPLAY_HEIGHT / (2 * DESIGN_PER_UNIT);
    static final float SHELL_HEIGHT_SCALE = HALF_HEIGHT / 4.5F;
    final Matrix4f projection, model, inverse;
    final float scale;

    PdaDeviceProjection(float width, float height, PdaDeviceMotion.Pose pose, boolean rightHanded) {
        projection = new Matrix4f().perspective((float) Math.toRadians(44), width / height, .025F, 10);
        PdaScreenLayout layout = PdaScreenLayout.compute(width, height);
        float viewHeight = 2 * DISTANCE / projection.m11();
        scale = layout.displayWidth() / width * (2 * DISTANCE / projection.m00()) / (2 * HALF_WIDTH);
        float centerY = (1 - 2 * (layout.displayTop() + layout.displayHeight() * .5F) / height)
                * DISTANCE / projection.m11();
        float side = rightHanded ? 1 : -1;
        model = new Matrix4f().translation(side * pose.x() * viewHeight,
                        centerY + pose.y() * viewHeight, -DISTANCE + pose.z() * viewHeight)
                .rotateY((float) Math.toRadians(side * pose.yaw()))
                .rotateX((float) Math.toRadians(pose.pitch()))
                .rotateZ((float) Math.toRadians(side * pose.roll())).scale(scale);
        inverse = new Matrix4f(projection).mul(model).invert();
    }

    Vector3f mouse(double mouseX, double mouseY, float width, float height) {
        float x = (float) (2 * mouseX / width - 1), y = (float) (1 - 2 * mouseY / height);
        Vector4f a = new Vector4f(x, y, -1, 1).mul(inverse);
        Vector4f b = new Vector4f(x, y, 1, 1).mul(inverse);
        a.div(a.w); b.div(b.w);
        float dz = b.z - a.z;
        if (Math.abs(dz) < 1e-6F) return new Vector3f(-10000, -10000, 0);
        float t = (GLASS_Z - a.z) / dz;
        if (t < 0 || t > 1) return new Vector3f(-10000, -10000, 0);
        float localX = a.x + (b.x - a.x) * t;
        float localY = a.y + (b.y - a.y) * t;
        return new Vector3f(PdaScreenLayout.DISPLAY_LEFT + (localX + HALF_WIDTH) * DESIGN_PER_UNIT,
                PdaScreenLayout.DISPLAY_TOP + (HALF_HEIGHT - localY) * DESIGN_PER_UNIT, 0);
    }
}
