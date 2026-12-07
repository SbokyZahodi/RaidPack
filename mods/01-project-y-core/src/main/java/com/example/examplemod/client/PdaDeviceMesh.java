package com.example.examplemod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Authored case mesh and palm anchors. Parsing is independent of Minecraft/GL. */
final class PdaDeviceMesh {
    static final String RESOURCE = "/assets/examplemod/models/pda/field_terminal.json";

    record Vertex(float x, float y, float z, float u, float v) { }
    record Material(String name, String texture, int red, int green, int blue) { }
    record Face(String part, int material, List<Vertex> vertices, float nx, float ny, float nz) { }
    record Grip(float x, float drop, float z, float roll, float pitch) { }

    final float glassHalfWidth, glassHalfHeight, glassZ;
    final Grip grip;
    final List<Material> materials;
    final List<Face> faces;
    final List<List<Face>> materialFaces;

    private PdaDeviceMesh(float glassHalfWidth, float glassHalfHeight, float glassZ,
                           Grip grip, List<Material> materials, List<Face> faces) {
        this.glassHalfWidth = glassHalfWidth;
        this.glassHalfHeight = glassHalfHeight;
        this.glassZ = glassZ;
        this.grip = grip;
        this.materials = List.copyOf(materials);
        this.faces = List.copyOf(faces);
        List<List<Face>> groups = new ArrayList<>();
        for (int i = 0; i < materials.size(); i++) {
            int material = i;
            groups.add(faces.stream().filter(face -> face.material() == material).toList());
        }
        materialFaces = List.copyOf(groups);
    }

    static PdaDeviceMesh bundled() { return Holder.MESH; }

    private static final class Holder {
        private static final PdaDeviceMesh MESH = load();
        private static PdaDeviceMesh load() {
            try (var stream = PdaDeviceMesh.class.getResourceAsStream(RESOURCE)) {
                if (stream == null) throw new IOException("Missing bundled PDA mesh " + RESOURCE);
                try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    return read(reader);
                }
            } catch (IOException | RuntimeException exception) {
                throw new IllegalStateException("Cannot load authored RaidPack PDA mesh", exception);
            }
        }
    }

    static PdaDeviceMesh read(Reader reader) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        if (root.get("format").getAsInt() != 1) throw new IllegalArgumentException("Unknown PDA mesh format");
        JsonObject glass = root.getAsJsonObject("glass"), grip = root.getAsJsonObject("grip");
        List<Material> materials = new ArrayList<>();
        for (var element : root.getAsJsonArray("materials")) {
            JsonObject value = element.getAsJsonObject();
            var color = value.getAsJsonArray("color");
            int red = color.get(0).getAsInt(), green = color.get(1).getAsInt(), blue = color.get(2).getAsInt();
            if (Math.min(red, Math.min(green, blue)) < 0 || Math.max(red, Math.max(green, blue)) > 255)
                throw new IllegalArgumentException("PDA material color outside RGB range");
            materials.add(new Material(value.get("name").getAsString(), value.get("texture").getAsString(), red, green, blue));
        }
        if (materials.isEmpty() || materials.size() > 16) throw new IllegalArgumentException("Invalid PDA materials");
        List<Face> faces = new ArrayList<>();
        for (var element : root.getAsJsonArray("faces")) {
            JsonObject value = element.getAsJsonObject();
            int material = value.get("material").getAsInt();
            if (material < 0 || material >= materials.size()) throw new IllegalArgumentException("Invalid PDA material index");
            List<Vertex> vertices = new ArrayList<>();
            for (var raw : value.getAsJsonArray("vertices")) {
                var v = raw.getAsJsonArray();
                float x = v.get(0).getAsFloat(), y = v.get(1).getAsFloat(), z = v.get(2).getAsFloat();
                float u = v.get(3).getAsFloat(), w = v.get(4).getAsFloat();
                if (!Float.isFinite(x + y + z + u + w) || u < 0 || u > 1 || w < 0 || w > 1)
                    throw new IllegalArgumentException("Invalid PDA position/UV");
                vertices.add(new Vertex(x, y, z, u, w));
            }
            if (vertices.size() != 3 && vertices.size() != 4) throw new IllegalArgumentException("PDA faces must be triangles or quads");
            Vertex a = vertices.get(0), b = vertices.get(1), c = vertices.get(2);
            float ux = b.x-a.x, uy = b.y-a.y, uz = b.z-a.z;
            float vx = c.x-a.x, vy = c.y-a.y, vz = c.z-a.z;
            float nx = uy*vz-uz*vy, ny = uz*vx-ux*vz, nz = ux*vy-uy*vx;
            float length = (float) Math.sqrt(nx*nx+ny*ny+nz*nz);
            if (length < 1e-7F) throw new IllegalArgumentException("Degenerate PDA face");
            faces.add(new Face(value.get("part").getAsString(), material, List.copyOf(vertices), nx/length, ny/length, nz/length));
        }
        if (faces.isEmpty() || faces.size() > 2000) throw new IllegalArgumentException("PDA mesh exceeds face budget");
        return new PdaDeviceMesh(glass.get("halfWidth").getAsFloat(), glass.get("halfHeight").getAsFloat(), glass.get("z").getAsFloat(),
                new Grip(grip.get("x").getAsFloat(), grip.get("drop").getAsFloat(), grip.get("z").getAsFloat(),
                        grip.get("roll").getAsFloat(), grip.get("pitch").getAsFloat()), materials, faces);
    }
}
