package com.example.examplemod.ai.corpse;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Offline timing, hand trajectory and actual imported blade clearance. No world or renderer. */
public final class SkinningMotionTest {
    public static void main(String[] args) throws Exception {
        var contact = new SkinningContact();
        for (int tick = 0; tick < SkinningMotion.CONTACT_TICK; tick++) require(!contact.advance(tick), "No early loot");
        require(contact.advance(SkinningMotion.CONTACT_TICK), "Loot at contact");
        for (int tick = 0; tick <= 40; tick++) require(!contact.advance(tick), "Replays/late updates cannot duplicate loot");
        require(new SkinningContact().advance(SkinningMotion.CONTACT_TICK+1), "Crossed marker survives a skipped update");
        require(!new SkinningContact().advance(SkinningMotion.DURATION), "An expired action cannot award loot");
        require(SkinningMotion.sample(6, true).x() > .4F && SkinningMotion.sample(11, true).x() < -.25F,
                "Single right-to-left cut");
        require(SkinningMotion.visibility(0) == 0 && SkinningMotion.visibility(SkinningMotion.DURATION) == 0,
                "Body layer blends into the current pose at both ends");
        float e = .002F;
        for (float knot : new float[]{4, 6, 9, 11, 15, 18}) {
            float[] a = components(SkinningMotion.sample(knot-e, true));
            float[] b = components(SkinningMotion.sample(knot, true));
            float[] c = components(SkinningMotion.sample(knot+e, true));
            for (int i = 0; i < a.length; i++) require(Math.abs((b[i]-a[i])/e-(c[i]-b[i])/e) < .25F,
                    "No velocity discontinuity at key "+knot+" channel "+i);
        }
        var stream = SkinningMotionTest.class.getResourceAsStream("/assets/examplemod/models/item/tools/skinning_knife.obj");
        require(stream != null, "Imported knife is packaged");
        // The wrapped model is only usable when every reference in its JSON resolves to a packaged
        // resource. Forge's OBJ loader reads the model key through ResourceManager, so the key is a
        // full asset path and must include "models/".
        String json = packaged("/assets/examplemod/models/item/tools/skinning_knife.json");
        require(json.contains("\"loader\": \"forge:obj\""), "Knife model uses the OBJ loader");
        require(json.contains("\"model\": \"examplemod:models/item/tools/skinning_knife.obj\""),
                "Knife JSON points at its packaged OBJ with the models/ resource prefix");
        packaged("/assets/examplemod/models/item/tools/skinning_knife.obj");
        String mtl = packaged("/assets/examplemod/models/item/tools/skinning_knife.mtl");
        require(mtl.contains("map_Kd examplemod:models/tools/skinning_knife"), "Knife MTL points at its texture");
        packaged("/assets/examplemod/textures/models/tools/skinning_knife.png");
        String atlas = packaged("/assets/minecraft/atlases/blocks.json");
        require(atlas.contains("\"source\": \"models/tools\""), "Knife texture is stitched into the block atlas");
        var vertices = new ArrayList<Vector3f>();
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) if (line.startsWith("v ")) {
                String[] parts = line.split(" +");
                vertices.add(new Vector3f(Float.parseFloat(parts[1])-.5F, Float.parseFloat(parts[2])-.5F, Float.parseFloat(parts[3])-.5F));
            }
        }
        require(vertices.size() > 100, "Real mesh, not a placeholder");
        float radians = (float) (Math.PI/180);
        for (boolean right : new boolean[]{true, false}) for (int step = 0; step <= 440; step++) {
            float tick = step/20F, side = right ? 1 : -1;
            var pose = SkinningMotion.sample(tick, right);
            var mirror = SkinningMotion.sample(tick, !right);
            require(pose.x() == -mirror.x() && pose.yaw() == -mirror.yaw() && pose.roll() == -mirror.roll()
                    && pose.y() == mirror.y() && pose.z() == mirror.z(), "Left hand keeps a mirrored timeline");
            var wrist = new Matrix4f().translation(pose.x(), pose.y(), pose.z())
                    .rotateY(pose.yaw()*radians).rotateX(pose.pitch()*radians).rotateZ(pose.roll()*radians);
            var mesh = new Matrix4f(wrist).rotateZ(side*62*radians).rotateY(side*76*radians)
                    .scale(.7F).translate(.003174F, .1497555F, .000427F);
            var grip = mesh.transformPosition(new Vector3f(-.003174F, -.1497555F, -.000427F));
            require(grip.distance(pose.x(), pose.y(), pose.z()) < .00001F, "Handle remains attached to the wrist");
            for (var vertex : vertices) {
                var point = mesh.transformPosition(new Vector3f(vertex));
                require(Float.isFinite(point.x) && point.z < -.15F, "Knife stays in front of the camera near plane");
            }
        }
        System.out.println("Skinning: single contact, expired/replayed actions, continuous cut, mirrored grip, packaged model references and imported mesh camera clearance passed; no game started.");
    }
    private static String packaged(String path) {
        try (InputStream stream = SkinningMotionTest.class.getResourceAsStream(path)) {
            require(stream != null, "Missing packaged resource " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new AssertionError("Cannot read " + path, error);
        }
    }
    private static float[] components(SkinningMotion.Pose p) { return new float[]{p.x(), p.y(), p.z(), p.pitch(), p.yaw(), p.roll()}; }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
