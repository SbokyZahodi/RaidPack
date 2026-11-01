package com.example.examplemod.content;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.armor.Stalcraft2019ArmorData;

/**
 * Metadata needed to expose one armor model from the OFT Legacy asset set.
 *
 * <p>Gameplay numbers live in {@link ArmorStats}: {@code bullet}/
 * {@code mutant} feed the extra split in
 * {@code ArmorProtectionEvents}, and the four infection fractions filter
 * contamination ticks in {@code PlayerInfections}. Suits carry no vanilla
 * armor points.</p>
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
        if (ArmorProfile.get(id) == null) {
            throw new IllegalArgumentException("armor profile must exist: " + id);
        }
    }

    public ArmorProfile profile() {
        return ArmorProfile.get(id);
    }

    public String modelResourcePath() {
        String model = Stalcraft2019ArmorData.modelId(id);
        return "models/armor/" + model + "/" + model + ".obj";
    }

    public String textureResourcePath() {
        return "textures/models/armor/" + textureDirectory + "/" + textureFile;
    }

    public String iconResourcePath() {
        return "textures/items/armor/" + iconFile;
    }
}
