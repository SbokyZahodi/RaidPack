package com.raidpack.client.model;

import com.raidpack.client.ArmorPlayerSkin;
import com.raidpack.content.LegacyArmorBalance;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Geometry/UV regression only: no client, renderer, world or GL is started. */
public final class ArmorSkinHandTest {
    public static void main(String[] args) throws Exception {
        int covered = 0, exposed = 0;
        var parse = LegacyArmorModel.class.getDeclaredMethod("parse", BufferedReader.class);
        parse.setAccessible(true);
        verifySkinVisibility(parse);
        verifyFittedHead(parse);
        for (boolean slim : new boolean[]{false, true}) {
            ModelPart skin = PlayerModel.createMesh(CubeDeformation.NONE, slim).getRoot().bake(64, 64);
            for (String side : List.of("right", "left")) {
                ModelPart arm = skin.getChild(side + "_arm");
                var original = vertices(ArmorSkinHand.bake(arm, ArmorSleeveCuff.BARE_ARM));
                float fingertip = maxY(original);
                require(original.size() == 24, "Whole bare arm must keep six quads");
                require(vertices(ArmorSkinHand.bake(arm, null)).isEmpty(), "Closed gloves must hide the skin");
                var narrowCuff = new ArmorSleeveCuff(.7F, center(original, "x") + .03F, .01F, .09F, .1F);
                var trimmed = vertices(ArmorSkinHand.bake(arm, narrowCuff));
                require(trimmed.size() == 20, "Open cuff must keep four sides and the original hand end");
                verify(trimmed, original, narrowCuff);
                var forearmGap = new ArmorSleeveCuff(.35F, .57F, center(original, "x"), .0F, .11F, .11F);
                var forearm = vertices(ArmorSkinHand.bake(arm, forearmGap));
                require(forearm.size() == 16, "Mid-arm gap must keep four sides without shoulder or fingertip caps");
                verify(forearm, original, forearmGap);
                for (var suit : LegacyArmorBalance.DEFINITIONS) {
                    Object parsed;
                    try (var reader = new BufferedReader(new InputStreamReader(
                            ArmorSkinHandTest.class.getResourceAsStream("/assets/raidpack/" + suit.modelResourcePath()),
                            StandardCharsets.UTF_8))) {
                        parsed = parse.invoke(null, reader);
                    }
                    var accessor = parsed.getClass().getDeclaredMethod(side + "Cuff");
                    accessor.setAccessible(true);
                    ArmorSleeveCuff cuff = (ArmorSleeveCuff) accessor.invoke(parsed);
                    var hand = vertices(ArmorSkinHand.bake(arm, cuff));
                    if (suit.id().equals("bronj")) {
                        require(cuff == ArmorSleeveCuff.BARE_ARM && hand.equals(original),
                                "Sleeveless vest must retain the bare arm with its original UVs");
                    } else if (cuff == null || cuff.skinStartY() >= fingertip) {
                        require(hand.isEmpty(), "Covered skin must not leak from " + suit.id());
                        covered++;
                    } else {
                        require(cuff != ArmorSleeveCuff.BARE_ARM, "A sleeve must not draw the entire bare arm");
                        require(!hand.isEmpty(), "Uncovered hand must remain for " + suit.id());
                        verify(hand, original, cuff);
                        exposed++;
                    }
                    switch (suit.id()) {
                        case "sc2019_25040", "sc2019_25035" -> {
                            require(cuff != null && !hand.isEmpty(), "Open cuff must retain the exposed hand");
                            if (!slim) require(Math.abs(cuff.centerX() - center(original, "x")) > .02F,
                                    "Regression must reproduce a cuff offset from the classic skin arm");
                        }
                        case "sc2019_25045" -> {
                            require(cuff != null && cuff.skinEndY() < fingertip && hand.size() == 16,
                                    "Rolled-up sleeve with closed gloves must expose only the forearm band");
                        }
                        case "sc2019_25009", "sc2019_25020", "sc2019_25022", "sc2019_25067", "zivcas", "seva" ->
                                require(cuff == null && hand.isEmpty(), "Closed gloves must suppress the extra hand");
                    }
                }
            }
        }
        require(covered > 0 && exposed > 0, "Exercise gloves and short cuffs on real suits");
        System.out.println("Armor skin regression: " + LegacyArmorBalance.DEFINITIONS.size()
                + " suits, both arms, classic/slim; open cuffs fit " + exposed + " exposed hands, "
                + covered + " covered hands suppressed, and original UVs retained. No game/GL started.");
    }

    @SuppressWarnings("unchecked")
    private static void verifySkinVisibility(java.lang.reflect.Method parse) throws Exception {
        var cacheField = LegacyArmorModel.class.getDeclaredField("CACHE");
        cacheField.setAccessible(true);
        var cache = (Map<String, Object>) cacheField.get(null);
        var model = new PlayerModel<>(PlayerModel.createMesh(CubeDeformation.NONE, false).getRoot().bake(64, 64), false);
        model.hat.visible = false;
        for (String id : List.of("sc2019_25040", "sc2019_25045", "zarya", "bronj")) {
            var suit = LegacyArmorBalance.definition(id);
            try (var reader = new BufferedReader(new InputStreamReader(
                    ArmorSkinHandTest.class.getResourceAsStream("/assets/raidpack/" + suit.modelResourcePath()),
                    StandardCharsets.UTF_8))) {
                cache.put(id, parse.invoke(null, reader));
            }
            try {
                var armor = ArmorPlayerSkin.model(suit);
                try (var coverage = ArmorPlayerSkin.hideCovered(model, armor, suit.profile().breathing())) {
                    require(!model.body.visible && !model.jacket.visible, "Covered torso skin must be hidden: " + id);
                    boolean hasHead = armor.hasBodyGroup("head");
                    require(model.head.visible == !hasHead,
                            "Suits with headwear must hide the full 8px vanilla head cube: " + id);
                    require(ArmorPlayerSkin.showsFittedHead(armor, suit.profile().breathing()) == id.equals("zarya"),
                            "Open headwear must use the fitted head while closed masks and bare vests do not: " + id);
                    boolean sleeveless = id.equals("bronj");
                    require(model.leftArm.visible == sleeveless && model.leftSleeve.visible == sleeveless,
                            "The base arm and sleeve must stay visible only on the vest: " + id);
                    require(model.leftLeg.visible == !armor.hasBodyGroup("leg_l")
                                    && model.leftPants.visible == !armor.hasBodyGroup("leg_l"),
                            "Leg visibility must follow the authored armor groups: " + id);
                    try (var nested = ArmorPlayerSkin.hideCovered(model, armor, suit.profile().breathing())) {
                        require(!model.body.visible, "Nested masking must preserve coverage");
                    }
                    require(!model.body.visible, "Closing a nested mask must preserve outer coverage");
                }
                require(model.head.visible && model.body.visible && model.jacket.visible && model.leftArm.visible
                                && model.leftLeg.visible && model.leftPants.visible && !model.hat.visible,
                        "Shared model visibility must restore after rendering armor: " + id);
            } finally {
                cache.remove(id);
            }
        }
        System.out.println("Armor skin visibility: covered skin, gas mask, open hood, vest and scoped restoration passed.");
    }

    @SuppressWarnings("unchecked")
    private static void verifyFittedHead(java.lang.reflect.Method parse) throws Exception {
        ModelPart skin = PlayerModel.createMesh(CubeDeformation.NONE, false).getRoot().bake(64, 64);
        ModelPart vanillaHead = skin.getChild("head");
        ArmorSkinHead fitted = ArmorSkinHead.bake(vanillaHead);
        var vertsField = ArmorSkinHead.class.getDeclaredField("vertices");
        vertsField.setAccessible(true);
        List<?> verts = (List<?>) vertsField.get(fitted);
        require(verts.size() == 24, "Fitted skin head must keep all six quads (24 vertices)");

        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (Object v : verts) {
            minX = Math.min(minX, value(v, "x"));
            maxX = Math.max(maxX, value(v, "x"));
            minY = Math.min(minY, value(v, "y"));
            maxY = Math.max(maxY, value(v, "y"));
            minZ = Math.min(minZ, value(v, "z"));
            maxZ = Math.max(maxZ, value(v, "z"));
        }
        float expectedHalf = ArmorSkinHead.UNDER_HOOD_HALF_PX / 16.0F;
        float expectedTop = (LegacyArmorModel.MODEL_Y_OFFSET_PX - ArmorSkinHead.UNDER_HOOD_MAX_Y_PX) / 16.0F;
        float expectedBottom = (LegacyArmorModel.MODEL_Y_OFFSET_PX - ArmorSkinHead.UNDER_HOOD_MIN_Y_PX) / 16.0F;
        require(Math.abs(minX + expectedHalf) < 1.0E-5F && Math.abs(maxX - expectedHalf) < 1.0E-5F,
                "Fitted head X bounds must match UNDER_HOOD_HALF_PX");
        require(Math.abs(minZ + expectedHalf) < 1.0E-5F && Math.abs(maxZ - expectedHalf) < 1.0E-5F,
                "Fitted head Z bounds must match UNDER_HOOD_HALF_PX");
        require(Math.abs(minY - expectedTop) < 1.0E-5F && Math.abs(maxY - expectedBottom) < 1.0E-5F,
                "Fitted head Y bounds must align with LegacyArmorModel.MODEL_Y_OFFSET_PX");

        var cacheField = LegacyArmorModel.class.getDeclaredField("CACHE");
        cacheField.setAccessible(true);
        var cache = (Map<String, Object>) cacheField.get(null);
        int openSuitsChecked = 0;
        for (var suit : LegacyArmorBalance.DEFINITIONS) {
            Object parsed;
            try (var reader = new BufferedReader(new InputStreamReader(
                    ArmorSkinHandTest.class.getResourceAsStream("/assets/raidpack/" + suit.modelResourcePath()),
                    StandardCharsets.UTF_8))) {
                parsed = parse.invoke(null, reader);
            }
            cache.put(suit.id(), parsed);
            try {
                LegacyArmorModel armor = ArmorPlayerSkin.model(suit);
                if (!ArmorPlayerSkin.showsFittedHead(armor, suit.profile().breathing())) continue;
                openSuitsChecked++;
                var groupsMethod = parsed.getClass().getDeclaredMethod("groups");
                groupsMethod.setAccessible(true);
                Map<String, ?> groups = (Map<String, ?>) groupsMethod.invoke(parsed);
                Object headGroup = groups.get("head");
                var groupVertsField = headGroup.getClass().getDeclaredField("vertices");
                groupVertsField.setAccessible(true);
                List<?> headVerts = (List<?>) groupVertsField.get(headGroup);

                // Every ray from the head interior to the fitted box's sides/top/back/upper corners
                // that hits headwear must clear the fitted head box cleanly (no skull poking out).
                float ox = 0.0F, oy = 27.5F / 16.0F, oz = 0.0F;
                float topDy = ArmorSkinHead.UNDER_HOOD_MAX_Y_PX / 16.0F - oy;
                float[][] targets = {
                        {expectedHalf, 0, 0}, {-expectedHalf, 0, 0},
                        {0, topDy, 0}, {0, 0, -expectedHalf},
                        {expectedHalf, topDy, expectedHalf}, {-expectedHalf, topDy, expectedHalf},
                        {expectedHalf, topDy, -expectedHalf}, {-expectedHalf, topDy, -expectedHalf}
                };
                for (float[] dir : targets) {
                    float minT = rayMinHitT(headVerts, ox, oy, oz, dir[0], dir[1], dir[2]);
                    if (minT >= 0.0F) {
                        require(minT > 1.0F, "Fitted head protrudes through headwear on " + suit.id()
                                + " (hit ratio=" + minT + ")");
                    }
                }
            } finally {
                cache.remove(suit.id());
            }
        }
        require(openSuitsChecked >= 30, "Expected at least 30 open-headwear suits verified, got " + openSuitsChecked);
        System.out.println("Armor fitted head regression: " + openSuitsChecked
                + " open-headwear suits clear fitted skin head on top, back, sides, and all upper corners.");
    }

    private static float rayMinHitT(List<?> meshVerts, float ox, float oy, float oz,
                                    float dx, float dy, float dz) throws Exception {
        float best = -1.0F;
        for (int i = 0; i + 2 < meshVerts.size(); i += 3) {
            Object va = meshVerts.get(i), vb = meshVerts.get(i + 1), vc = meshVerts.get(i + 2);
            float ax = value(va, "x"), ay = value(va, "y"), az = value(va, "z");
            float e1x = value(vb, "x") - ax, e1y = value(vb, "y") - ay, e1z = value(vb, "z") - az;
            float e2x = value(vc, "x") - ax, e2y = value(vc, "y") - ay, e2z = value(vc, "z") - az;
            float hx = dy * e2z - dz * e2y;
            float hy = dz * e2x - dx * e2z;
            float hz = dx * e2y - dy * e2x;
            float det = e1x * hx + e1y * hy + e1z * hz;
            if (Math.abs(det) < 1.0E-8F) continue;
            float inv = 1.0F / det;
            float sx = ox - ax, sy = oy - ay, sz = oz - az;
            float u = (sx * hx + sy * hy + sz * hz) * inv;
            if (u < -1.0E-4F || u > 1.0F + 1.0E-4F) continue;
            float qx = sy * e1z - sz * e1y;
            float qy = sz * e1x - sx * e1z;
            float qz = sx * e1y - sy * e1x;
            float v = (dx * qx + dy * qy + dz * qz) * inv;
            if (v < -1.0E-4F || u + v > 1.0F + 1.0E-4F) continue;
            float t = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (t > 0.1F && (best < 0.0F || t < best)) best = t;
        }
        return best;
    }

    private static void verify(List<?> trimmed, List<?> original, ArmorSleeveCuff cuff) throws Exception {
        float fingertip = maxY(original);
        float maxAllowedY = Math.min(fingertip, cuff.skinEndY());
        float originalX = center(original, "x");
        float originalZ = center(original, "z");
        require(Math.abs(center(trimmed, "x") - cuff.centerX()) < .000001F, "Hand must follow cuff sideways");
        require(Math.abs(center(trimmed, "z") - cuff.centerZ()) < .000001F, "Hand must follow cuff depth");
        for (Object point : trimmed) {
            float y = value(point, "y");
            float x = value(point, "x");
            float z = value(point, "z");
            require(y >= cuff.skinStartY() && y <= maxAllowedY, "Skin must remain within the exposed arm span");
            require(Math.abs(x - cuff.centerX()) <= cuff.halfWidth() + .000001F,
                    "Skin must fit between the sides of the cuff");
            require(Math.abs(z - cuff.centerZ()) <= cuff.halfDepth() + .000001F,
                    "Skin must fit within the depth of the cuff");
            Object low = null, high = null;
            for (Object source : original) {
                if ((value(source, "x") < originalX) != (x < cuff.centerX())
                        || (value(source, "z") < originalZ) != (z < cuff.centerZ())
                        || value(source, "nx") != value(point, "nx") || value(source, "ny") != value(point, "ny")
                        || value(source, "nz") != value(point, "nz")) continue;
                if (low == null || value(source, "y") < value(low, "y")) low = source;
                if (high == null || value(source, "y") > value(high, "y")) high = source;
            }
            require(low != null && high != null, "Retain original faces and normals");
            float height = value(high, "y") - value(low, "y");
            float t = height == 0 ? 0 : (y - value(low, "y")) / height;
            for (String axis : List.of("u", "v")) {
                float expected = value(low, axis) + t * (value(high, axis) - value(low, axis));
                require(Math.abs(value(point, axis) - expected) < .000001F, "Skin UVs must be cropped, not stretched");
            }
        }
    }

    private static float center(List<?> vertices, String axis) throws Exception {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (Object vertex : vertices) {
            float coordinate = value(vertex, axis);
            min = Math.min(min, coordinate);
            max = Math.max(max, coordinate);
        }
        return (min + max) * .5F;
    }

    private static float maxY(List<?> vertices) throws Exception {
        float max = Float.NEGATIVE_INFINITY;
        for (Object vertex : vertices) max = Math.max(max, value(vertex, "y"));
        return max;
    }

    private static List<?> vertices(ArmorSkinHand mesh) throws Exception {
        var field = ArmorSkinHand.class.getDeclaredField("vertices");
        field.setAccessible(true);
        return (List<?>) field.get(mesh);
    }

    private static float value(Object point, String axis) throws Exception {
        var method = point.getClass().getDeclaredMethod(axis);
        method.setAccessible(true);
        return (float) method.invoke(point);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
