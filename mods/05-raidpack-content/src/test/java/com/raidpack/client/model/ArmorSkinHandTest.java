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
                    require(model.head.visible == !(id.equals("sc2019_25040") || id.equals("sc2019_25045")),
                            "Full masks hide the skin head and open hoods preserve the face: " + id);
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
