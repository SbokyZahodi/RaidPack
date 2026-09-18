package com.example.examplemod.content;

import com.example.examplemod.armor.ArmorStats;

/**
 * Metadata needed to expose one armor model from the OFT Legacy asset set.
 *
 * <p>Gameplay numbers live in {@link ArmorStats}: {@code defense}/
 * {@code toughness} feed vanilla armor through the detached card,
 * {@code bullet}/{@code mutant} feed the extra split in
 * {@code ArmorProtectionEvents}, and the four infection fractions filter
 * contamination ticks in {@code PlayerInfections}.</p>
 */
public record LegacyArmorDefinition(
        String id,
        String displayName,
        String textureDirectory,
        String textureFile,
        String iconFile,
        ArmorStats stats) {

    public LegacyArmorDefinition {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("armor id must not be blank");
        }
        if (stats == null) {
            throw new IllegalArgumentException("armor stats must not be null: " + id);
        }
    }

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
