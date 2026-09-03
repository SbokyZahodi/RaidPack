package com.example.examplemod.content;

/** Metadata needed to expose one armor model from the OFT Legacy asset set. */
public record LegacyArmorDefinition(
        String id,
        String displayName,
        String textureDirectory,
        String textureFile,
        String iconFile) {

    public String modelResourcePath() {
        return "models/armor/" + id + "/" + id + ".obj";
    }

    public String textureResourcePath() {
        return "textures/models/armor/" + textureDirectory + "/" + textureFile;
    }

    public String iconResourcePath() {
        return "textures/items/armor/" + iconFile;
    }
}
