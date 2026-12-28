package com.raidpack.content.watch;

import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.client.watch.ArmorWristMount;
import com.raidpack.client.watch.WatchMount;
import com.raidpack.content.LegacyArmorBalance;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Authored suit meshes, sampled without Minecraft, GL or any visual/game test. */
public final class ArmorWristMountTest {
    public static void main(String[] args) throws Exception {
        syntheticSleeve();
        var parse = LegacyArmorModel.class.getDeclaredMethod("parse", BufferedReader.class);
        parse.setAccessible(true);
        int sleeves = 0, skinFallbacks = 0, sampledStrap = 0, sampledCase = 0, oldClipped = 0;
        boolean verifiedPeresmeshnik = false;
        for (var suit : LegacyArmorBalance.DEFINITIONS) {
            var stream = ArmorWristMountTest.class.getResourceAsStream("/assets/raidpack/" + suit.modelResourcePath());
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
                require(!reachesStrap(groups),
                        "A sleeve reaching the strap band must provide a wrist fit: " + suit.id());
                skinFallbacks++;
                continue;
            }
            sleeves++;
            verifyConvexRings(mount, suit.id());
            if ("sc2019_25057".equals(suit.id())) {
                verifiedPeresmeshnik = true;
                // Old flat AABB over [0.570..0.680] inflated width to 0.379 (halfWidth 0.189) and shifted center to 0.376.
                require(mount.halfWidth() < .180F,
                        "Peresmeshnik strap must not be inflated by lower bracer trim: " + mount.halfWidth());
                require(mount.x() < .368F,
                        "Peresmeshnik watch center must stay aligned with the wrist, not the lower bracer: " + mount.x());
                float oldBoxArea = (2F * .189F) * (2F * .183F);
                require(mount.outerMidArea() < oldBoxArea * .88F,
                        "Contoured strap on Peresmeshnik must eliminate boxy corner overhangs");
            }

            int suitStrapSamples = 0;
            float strapLow = mount.y() + ArmorWristMount.STRAP_BOTTOM;
            float strapHigh = mount.y() + ArmorWristMount.STRAP_TOP;
            float caseLow = mount.y() + ArmorWristMount.CASE_BOTTOM;
            float caseHigh = mount.y() + ArmorWristMount.CASE_TOP;
            float caseLeft = mount.x() + ArmorWristMount.CASE_LEFT;
            float caseRight = mount.x() + ArmorWristMount.CASE_RIGHT;
            float caseBack = mount.z() - mount.caseDepth() + .008F * WatchMount.CASE_SCALE;

            for (String groupName : List.of("arm_l", "servo_l")) {
                Object group = groups.get(groupName);
                if (group == null) continue;
                Field verticesField = group.getClass().getDeclaredField("vertices");
                verticesField.setAccessible(true);
                List<?> vertices = (List<?>) verticesField.get(group);
                // Independently apply the software renderer's constant matrix to the OBJ vertices.
                Matrix4f transform = new Matrix4f().rotateX((float) Math.PI)
                        .translate(0, -24.2F / 16F, 0);
                for (int triangle = 0; triangle < vertices.size(); triangle += 3) {
                    Vector3f a = vertex(vertices.get(triangle), transform);
                    Vector3f b = vertex(vertices.get(triangle + 1), transform);
                    Vector3f c = vertex(vertices.get(triangle + 2), transform);
                    for (int u = 0; u <= 12; u++) for (int v = 0; v <= 12 - u; v++) {
                        Vector3f point = new Vector3f(a).mul(1 - (u + v) / 12F)
                                .fma(u / 12F, b).fma(v / 12F, c);
                        if (point.y >= strapLow && point.y <= strapHigh) {
                            suitStrapSamples++;
                            float clearance = mount.innerClearance(point.x, point.y, point.z);
                            require(clearance >= ArmorWristMount.CLEARANCE - .0002F,
                                    "Contoured strap clips sleeve (" + clearance + "): " + suit.id());
                            if (point.z < -.153F - .048F * WatchMount.CASE_SCALE) oldClipped++;
                        }
                        if (point.y >= caseLow && point.y <= caseHigh
                                && point.x >= caseLeft && point.x <= caseRight) {
                            sampledCase++;
                            require(caseBack < point.z - ArmorWristMount.CLEARANCE + .0002F,
                                    "Case buried in armor (" + caseBack + " vs " + point.z + "): " + suit.id());
                        }
                    }
                }
            }
            require(suitStrapSamples > 0, "No independently sampled strap surface: " + suit.id());
            sampledStrap += suitStrapSamples;
        }
        require(verifiedPeresmeshnik, "Expected sc2019_25057 (Peresmeshnik) in suit catalog");
        require(sleeves + skinFallbacks == LegacyArmorBalance.DEFINITIONS.size()
                        && sleeves > 0 && skinFallbacks > 0,
                "Check every imported suit, including sleeveless vests");
        require(oldClipped > 0, "Regression must reproduce the old skin-sized watch buried in armor");
        System.out.println("Armor wrist fit: " + sleeves + " sleeves and " + skinFallbacks + " skin fallbacks; "
                + sampledStrap + " strap and " + sampledCase + " case surface points clear the contoured tapered strap and case; "
                + "Peresmeshnik overhang regression verified. No game/GL started.");
    }

    private static void verifyConvexRings(ArmorWristMount mount, String suitId) {
        for (int ring = 0; ring < 4; ring++) {
            for (int i = 0; i < ArmorWristMount.SIDES; i++) {
                int j = (i + 1) % ArmorWristMount.SIDES;
                int k = (i + 2) % ArmorWristMount.SIDES;
                float ax = ringX(mount, ring, i), az = ringZ(mount, ring, i);
                float bx = ringX(mount, ring, j), bz = ringZ(mount, ring, j);
                float cx = ringX(mount, ring, k), cz = ringZ(mount, ring, k);
                float cross = (bx - ax) * (cz - bz) - (bz - az) * (cx - bx);
                require(cross >= -1.0E-5F, "Non-convex strap ring " + ring + " on " + suitId);
            }
        }
        require(mount.caseDepth() >= mount.strapFrontMax() - 1.0E-5F,
                "Watch case must not sink behind the front strap wall: " + suitId);
    }

    private static float ringX(ArmorWristMount m, int ring, int idx) {
        return switch (ring) {
            case 0 -> m.botInX(idx);
            case 1 -> m.topInX(idx);
            case 2 -> m.botOutX(idx);
            default -> m.topOutX(idx);
        };
    }

    private static float ringZ(ArmorWristMount m, int ring, int idx) {
        return switch (ring) {
            case 0 -> m.botInZ(idx);
            case 1 -> m.topInZ(idx);
            case 2 -> m.botOutZ(idx);
            default -> m.topOutZ(idx);
        };
    }

    /** Independently check whether a short sleeve actually crosses the watch strap band. */
    private static boolean reachesStrap(Map<?, ?> groups) throws Exception {
        Matrix4f transform = new Matrix4f().rotateX((float) Math.PI)
                .translate(0, -24.2F / 16F, 0);
        float low = ArmorWristMount.WRIST_Y + ArmorWristMount.STRAP_BOTTOM;
        float high = ArmorWristMount.WRIST_Y + ArmorWristMount.STRAP_TOP;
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
        float pad = ArmorWristMount.CLEARANCE + ArmorWristMount.STRAP_THICKNESS;
        near(mount.x(), .36F, "Asymmetric sleeve center");
        near(mount.z(), .025F, "Asymmetric sleeve depth center");
        near(mount.halfWidth(), .15F + pad, "Fit must ignore the shoulder width");
        near(mount.halfDepth(), .20F + pad, "Fit must clear the actual sleeve, rather than a skin arm");
        verifyConvexRings(mount, "synthetic");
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
