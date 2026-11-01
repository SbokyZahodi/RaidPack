package com.example.examplemod.ai.corpse;

import com.google.gson.JsonParser;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Immutable-by-convention rig assets shared by server physics and client skinning. */
public final class CorpseSkeleton {
    public record Bone(int parent, Vector3f position, Quaternionf rotation, Vector3f center,
                       Vector3f half, boolean active, Vector3f limit, float density) {
        public Bone(int parent, Vector3f position, Quaternionf rotation, Vector3f center,
                    Vector3f half, boolean active, Vector3f limit) {
            this(parent, position, rotation, center, half, active, limit, 1.0F);
        }
    }
    public final Bone[] bones;
    public final Vector3f[] restPosition;
    public final Quaternionf[] restRotation;
    public final int[] bodyParent;
    public final float minY, height;
    private static final Map<String, CorpseSkeleton> CACHE = new HashMap<>();

    public CorpseSkeleton(Bone[] bones, float minY, float height) {
        this.bones = bones;
        this.minY = minY;
        this.height = height;
        restPosition = new Vector3f[bones.length];
        restRotation = new Quaternionf[bones.length];
        bodyParent = new int[bones.length];
        int rootBody = -1;
        for (int i = 0; i < bones.length; i++) {
            Bone bone = bones[i];
            if (bone.parent >= i || bone.parent < -1) throw new IllegalArgumentException("Bone hierarchy");
            restPosition[i] = new Vector3f(bone.position);
            restRotation[i] = new Quaternionf(bone.rotation);
            if (bone.parent >= 0) {
                restPosition[i].rotate(restRotation[bone.parent]).add(restPosition[bone.parent]);
                restRotation[bone.parent].mul(restRotation[i], restRotation[i]);
            }
            int parent = bone.parent;
            while (parent >= 0 && !bones[parent].active) parent = bones[parent].parent;
            bodyParent[i] = parent >= 0 ? parent : rootBody;
            if (bone.active && rootBody < 0) rootBody = i;
        }
        if (rootBody < 0) throw new IllegalArgumentException("Skeleton has no bodies");
    }

    public static synchronized CorpseSkeleton mutant(String kind) {
        return CACHE.computeIfAbsent(kind, id -> {
            if (!id.matches("[a-z_]+")) throw new IllegalArgumentException("Invalid corpse kind");
            String path = "/assets/examplemod/corpse/" + id + ".json";
            try (var input = CorpseSkeleton.class.getResourceAsStream(path)) {
                if (input == null) throw new IllegalStateException("Missing skeleton: " + path);
                var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
                var array = json.getAsJsonArray("bones");
                Bone[] bones = new Bone[array.size()];
                for (int i = 0; i < bones.length; i++) {
                    var b = array.get(i).getAsJsonObject();
                    var q = b.getAsJsonArray("rotation");
                    // Per-axis joint limits in radians; older assets carry one
                    // scalar for every axis.
                    var limit = b.get("limit");
                    Vector3f limits = limit == null || limit.isJsonNull() ? new Vector3f(1.6F, 1.6F, 1.6F)
                            : limit.isJsonArray() ? vector(limit.getAsJsonArray())
                            : new Vector3f(limit.getAsFloat());
                    float density = b.has("density") && !b.get("density").isJsonNull()
                            ? b.get("density").getAsFloat() : 1.0F;
                    if (!(density > 0) || !Float.isFinite(density)) density = 1.0F;
                    bones[i] = new Bone(b.get("parent").getAsInt(), vector(b.getAsJsonArray("position")),
                            new Quaternionf(q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(2).getAsFloat(), q.get(3).getAsFloat()).normalize(),
                            vector(b.getAsJsonArray("center")), vector(b.getAsJsonArray("half")),
                            b.get("active").getAsBoolean(), limits, density);
                }
                return new CorpseSkeleton(bones, json.get("minY").getAsFloat(), json.get("height").getAsFloat());
            } catch (java.io.IOException e) { throw new IllegalStateException("Cannot load " + path, e); }
        });
    }

    private static Vector3f vector(com.google.gson.JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    // Body, head, right arm, left arm, right leg, left leg. Minecraft model pixels / 16,
    // converted to world axes (-X, -Y, +Z). Clothing and armor use these same six bones.
    // Limits are per-axis radians: X swings the limb forward/back, Y twists it,
    // Z spreads it sideways. Shoulders can release outward and lag behind the
    // fall; hips remain narrower because this rig has no elbows or knees.
    // Keep every swing below a right angle: whole limbs must not fold back
    // through the torso in this unsplit rig.
    //
    // Mass distribution is tuned for stability, not raw volume: the torso is the
    // heavy root that drags the limbs, the head is light so the neck never stretches.
    // Without this the volumetric head (~33% heavier than the torso) tears the neck
    // joint on the first ground impact and the legs follow it apart.
    public static final CorpseSkeleton NPC = new CorpseSkeleton(new Bone[] {
            bone(-1, 0, 1.501F, 0, 0, -.375F, 0, .25F, .375F, .125F, 0, 0, 0, 2.4F),
            bone(0, 0, 0, 0, 0, .25F, 0, .25F, .25F, .25F, .5F, .35F, .3F, 0.55F),
            bone(0, .3125F, -.125F, 0, .0625F, -.25F, 0, .125F, .375F, .125F, 1.3F, .3F, 1.1F, 1.0F),
            bone(0, -.3125F, -.125F, 0, -.0625F, -.25F, 0, .125F, .375F, .125F, 1.3F, .3F, 1.1F, 1.0F),
            bone(0, .11875F, -.75F, 0, 0, -.375F, 0, .125F, .375F, .125F, .6F, .22F, .35F, 1.15F),
            bone(0, -.11875F, -.75F, 0, 0, -.375F, 0, .125F, .375F, .125F, .6F, .22F, .35F, 1.15F)
    }, 0, 2.001F);

    private static Bone bone(int parent, float x, float y, float z, float cx, float cy, float cz,
                             float hx, float hy, float hz, float lx, float ly, float lz, float density) {
        return new Bone(parent, new Vector3f(x, y, z), new Quaternionf(),
                new Vector3f(cx, cy, cz), new Vector3f(hx, hy, hz), true, new Vector3f(lx, ly, lz), density);
    }
}
