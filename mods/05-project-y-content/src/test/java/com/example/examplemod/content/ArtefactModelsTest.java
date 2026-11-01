package com.example.examplemod.content;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Every artefact keeps both visual forms: a flat verified icon for the GUI and
 * a {@code forge:obj} mesh for the world. Offline check, no Minecraft/Forge.
 */
public final class ArtefactModelsTest {
    private ArtefactModelsTest() {
    }

    public static void main(String[] args) {
        int checked = 0;
        for (ArtefactCatalog.Entry entry : ArtefactCatalog.entries()) {
            String id = entry.id();
            String icon = read("/assets/examplemod/models/item/artefact_" + id + ".json");
            check(icon.contains("\"parent\": \"minecraft:item/generated\""),
                    id + ": item model must stay a generated icon");
            check(icon.contains("\"layer0\": \"examplemod:item/artefact/" + id + "\""),
                    id + ": item model must use the verified pack icon");
            check(!icon.contains("forge:obj"),
                    id + ": item model must not replace the GUI icon with the mesh");

            String mesh = read("/assets/examplemod/models/item/artefacts/" + id + ".json");
            check(mesh.contains("\"loader\": \"forge:obj\""),
                    id + ": world model must use forge:obj");
            check(mesh.contains("examplemod:models/item/artefacts/" + id + ".obj"),
                    id + ": world model must reference its OBJ file");
            check(exists("/assets/examplemod/models/item/artefacts/" + id + ".obj"),
                    id + ": OBJ file must exist");
            check(exists("/assets/examplemod/textures/item/artefact/" + id + ".png"),
                    id + ": verified icon PNG must exist");
            checked++;
        }
        check(checked == 59, "expected 59 artefacts, got " + checked);
        for (String id : Stalcraft2019Artefacts.IDS) {
            check(ArtefactCatalog.entry(id).price() > 0, id + ": imported item has economy metadata");
        }
        System.out.println("Artefact models: " + checked
                + " flat GUI icons and forge:obj world meshes passed (no Minecraft started).");
    }

    private static String read(String path) {
        try (InputStream stream = ArtefactModelsTest.class.getResourceAsStream(path)) {
            check(stream != null, "missing resource " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new AssertionError("cannot read " + path, exception);
        }
    }

    private static boolean exists(String path) {
        try (InputStream stream = ArtefactModelsTest.class.getResourceAsStream(path)) {
            return stream != null;
        } catch (IOException exception) {
            return false;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
