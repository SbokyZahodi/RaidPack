package com.example.examplemod.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight OBJ renderer for humanoid armor. The source meshes are authored
 * in world-sized coordinates and split into the same body-part groups used by
 * the OFT Legacy renderer.
 */
public final class LegacyArmorModel extends Model {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float MODEL_SCALE = 1.0F / 16.0F;
    private static final float MODEL_Y_OFFSET = 24.2F * MODEL_SCALE;
    private static final float FIT_SCALE = 1.015F;
    /** Slightly expanded modern armor shell for the torso and limbs. */
    private static final float MODERN_ARMOR_SHELL = 0.875F * MODEL_SCALE;
    /** Helmets need extra clearance for the player's enlarged hat layer. */
    private static final float HELMET_ARMOR_SHELL = 1.25F * MODEL_SCALE;
    private static final Set<String> HUMANOID_GROUPS = Set.of(
            "head", "body", "arm_r", "arm_l", "leg_r", "leg_l");
    private static final Map<String, ParsedModel> CACHE = new ConcurrentHashMap<>();

    private final String modelId;
    private final String modelResourcePath;
    private HumanoidModel<?> poseSource;

    public LegacyArmorModel(String modelId, String modelResourcePath) {
        super(RenderType::armorCutoutNoCull);
        this.modelId = modelId;
        this.modelResourcePath = modelResourcePath;
    }

    public void setPoseSource(HumanoidModel<?> poseSource) {
        this.poseSource = poseSource;
    }

    /** Renders one authored arm into Forge's already-positioned first-person arm matrix. */
    public void renderFirstPersonArm(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                     HumanoidArm arm) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        String suffix = arm == HumanoidArm.RIGHT ? "_r" : "_l";
        MeshGroup armGroup = model.groups.get("arm" + suffix);
        MeshGroup servoGroup = model.groups.get("servo" + suffix);
        if ((armGroup == null || armGroup.vertices.isEmpty())
                && (servoGroup == null || servoGroup.vertices.isEmpty())) {
            return;
        }

        poseStack.pushPose();
        // RenderArmEvent carries the same matrix that vanilla passes to the
        // player arm ModelPart. OFT arm vertices are already authored in the
        // complete player coordinate space, so no third-person limb pivot is
        // applied here.
        applyLegacyModelTransform(poseStack);
        int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        if (armGroup != null && !armGroup.vertices.isEmpty()) {
            emitGroup(poseStack, consumer, packedLight, overlay,
                    armGroup, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        if (servoGroup != null && !servoGroup.vertices.isEmpty()) {
            emitGroup(poseStack, consumer, packedLight, overlay,
                    servoGroup, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        poseStack.popPose();
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                               int packedOverlay, float red, float green, float blue, float alpha) {
        HumanoidModel<?> humanoid = poseSource;
        if (humanoid == null) {
            return;
        }

        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        if (model.groups.isEmpty()) {
            return;
        }

        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.head,
                model.groups.get("head"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("body"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightArm,
                model.groups.get("arm_r"), -5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftArm,
                model.groups.get("arm_l"), 5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightLeg,
                model.groups.get("leg_r"), -1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftLeg,
                model.groups.get("leg_l"), 1.9F, 12.0F, 0.0F, red, green, blue, alpha);

        // The old renderer deforms these groups with physics. Their neutral
        // pose is already authored in player/world space, so keeping the same
        // part pivots here restores the visible shoulder, leg and hose pieces
        // without the double translation that caused the original breakage.
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightArm,
                model.groups.get("servo_r"), -5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftArm,
                model.groups.get("servo_l"), 5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightLeg,
                model.groups.get("servo_leg_r"), -1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftLeg,
                model.groups.get("servo_leg_l"), 1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("servo"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("hoses"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
    }

    private static void renderGroup(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                    int packedOverlay, ModelPart part, MeshGroup group,
                                    float offsetX, float offsetY, float offsetZ,
                                    float red, float green, float blue, float alpha) {
        if (part == null || group == null || group.vertices.isEmpty()) {
            return;
        }

        poseStack.pushPose();
        // OBJ vertices are already authored in the common player coordinate
        // space. ModelPart supplies the actual limb pivot; the legacy offset
        // is only the inverse pivot translation used after its rotation.
        part.translateAndRotate(poseStack);
        poseStack.translate(-offsetX * MODEL_SCALE, -offsetY * MODEL_SCALE, -offsetZ * MODEL_SCALE);
        applyLegacyModelTransform(poseStack);
        emitGroup(poseStack, consumer, packedLight, packedOverlay, group, red, green, blue, alpha);
        poseStack.popPose();
    }

    private static void applyLegacyModelTransform(PoseStack poseStack) {
        poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
        poseStack.translate(0.0D, -MODEL_Y_OFFSET, 0.0D);
        poseStack.scale(FIT_SCALE, FIT_SCALE, FIT_SCALE);
    }

    private static void emitGroup(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                  int packedOverlay, MeshGroup group,
                                  float red, float green, float blue, float alpha) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f poseMatrix = pose.pose();
        Matrix3f normalMatrix = pose.normal();
        // armorCutoutNoCull is backed by a QUADS buffer, while OFT OBJ meshes
        // contain triangles. Sending a raw stream of three vertices makes the
        // buffer join every fourth vertex to the next source triangle, which
        // produces the large random triangular holes seen in game. Repeat the
        // last corner so every OBJ triangle occupies exactly one degenerate
        // quad and is triangulated without crossing face boundaries.
        for (int index = 0; index + 2 < group.vertices.size(); index += 3) {
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 1),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 2),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 2),
                    packedLight, packedOverlay, red, green, blue, alpha);
        }
    }

    private static void emitVertex(VertexConsumer consumer, Matrix4f poseMatrix, Matrix3f normalMatrix,
                                   MeshVertex vertex, int packedLight, int packedOverlay,
                                   float red, float green, float blue, float alpha) {
        consumer.vertex(poseMatrix, vertex.x, vertex.y, vertex.z)
                .color(red, green, blue, alpha)
                .uv(vertex.u, vertex.v)
                .overlayCoords(packedOverlay)
                .uv2(packedLight)
                .normal(normalMatrix, vertex.nx, vertex.ny, vertex.nz)
                .endVertex();
    }

    private static ParsedModel loadModel(String resourcePath) {
        ResourceLocation resourceLocation = new ResourceLocation("examplemod", resourcePath);
        try {
            Optional<Resource> resource = net.minecraft.client.Minecraft.getInstance()
                    .getResourceManager().getResource(resourceLocation);
            if (resource.isEmpty()) {
                return ParsedModel.EMPTY;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    resource.get().open(), StandardCharsets.UTF_8))) {
                ParsedModel model = parse(reader);
                LOGGER.debug("Loaded OFT Legacy armor model {} with groups {}", resourceLocation,
                        model.groups.keySet());
                return model;
            }
        } catch (Exception exception) {
            LOGGER.error("Could not load OFT Legacy armor model {}", resourceLocation, exception);
            return ParsedModel.EMPTY;
        }
    }

    private static ParsedModel parse(BufferedReader reader) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<float[]> texCoords = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, MeshGroup> groups = new HashMap<>();
        String currentGroup = "default";
        groups.put(currentGroup, new MeshGroup());

        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            switch (tokens[0]) {
                case "v" -> {
                    if (tokens.length >= 4) {
                        positions.add(new float[]{parseFloat(tokens[1]), parseFloat(tokens[2]), parseFloat(tokens[3])});
                    }
                }
                case "vt" -> {
                    if (tokens.length >= 3) {
                        texCoords.add(new float[]{parseFloat(tokens[1]), 1.0F - parseFloat(tokens[2])});
                    }
                }
                case "vn" -> {
                    if (tokens.length >= 4) {
                        normals.add(new float[]{parseFloat(tokens[1]), parseFloat(tokens[2]), parseFloat(tokens[3])});
                    }
                }
                case "o", "g" -> {
                    if (tokens.length >= 2) {
                        currentGroup = normalizeGroupName(tokens[1]);
                        groups.computeIfAbsent(currentGroup, ignored -> new MeshGroup());
                    }
                }
                case "f" -> {
                    if (tokens.length >= 4) {
                        MeshGroup group = groups.computeIfAbsent(currentGroup, ignored -> new MeshGroup());
                        FaceVertex first = parseFaceVertex(tokens[1], positions, texCoords, normals);
                        for (int i = 2; i + 1 < tokens.length; i++) {
                            FaceVertex second = parseFaceVertex(tokens[i], positions, texCoords, normals);
                            FaceVertex third = parseFaceVertex(tokens[i + 1], positions, texCoords, normals);
                            if (first != null && second != null && third != null) {
                                addTriangle(group, first, second, third);
                            }
                        }
                    }
                }
                default -> {
                    // mtllib/usemtl/smoothing and exporter metadata are not
                    // needed because HumanoidArmorLayer supplies the texture.
                }
            }
        }

        groups.remove("default");
        groups.values().removeIf(group -> group.vertices.isEmpty());
        groups.forEach((name, group) -> {
            if (HUMANOID_GROUPS.contains(name)) {
                group.expandAsModernArmorShell(
                        "head".equals(name) ? HELMET_ARMOR_SHELL : MODERN_ARMOR_SHELL);
            }
        });
        return new ParsedModel(groups);
    }

    private static void addTriangle(MeshGroup group, FaceVertex first, FaceVertex second, FaceVertex third) {
        float[] normal = first.normal != null ? first.normal : faceNormal(first.position, second.position, third.position);
        group.vertices.add(first.toMeshVertex(normal));
        group.vertices.add(second.toMeshVertex(normal));
        group.vertices.add(third.toMeshVertex(normal));
    }

    private static FaceVertex parseFaceVertex(String token, List<float[]> positions,
                                              List<float[]> texCoords, List<float[]> normals) {
        String[] indices = token.split("/", -1);
        int positionIndex = resolveIndex(indices[0], positions.size());
        if (positionIndex < 0 || positionIndex >= positions.size()) {
            return null;
        }
        int texCoordIndex = indices.length > 1 && !indices[1].isEmpty()
                ? resolveIndex(indices[1], texCoords.size()) : -1;
        int normalIndex = indices.length > 2 && !indices[2].isEmpty()
                ? resolveIndex(indices[2], normals.size()) : -1;
        float[] uv = texCoordIndex >= 0 && texCoordIndex < texCoords.size()
                ? texCoords.get(texCoordIndex) : new float[]{0.5F, 0.5F};
        float[] normal = normalIndex >= 0 && normalIndex < normals.size() ? normals.get(normalIndex) : null;
        return new FaceVertex(positions.get(positionIndex), uv, normal);
    }

    private static int resolveIndex(String token, int size) {
        try {
            int index = Integer.parseInt(token);
            return index < 0 ? size + index : index - 1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static float[] faceNormal(float[] first, float[] second, float[] third) {
        float ax = second[0] - first[0];
        float ay = second[1] - first[1];
        float az = second[2] - first[2];
        float bx = third[0] - first[0];
        float by = third[1] - first[1];
        float bz = third[2] - first[2];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        return length > 1.0E-6F ? new float[]{nx / length, ny / length, nz / length}
                : new float[]{0.0F, 1.0F, 0.0F};
    }

    private static float parseFloat(String value) {
        return Float.parseFloat(value);
    }

    private static String normalizeGroupName(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).trim();
        int dot = normalized.lastIndexOf('.');
        if (dot > 0 && normalized.substring(dot + 1).chars().allMatch(Character::isDigit)) {
            normalized = normalized.substring(0, dot);
        }
        return normalized;
    }

    private record ParsedModel(Map<String, MeshGroup> groups) {
        private static final ParsedModel EMPTY = new ParsedModel(Map.of());
    }

    private static final class MeshGroup {
        private final List<MeshVertex> vertices = new ArrayList<>();

        /**
         * The OFT meshes were authored directly on the old player body. A
         * modern skin has additional outer cubes, so an unchanged import is
         * depth-hidden by the player's hat, jacket, sleeves and pants. Bake a
         * small, topology-preserving expansion around each rigid body group;
         * unlike a global render scale this does not move the limb pivots.
         */
        private void expandAsModernArmorShell(float shellExpansion) {
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            float maxZ = Float.NEGATIVE_INFINITY;
            for (MeshVertex vertex : vertices) {
                minX = Math.min(minX, vertex.x);
                minY = Math.min(minY, vertex.y);
                minZ = Math.min(minZ, vertex.z);
                maxX = Math.max(maxX, vertex.x);
                maxY = Math.max(maxY, vertex.y);
                maxZ = Math.max(maxZ, vertex.z);
            }

            float centerX = (minX + maxX) * 0.5F;
            float centerY = (minY + maxY) * 0.5F;
            float centerZ = (minZ + maxZ) * 0.5F;
            float scaleX = shellScale(maxX - centerX, shellExpansion);
            float scaleY = shellScale(maxY - centerY, shellExpansion);
            float scaleZ = shellScale(maxZ - centerZ, shellExpansion);
            vertices.replaceAll(vertex -> {
                float normalX = vertex.nx / scaleX;
                float normalY = vertex.ny / scaleY;
                float normalZ = vertex.nz / scaleZ;
                float normalLength = (float) Math.sqrt(
                        normalX * normalX + normalY * normalY + normalZ * normalZ);
                if (normalLength > 1.0E-6F) {
                    normalX /= normalLength;
                    normalY /= normalLength;
                    normalZ /= normalLength;
                }
                return new MeshVertex(
                        centerX + (vertex.x - centerX) * scaleX,
                        centerY + (vertex.y - centerY) * scaleY,
                        centerZ + (vertex.z - centerZ) * scaleZ,
                        vertex.u, vertex.v, normalX, normalY, normalZ);
            });
        }

        private static float shellScale(float radius, float shellExpansion) {
            return radius > 1.0E-5F ? (radius + shellExpansion) / radius : 1.0F;
        }
    }

    private record FaceVertex(float[] position, float[] uv, float[] normal) {
        private MeshVertex toMeshVertex(float[] fallbackNormal) {
            float[] selectedNormal = normal == null ? fallbackNormal : normal;
            return new MeshVertex(position[0], position[1], position[2], uv[0], uv[1],
                    selectedNormal[0], selectedNormal[1], selectedNormal[2]);
        }
    }

    private record MeshVertex(float x, float y, float z, float u, float v,
                              float nx, float ny, float nz) {
    }
}
