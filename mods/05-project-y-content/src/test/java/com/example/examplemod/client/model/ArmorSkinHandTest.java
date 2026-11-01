package com.example.examplemod.client.model;

import com.example.examplemod.content.LegacyArmorBalance;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Geometry/UV regression only: no client, renderer, world or GL is started. */
public final class ArmorSkinHandTest {
    public static void main(String[] args) throws Exception {
        int covered = 0, exposed = 0;
        var parse = LegacyArmorModel.class.getDeclaredMethod("parse", BufferedReader.class);
        parse.setAccessible(true);
        for (boolean slim : new boolean[]{false, true}) {
            ModelPart skin = PlayerModel.createMesh(CubeDeformation.NONE, slim).getRoot().bake(64, 64);
            for (String side : List.of("right", "left")) {
                ModelPart arm = skin.getChild(side + "_arm");
                var original = vertices(ArmorSkinHand.bake(arm, 0));
                float fingertip = maxY(original);
                require(original.size() == 24, "Whole bare arm must keep six quads");
                require(vertices(ArmorSkinHand.bake(arm, .8F)).isEmpty(), "Gloves must hide the skin");
                var trimmed = vertices(ArmorSkinHand.bake(arm, .7F));
                require(trimmed.size() == 20, "Open cuff must keep four sides and the original hand end");
                verify(trimmed, original, .7F);
                for (var suit : LegacyArmorBalance.DEFINITIONS) {
                    Object parsed;
                    try (var reader = new BufferedReader(new InputStreamReader(
                            ArmorSkinHandTest.class.getResourceAsStream("/assets/examplemod/" + suit.modelResourcePath()),
                            StandardCharsets.UTF_8))) {
                        parsed = parse.invoke(null, reader);
                    }
                    var accessor = parsed.getClass().getDeclaredMethod(side + "SkinStart");
                    accessor.setAccessible(true);
                    float cuff = (float) accessor.invoke(parsed);
                    var hand = vertices(ArmorSkinHand.bake(arm, cuff));
                    verify(hand, original, cuff);
                    if (suit.id().equals("bronj")) {
                        require(cuff == 0 && hand.size() == 24, "Sleeveless vest must retain the bare arm");
                    } else if (cuff >= fingertip) {
                        require(hand.isEmpty(), "Covered skin must not leak from " + suit.id());
                        covered++;
                    } else {
                        require(!hand.isEmpty(), "Uncovered hand must remain for " + suit.id());
                        exposed++;
                    }
                }
            }
        }
        require(covered > 0 && exposed > 0, "Exercise gloves and short cuffs on real suits");
        System.out.println("Armor skin regression: " + LegacyArmorBalance.DEFINITIONS.size()
                + " suits, both arms, classic/slim; covered skin removed, exposed hands and original UVs retained. No game/GL started.");
    }

    private static void verify(List<?> trimmed, List<?> original, float cuff) throws Exception {
        float fingertip = maxY(original);
        for (Object point : trimmed) {
            float y = value(point, "y");
            require(y >= cuff && y <= fingertip, "Skin must remain between cuff and original fingertip");
            Object low = null, high = null;
            for (Object source : original) {
                if (value(source, "x") != value(point, "x") || value(source, "z") != value(point, "z")
                        || value(source, "nx") != value(point, "nx") || value(source, "ny") != value(point, "ny")
                        || value(source, "nz") != value(point, "nz")) continue;
                if (low == null || value(source, "y") < value(low, "y")) low = source;
                if (high == null || value(source, "y") > value(high, "y")) high = source;
            }
            require(low != null && high != null, "Retain original arm silhouette and normals");
            float height = value(high, "y") - value(low, "y");
            float t = height == 0 ? 0 : (y - value(low, "y")) / height;
            for (String axis : List.of("u", "v")) {
                float expected = value(low, axis) + t * (value(high, axis) - value(low, axis));
                require(Math.abs(value(point, axis) - expected) < .000001F, "Skin UVs must be cropped, not stretched");
            }
        }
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
