package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/** Real baked skin/sleeve geometry, projected mathematically; no rendering or game is started. */
public final class PdaDeviceGripTest {
    private static final class Mesh implements VertexConsumer {
        final List<Vector3f> vertices = new ArrayList<>();
        public VertexConsumer vertex(double x, double y, double z) {
            vertices.add(new Vector3f((float) x, (float) y, (float) z));
            return this;
        }
        public VertexConsumer color(int r, int g, int b, int a) { return this; }
        public VertexConsumer uv(float u, float v) { return this; }
        public VertexConsumer overlayCoords(int u, int v) { return this; }
        public VertexConsumer uv2(int u, int v) { return this; }
        public VertexConsumer normal(float x, float y, float z) { return this; }
        public void endVertex() { }
        public void defaultColor(int r, int g, int b, int a) { }
        public void unsetDefaultColor() { }
    }

    public static void main(String[] args) {
        int checked = 0, legacyOverlaps = 0;
        for (boolean slim : new boolean[]{false, true}) {
            ModelPart root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
            for (boolean right : new boolean[]{false, true}) {
                ModelPart arm = root.getChild(right ? "right_arm" : "left_arm");
                ModelPart sleeve = root.getChild(right ? "right_sleeve" : "left_sleeve");
                Mesh skin = mesh(arm, right, slim, null);
                require(contactGap(skin.vertices, right) < .08F, "The cuboid skin must contact the authored palm support: slim=" + slim + " right=" + right);
                for (float[] size : new float[][]{{1920,1080},{960,540},{5120,1440},{1024,768},{800,1200}}) {
                    for (boolean dominantRight : new boolean[]{false, true}) {
                        PdaDeviceMotion motion = new PdaDeviceMotion();
                        motion.show();
                        for (int tick = 0; tick < PdaDeviceMotion.DRAW_TICKS; tick++) motion.tick();
                        for (int frame = 0; frame < 40; frame++) {
                            PdaDeviceProjection projection = new PdaDeviceProjection(size[0], size[1], motion.sample(.35F), dominantRight);
                            for (ModelPart part : new ModelPart[]{arm, sleeve}) {
                                Mesh current = mesh(part, right, slim, null);
                                int overlaps = overlaps(current.vertices, projection, size[0], size[1]);
                                require(overlaps == 0, "Hand/cuff covers glass: slim=" + slim + " right=" + right
                                        + " size=" + size[0] + "x" + size[1] + " frame=" + frame + " faces=" + overlaps);
                                checked++;
                                if (frame == 0) legacyOverlaps += overlaps(mesh(part, right, slim, projection.scale).vertices,
                                        projection, size[0], size[1]);
                            }
                            for (int tick = 0; tick < 11; tick++) motion.tick(frame >= 20 ? .215F : 0, true, false);
                        }
                    }
                }
            }
        }
        require(legacyOverlaps > 0, "The original screenshot's cuff/glass overlap must be reproduced");
        System.out.println("PDA grip: real fingerless normal/slim arms and inflated sleeves, authored palm-support contact, " + checked
                + " mirrored/aspect/idle/walking projections clear the glass; reproduced " + legacyOverlaps
                + " old overlapping faces. No game, GL or UI rendering started.");
    }

    private static Mesh mesh(ModelPart part, boolean right, boolean slim, Float legacyScale) {
        PoseStack pose = new PoseStack();
        if (legacyScale == null) PdaDeviceGrip.apply(pose, right, slim);
        else {
            float side = right ? 1 : -1;
            pose.translate(side * 7.7F, -4.22F * PdaDeviceProjection.SHELL_HEIGHT_SCALE, -1.25F);
            pose.mulPose(Axis.ZP.rotationDegrees(side * 19));
            pose.mulPose(Axis.XP.rotationDegrees(-36));
            float scale = .43F / legacyScale;
            pose.scale(scale, scale, scale);
            pose.translate(side * (slim ? .5F : 1) / 16, -9.4F / 16, 0);
        }
        part.setPos(0, 0, 0);
        part.setRotation(0, 0, 0);
        Mesh mesh = new Mesh();
        part.render(pose, mesh, 0, 0);
        require(mesh.vertices.size() == 24, "Expected all six actual cube faces");
        return mesh;
    }

    private static float contactGap(List<Vector3f> vertices, boolean right) {
        String support = right ? "palm_support_right" : "palm_support_left";
        List<PdaDeviceMesh.Face> pads = PdaDeviceMesh.bundled().faces.stream()
                .filter(face -> face.part().equals(support) && face.nz() < -.99F).toList();
        require(!pads.isEmpty(), "Authored case needs an actual rear-facing palm support");
        float min = Float.POSITIVE_INFINITY;
        for (int face = 0; face < vertices.size(); face += 4) {
            Vector3f a = vertices.get(face), b = vertices.get(face + 1), d = vertices.get(face + 3);
            for (int u = 0; u <= 10; u++) for (int v = 0; v <= 10; v++) {
                Vector3f p = new Vector3f(a).fma(u / 10F, new Vector3f(b).sub(a)).fma(v / 10F, new Vector3f(d).sub(a));
                for (PdaDeviceMesh.Face pad : pads) {
                    var a0 = pad.vertices().get(0);
                    var b0 = pad.vertices().get(1);
                    var c0 = pad.vertices().get(2);
                    float ab = cross(a0,b0,p.x,p.y), bc = cross(b0,c0,p.x,p.y), ca = cross(c0,a0,p.x,p.y);
                    if (Math.max(ab,Math.max(bc,ca)) <= .0001F || Math.min(ab,Math.min(bc,ca)) >= -.0001F) {
                        min = Math.min(min,Math.abs(p.z-a0.z()));
                    }
                }
            }
        }
        return min;
    }

    private static float cross(PdaDeviceMesh.Vertex a, PdaDeviceMesh.Vertex b, float x, float y) {
        return (b.x()-a.x())*(y-a.y())-(b.y()-a.y())*(x-a.x());
    }

    private static int overlaps(List<Vector3f> vertices, PdaDeviceProjection frame, float width, float height) {
        int overlaps = 0;
        for (int face = 0; face < vertices.size(); face += 4) {
            // Only the portion in front of the glass can obscure its pixels.
            List<Vector3f> polygon = clip(vertices.subList(face, face + 4), 2, PdaDeviceProjection.GLASS_Z + .0001F, true);
            List<Vector3f> screen = new ArrayList<>();
            for (Vector3f p : polygon) {
                Vector4f q = new Vector4f(p, 1).mul(frame.model).mul(frame.projection);
                require(q.w > 0, "The arm must remain in front of the camera");
                q.div(q.w);
                screen.add(frame.mouse((q.x + 1) * width / 2, (1 - q.y) * height / 2, width, height));
            }
            screen = clip(screen, 0, PdaScreenLayout.DISPLAY_LEFT, true);
            screen = clip(screen, 0, PdaScreenLayout.DISPLAY_RIGHT, false);
            screen = clip(screen, 1, PdaScreenLayout.DISPLAY_TOP, true);
            screen = clip(screen, 1, PdaScreenLayout.DISPLAY_BOTTOM, false);
            float area = 0;
            for (int i = 0; i < screen.size(); i++) {
                Vector3f a = screen.get(i), b = screen.get((i + 1) % screen.size());
                area += a.x * b.y - b.x * a.y;
            }
            if (Math.abs(area) > .1F) overlaps++;
        }
        return overlaps;
    }

    private static List<Vector3f> clip(List<Vector3f> polygon, int axis, float boundary, boolean greater) {
        List<Vector3f> out = new ArrayList<>();
        if (polygon.isEmpty()) return out;
        Vector3f a = polygon.get(polygon.size() - 1);
        float da = (a.get(axis) - boundary) * (greater ? 1 : -1);
        for (Vector3f b : polygon) {
            float db = (b.get(axis) - boundary) * (greater ? 1 : -1);
            if ((da >= 0) != (db >= 0)) out.add(new Vector3f(a).lerp(b, da / (da - db)));
            if (db >= 0) out.add(new Vector3f(b));
            a = b;
            da = db;
        }
        return out;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
