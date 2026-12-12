package com.raidpack.content;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorStats;
import com.raidpack.armor.Stalcraft2019ArmorData;

import java.util.Map;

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

    /** Identical armor OBJ meshes deduplicated onto a single shared model folder. */
    private static final Map<String, String> SHARED_MODEL_IDS = Map.ofEntries(
            Map.entry("sc2019_25002", "sc2019_25000"),
            Map.entry("sc2019_25004", "sc2019_25000"),
            Map.entry("sc2019_25010", "sc2019_25000"),
            Map.entry("sc2019_25011", "sc2019_25000"),
            Map.entry("sc2019_25032", "sc2019_25031"),
            Map.entry("sc2019_25042", "sc2019_25041"),
            Map.entry("sc2019_25051", "sc2019_25050"),
            Map.entry("sc2019_25053", "sc2019_25052"),
            Map.entry("sc2019_25055", "sc2019_25054"),
            Map.entry("sc2019_25060", "sc2019_25054"),
            Map.entry("sc2019_25061", "sc2019_25054"),
            Map.entry("sc2019_25062", "sc2019_25054"),
            Map.entry("sc2019_25063", "sc2019_25054"),
            Map.entry("sc2019_25071", "sc2019_25070"),
            Map.entry("sc2019_25076", "sc2019_25075"),
            Map.entry("sc2019_25080", "sc2019_25033"),
            Map.entry("sc2019_25081", "sc2019_25034"),
            Map.entry("sc2019_25082", "sc2019_25035"),
            Map.entry("sc2019_25083", "sc2019_25041"),
            Map.entry("sc2019_25084", "sc2019_25050"),
            Map.entry("sc2019_25085", "sc2019_25052"),
            Map.entry("sc2019_25086", "sc2019_25075"),
            Map.entry("sc2019_25087", "sc2019_25070"),
            Map.entry("sc2019_25090", "sc2019_25033"),
            Map.entry("sc2019_25091", "sc2019_25034"),
            Map.entry("sc2019_25092", "sc2019_25035"),
            Map.entry("sc2019_25093", "sc2019_25041"),
            Map.entry("sc2019_25094", "sc2019_25050"),
            Map.entry("sc2019_25095", "sc2019_25052"),
            Map.entry("sc2019_25096", "sc2019_25075"),
            Map.entry("sc2019_25097", "sc2019_25070"),
            Map.entry("sc2019_25100", "sc2019_25033"),
            Map.entry("sc2019_25101", "sc2019_25034"),
            Map.entry("sc2019_25102", "sc2019_25035"),
            Map.entry("sc2019_25103", "sc2019_25041"),
            Map.entry("sc2019_25104", "sc2019_25050"),
            Map.entry("sc2019_25105", "sc2019_25052"),
            Map.entry("sc2019_25106", "sc2019_25075"),
            Map.entry("sc2019_25107", "sc2019_25070"),
            Map.entry("sc2019_25110", "sc2019_25033"),
            Map.entry("sc2019_25111", "sc2019_25034"),
            Map.entry("sc2019_25112", "sc2019_25035"),
            Map.entry("sc2019_25113", "sc2019_25041"),
            Map.entry("sc2019_25114", "sc2019_25050"),
            Map.entry("sc2019_25115", "sc2019_25052"),
            Map.entry("sc2019_25116", "sc2019_25075"),
            Map.entry("sc2019_25117", "sc2019_25070"),
            Map.entry("sc2019_25120", "sc2019_25033"),
            Map.entry("sc2019_25121", "sc2019_25034"),
            Map.entry("sc2019_25122", "sc2019_25035"),
            Map.entry("sc2019_25123", "sc2019_25041"),
            Map.entry("sc2019_25124", "sc2019_25050"),
            Map.entry("sc2019_25125", "sc2019_25052"),
            Map.entry("sc2019_25126", "sc2019_25075"),
            Map.entry("sc2019_25127", "sc2019_25070"),
            Map.entry("sc2019_25133", "sc2019_25041"),
            Map.entry("sc2019_25136", "sc2019_25075"),
            Map.entry("sc2019_25138", "sc2019_25070"),
            Map.entry("sc2019_25154", "sc2019_25050"),
            Map.entry("sc2019_25200", "sc2019_25001"),
            Map.entry("sc2019_25351", "sc2019_25134"),
            Map.entry("sc2019_25354", "sc2019_25137"),
            Map.entry("sc2019_25360", "sc2019_25054"),
            Map.entry("sc2019_25361", "sc2019_25054")
    );

    public String modelResourcePath() {
        String model = Stalcraft2019ArmorData.modelId(id);
        String mesh = SHARED_MODEL_IDS.getOrDefault(model, model);
        return "models/armor/" + mesh + "/" + mesh + ".obj";
    }

    public String textureResourcePath() {
        return "textures/models/armor/" + textureDirectory + "/" + textureFile;
    }

    public String iconResourcePath() {
        return "textures/items/armor/" + iconFile;
    }
}
