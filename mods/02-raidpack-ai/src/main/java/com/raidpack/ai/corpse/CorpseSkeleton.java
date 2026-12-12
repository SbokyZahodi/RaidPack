package com.raidpack.ai.corpse;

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
                       Vector3f half, boolean active, Vector3f minLimit, Vector3f maxLimit,
                       float density, float stiffness, String role) {
        public Bone(int parent, Vector3f position, Quaternionf rotation, Vector3f center,
                    Vector3f half, boolean active, Vector3f limit, float density) {
            this(parent, position, rotation, center, half, active,
                    new Vector3f(-Math.abs(limit.x), -Math.abs(limit.y), -Math.abs(limit.z)),
                    new Vector3f(Math.abs(limit.x), Math.abs(limit.y), Math.abs(limit.z)),
                    density, 0.0F, "");
        }

        public Bone(int parent, Vector3f position, Quaternionf rotation, Vector3f center,
                    Vector3f half, boolean active, Vector3f limit) {
            this(parent, position, rotation, center, half, active, limit, 1.0F);
        }

        /** Symmetric envelope for legacy callers/tests. */
        public Vector3f limit() {
            return new Vector3f(
                    Math.max(Math.abs(minLimit.x), Math.abs(maxLimit.x)),
                    Math.max(Math.abs(minLimit.y), Math.abs(maxLimit.y)),
                    Math.max(Math.abs(minLimit.z), Math.abs(maxLimit.z)));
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
            String path = "/assets/raidpack/corpse/" + id + ".json";
            try (var input = CorpseSkeleton.class.getResourceAsStream(path)) {
                if (input == null) throw new IllegalStateException("Missing skeleton: " + path);
                var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
                var array = json.getAsJsonArray("bones");
                Bone[] bones = new Bone[array.size()];
                for (int i = 0; i < bones.length; i++) {
                    var b = array.get(i).getAsJsonObject();
                    var q = b.getAsJsonArray("rotation");
                    Vector3f minLimit;
                    Vector3f maxLimit;
                    if (b.has("minLimit") && b.has("maxLimit")
                            && b.get("minLimit").isJsonArray() && b.get("maxLimit").isJsonArray()) {
                        minLimit = vector(b.getAsJsonArray("minLimit"));
                        maxLimit = vector(b.getAsJsonArray("maxLimit"));
                    } else {
                        var limit = b.get("limit");
                        Vector3f sym = limit == null || limit.isJsonNull() ? new Vector3f(0.8F, 0.8F, 0.8F)
                                : limit.isJsonArray() ? vector(limit.getAsJsonArray())
                                : new Vector3f(limit.getAsFloat());
                        minLimit = new Vector3f(-Math.abs(sym.x), -Math.abs(sym.y), -Math.abs(sym.z));
                        maxLimit = new Vector3f(Math.abs(sym.x), Math.abs(sym.y), Math.abs(sym.z));
                    }
                    float density = b.has("density") && !b.get("density").isJsonNull()
                            ? b.get("density").getAsFloat() : 1.0F;
                    if (!(density > 0) || !Float.isFinite(density)) density = 1.0F;
                    float stiffness = b.has("stiffness") && !b.get("stiffness").isJsonNull()
                            ? b.get("stiffness").getAsFloat() : 0.0F;
                    if (!(stiffness >= 0) || !Float.isFinite(stiffness)) stiffness = 0.0F;
                    String role = b.has("role") && !b.get("role").isJsonNull()
                            ? b.get("role").getAsString() : "";
                    bones[i] = new Bone(b.get("parent").getAsInt(), vector(b.getAsJsonArray("position")),
                            new Quaternionf(q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(2).getAsFloat(), q.get(3).getAsFloat()).normalize(),
                            vector(b.getAsJsonArray("center")), vector(b.getAsJsonArray("half")),
                            b.get("active").getAsBoolean(), minLimit, maxLimit, density, stiffness, role);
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
    // Asymmetric anatomical limits (min, max radians):
    //   -X swings limbs forward, +X swings backward; Y twists; Z abducts (+Z right, -Z left).
    // Asymmetric bounds let arms sprawl freely outward/overhead without clipping into the chest,
    // and let hips fold forward naturally during a collapse without snapping legs backwards.
    public static final CorpseSkeleton NPC = new CorpseSkeleton(new Bone[] {
            bone(-1, 0, 1.501F, 0, 0, -.375F, 0, .25F, .375F, .125F,
                    0, 0, 0, 0, 0, 0, 2.6F, 0.0F, "torso"),
            bone(0, 0, 0, 0, 0, .25F, 0, .25F, .25F, .25F,
                    -.52F, -.52F, -.34F, .62F, .52F, .34F, 0.55F, 0.16F, "head"),
            bone(0, .3125F, -.125F, 0, .0625F, -.25F, 0, .125F, .375F, .125F,
                    -1.60F, -.42F, -1.05F, .85F, .42F, 1.45F, 0.95F, 0.08F, "arm_right"),
            bone(0, -.3125F, -.125F, 0, -.0625F, -.25F, 0, .125F, .375F, .125F,
                    -1.60F, -.42F, -1.45F, .85F, .42F, 1.05F, 0.95F, 0.08F, "arm_left"),
            bone(0, .11875F, -.75F, 0, 0, -.375F, 0, .125F, .375F, .125F,
                    -1.15F, -.30F, -.18F, .52F, .30F, .62F, 1.05F, 0.14F, "leg_right"),
            bone(0, -.11875F, -.75F, 0, 0, -.375F, 0, .125F, .375F, .125F,
                    -1.15F, -.30F, -.62F, .52F, .30F, .18F, 1.05F, 0.14F, "leg_left")
    }, 0, 2.001F);

    private static Bone bone(int parent, float x, float y, float z, float cx, float cy, float cz,
                             float hx, float hy, float hz,
                             float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
                             float density, float stiffness, String role) {
        return new Bone(parent, new Vector3f(x, y, z), new Quaternionf(),
                new Vector3f(cx, cy, cz), new Vector3f(hx, hy, hz), true,
                new Vector3f(minX, minY, minZ), new Vector3f(maxX, maxY, maxZ),
                density, stiffness, role);
    }
}
