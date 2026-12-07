package com.example.examplemod.compat.tacz;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import java.util.Random;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** Verifies TaczRenderPerf.transformPart matches vanilla BedrockPart transforms within float tolerance. */
public final class TaczRenderPerfTest {
    public static void main(String[] args) {
        Random random = new Random(20261130L);
        for (int i = 0; i < 400; i++) {
            BedrockPart part = new BedrockPart("bone_" + i);
            if (i % 3 != 0) {
                part.offsetX = (random.nextFloat() - .5f) * 4f;
                part.offsetY = (random.nextFloat() - .5f) * 4f;
                part.offsetZ = (random.nextFloat() - .5f) * 4f;
            }
            if (i % 4 != 0) {
                part.x = (random.nextFloat() - .5f) * 32f;
                part.y = (random.nextFloat() - .5f) * 32f;
                part.z = (random.nextFloat() - .5f) * 32f;
            }
            if (i % 2 == 0) {
                part.zRot = (random.nextFloat() - .5f) * 6.28f;
                part.yRot = (random.nextFloat() - .5f) * 6.28f;
                part.xRot = (random.nextFloat() - .5f) * 6.28f;
            }
            if (i % 5 == 0) {
                part.additionalQuaternion.rotationXYZ(random.nextFloat(), random.nextFloat(), random.nextFloat());
            }
            if (i % 7 == 0) {
                part.xScale = i % 14 == 0 ? 1.2f : .8f;
                part.yScale = 1.4f;
                part.zScale = .65f;
            }

            PoseStack expected = new PoseStack();
            expected.translate(part.offsetX, part.offsetY, part.offsetZ);
            expected.translate(part.x / 16.0F, part.y / 16.0F, part.z / 16.0F);
            if (part.zRot != 0.0F) expected.mulPose(Axis.ZP.rotation(part.zRot));
            if (part.yRot != 0.0F) expected.mulPose(Axis.YP.rotation(part.yRot));
            if (part.xRot != 0.0F) expected.mulPose(Axis.XP.rotation(part.xRot));
            expected.mulPose(part.additionalQuaternion);
            expected.scale(part.xScale, part.yScale, part.zScale);

            PoseStack actual = new PoseStack();
            TaczRenderPerf.transformPart(part, actual);

            assertMat4Close(expected.last().pose(), actual.last().pose(), i);
            assertMat3Close(expected.last().normal(), actual.last().normal(), i);
        }
        System.out.println("TaCZ render perf: 400 random bone poses matched original PoseStack transforms; no game/GL.");
    }

    private static void assertMat4Close(Matrix4f a, Matrix4f b, int iter) {
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) {
            float d = Math.abs(a.get(c, r) - b.get(c, r));
            if (!(d <= 1e-5f)) throw new AssertionError("Matrix4f mismatch at iter " + iter + ": " + d);
        }
    }

    private static void assertMat3Close(Matrix3f a, Matrix3f b, int iter) {
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
            float d = Math.abs(a.get(c, r) - b.get(c, r));
            if (!(d <= 1e-5f)) throw new AssertionError("Matrix3f mismatch at iter " + iter + ": " + d);
        }
    }
}
