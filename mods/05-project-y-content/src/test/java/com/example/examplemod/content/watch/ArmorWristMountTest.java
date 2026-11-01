package com.example.examplemod.content.watch;

import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.client.watch.ArmorWristMount;
import com.example.examplemod.client.watch.WatchMount;
import com.example.examplemod.content.LegacyArmorBalance;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Actual expanded suit meshes, sampled without Minecraft, GL or any visual/game test. */
public final class ArmorWristMountTest {
    public static void main(String[] args) throws Exception {
        syntheticSleeve();
        var parse = LegacyArmorModel.class.getDeclaredMethod("parse", BufferedReader.class);
        parse.setAccessible(true);
        int sleeves = 0, skinFallbacks = 0, sampled = 0, oldClipped = 0;
        for (var suit : LegacyArmorBalance.DEFINITIONS) {
            var stream = ArmorWristMountTest.class.getResourceAsStream("/assets/examplemod/" + suit.modelResourcePath());
            require(stream != null, "Missing suit mesh: " + suit.id());
            Object parsed;
            try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                parsed = parse.invoke(null, reader);
            }
            var wristAccessor = parsed.getClass().getDeclaredMethod("leftWrist");
            var groupsAccessor = parsed.getClass().getDeclaredMethod("groups");
            wristAccessor.setAccessible(true);
            groupsAccessor.setAccessible(true);
            ArmorWristMount mount = (ArmorWristMount) wristAccessor.invoke(parsed);
            Map<?, ?> groups = (Map<?, ?>) groupsAccessor.invoke(parsed);
            if (mount == null) {
                require(!reachesWrist(groups),
                        "A sleeve reaching the wrist must provide a wrist fit: " + suit.id());
                skinFallbacks++;
                continue;
            }
            sleeves++;
            int samples = 0;
            for (String groupName : List.of("arm_l", "servo_l")) {
                Object group = groups.get(groupName);
                if (group == null) continue;
                Field verticesField = group.getClass().getDeclaredField("vertices");
                verticesField.setAccessible(true);
                List<?> vertices = (List<?>) verticesField.get(group);
                // Independently apply the software renderer's constant matrix to the expanded OBJ vertices.
                Matrix4f transform = new Matrix4f().rotateX((float) Math.PI)
                        .translate(0, -24.2F / 16F, 0).scale(1.015F);
                for (int triangle = 0; triangle < vertices.size(); triangle += 3) {
                    Vector3f a = vertex(vertices.get(triangle), transform);
                    Vector3f b = vertex(vertices.get(triangle + 1), transform);
                    Vector3f c = vertex(vertices.get(triangle + 2), transform);
                    for (int u = 0; u <= 12; u++) for (int v = 0; v <= 12 - u; v++) {
                        Vector3f point = new Vector3f(a).mul(1 - (u + v) / 12F)
                                .fma(u / 12F, b).fma(v / 12F, c);
                        if (Math.abs(point.y - mount.y()) > ArmorWristMount.HALF_HEIGHT) continue;
                        samples++;
                        float innerWidth = mount.halfWidth() - ArmorWristMount.STRAP_THICKNESS;
                        float innerDepth = mount.halfDepth() - ArmorWristMount.STRAP_THICKNESS;
                        require(Math.abs(point.x - mount.x()) <= innerWidth - ArmorWristMount.CLEARANCE + .00001F,
                                "Strap clips the wrist sides: " + suit.id());
                        require(Math.abs(point.z - mount.z()) <= innerDepth - ArmorWristMount.CLEARANCE + .00001F,
                                "Strap clips the sleeve front/back: " + suit.id());
                        // Back of the case is its closest face to the sleeve; it must clear every sampled triangle.
                        float caseBack = mount.z() - mount.halfDepth() + .008F * WatchMount.CASE_SCALE;
                        require(caseBack < point.z - .005F, "Case buried in armor: " + suit.id());
                        if (point.z < -.153F - .048F * WatchMount.CASE_SCALE) oldClipped++;
                    }
                }
            }
            require(samples > 0, "No independently sampled wrist surface: " + suit.id());
            sampled += samples;
        }
        require(sleeves + skinFallbacks == LegacyArmorBalance.DEFINITIONS.size()
                        && sleeves > 0 && skinFallbacks > 0,
                "Check every imported suit, including sleeveless vests");
        require(oldClipped > 0, "Regression must reproduce the old skin-sized watch buried in armor");
        System.out.println("Armor wrist fit: " + sleeves + " sleeves and " + skinFallbacks + " skin fallbacks; " + sampled
                + " sampled surface points clear the strap and compact case; old buried-case regression reproduced. No game/GL started.");
    }

    /** Independently check whether a short sleeve actually crosses the watch band. */
    private static boolean reachesWrist(Map<?, ?> groups) throws Exception {
        Matrix4f transform = new Matrix4f().rotateX((float) Math.PI)
                .translate(0, -24.2F / 16F, 0).scale(1.015F);
        float low = ArmorWristMount.WRIST_Y - ArmorWristMount.HALF_HEIGHT;
        float high = ArmorWristMount.WRIST_Y + ArmorWristMount.HALF_HEIGHT;
        for (String name : List.of("arm_l", "servo_l")) {
            Object group = groups.get(name);
            if (group == null) continue;
            Field field = group.getClass().getDeclaredField("vertices");
            field.setAccessible(true);
            List<?> vertices = (List<?>) field.get(group);
            for (int i = 0; i < vertices.size(); i += 3) {
                float a = vertex(vertices.get(i), transform).y;
                float b = vertex(vertices.get(i + 1), transform).y;
                float c = vertex(vertices.get(i + 2), transform).y;
                if (Math.max(a, Math.max(b, c)) >= low && Math.min(a, Math.min(b, c)) <= high) return true;
            }
        }
        return false;
    }

    private static Vector3f vertex(Object vertex, Matrix4f transform) throws Exception {
        Field x = vertex.getClass().getDeclaredField("x");
        Field y = vertex.getClass().getDeclaredField("y");
        Field z = vertex.getClass().getDeclaredField("z");
        x.setAccessible(true);
        y.setAccessible(true);
        z.setAccessible(true);
        return transform.transformPosition(new Vector3f(x.getFloat(vertex), y.getFloat(vertex), z.getFloat(vertex)));
    }

    private static void syntheticSleeve() {
        List<Float> vertices = new ArrayList<>();
        box(vertices, .21F, .51F, .50F, .80F, -.175F, .225F);
        box(vertices, -.5F, .9F, -.15F, .2F, -.6F, .6F); // broad shoulder is outside the wrist band
        float[] mesh = new float[vertices.size()];
        for (int i = 0; i < mesh.length; i++) mesh[i] = vertices.get(i);
        ArmorWristMount mount = ArmorWristMount.fit(mesh);
        near(mount.x(), .36F, "Asymmetric sleeve center");
        near(mount.z(), .025F, "Asymmetric sleeve depth center");
        near(mount.halfWidth(), .17F, "Fit must ignore the shoulder width");
        near(mount.halfDepth(), .22F, "Fit must clear the actual sleeve, rather than a skin arm");
        require(ArmorWristMount.fit(new float[0]) == null, "Sleeveless armor keeps the skin attachment");
    }

    private static void box(List<Float> out, float x0, float x1, float y0, float y1, float z0, float z1) {
        float[][] v = {{x0,y0,z0},{x1,y0,z0},{x1,y1,z0},{x0,y1,z0},
                {x0,y0,z1},{x1,y0,z1},{x1,y1,z1},{x0,y1,z1}};
        int[] indices = {0,1,2,0,2,3,4,6,5,4,7,6,0,3,7,0,7,4,1,5,6,1,6,2,0,4,5,0,5,1,3,2,6,3,6,7};
        for (int index : indices) for (float value : v[index]) out.add(value);
    }
    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < .00001F, message);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
