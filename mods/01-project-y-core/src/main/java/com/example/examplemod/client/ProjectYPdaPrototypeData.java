package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Client-side presentation catalog for PDA channels and task cards.
 *
 * <p>This is intentionally not gameplay state. Rating, reputation,
 * completion and active objectives are read from the server-synchronised PDA
 * snapshot; only stable ids, localization keys and channel emblems live here.</p>
 */
final class ProjectYPdaPrototypeData {
    /** The four grouping channels in catalog display order, with their own emblems. */
    static final List<Contact> CONTACTS = ProjectYPdaCatalog.FACTIONS.stream()
            .map(faction -> new Contact(faction, iconFor(faction.id())))
            .toList();

    static final List<Task> TASKS = List.of(
            new Task(ProjectYPdaCatalog.TASKS.get(0).id(), "pda.examplemod.task.territory_check.title",
                    "pda.examplemod.task.territory_check.description",
                    "pda.examplemod.task.new"),
            new Task(ProjectYPdaCatalog.TASKS.get(1).id(), "pda.examplemod.task.squad_hunt.title",
                    "pda.examplemod.task.squad_hunt.description",
                    "pda.examplemod.task.new"),
            new Task(ProjectYPdaCatalog.TASKS.get(2).id(), "pda.examplemod.task.stash_raid.title",
                    "pda.examplemod.task.stash_raid.description",
                    "pda.examplemod.task.new"),
            new Task(ProjectYPdaCatalog.TASKS.get(3).id(), "pda.examplemod.task.informant_pda.title",
                    "pda.examplemod.task.informant_pda.description",
                    "pda.examplemod.task.new"),
            new Task(ProjectYPdaCatalog.TASKS.get(6).id(), "pda.examplemod.task.mutant_hunt.title",
                    "pda.examplemod.task.mutant_hunt.description",
                    "pda.examplemod.task.new"));

    static final List<RaidMap> RAID_MAPS = List.of(
            new RaidMap("agroprom", "pda.examplemod.raid.agroprom.name",
                    "pda.examplemod.raid.agroprom.subtitle",
                    "pda.examplemod.raid.agroprom.description",
                    "pda.examplemod.raid.agroprom.territory",
                    new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_agroprom.png")),
            new RaidMap("svalka", "pda.examplemod.raid.svalka.name",
                    "pda.examplemod.raid.svalka.subtitle",
                    "pda.examplemod.raid.svalka.description",
                    "pda.examplemod.raid.svalka.territory",
                    new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_svalka.png")),
            new RaidMap("kishka", "pda.examplemod.raid.kishka.name",
                    "pda.examplemod.raid.kishka.subtitle",
                    "pda.examplemod.raid.kishka.description",
                    "pda.examplemod.raid.kishka.territory",
                    new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_kishka.png")),
            new RaidMap("cordon", "pda.examplemod.raid.cordon.name",
                    "pda.examplemod.raid.cordon.subtitle",
                    "pda.examplemod.raid.cordon.description",
                    "pda.examplemod.raid.cordon.territory",
                    null)); // Cordon uses its authored vector overview in the raid panel.

    static final List<RaidModifier> RAID_MODIFIERS = List.of(
            new RaidModifier("pda.examplemod.raid.mod.fog.title",
                    "pda.examplemod.raid.mod.fog.desc"),
            new RaidModifier("pda.examplemod.raid.mod.activity.title",
                    "pda.examplemod.raid.mod.activity.desc"),
            new RaidModifier("pda.examplemod.raid.mod.loot.title",
                    "pda.examplemod.raid.mod.loot.desc"));

    private ProjectYPdaPrototypeData() {
    }

    /** Thematic emblem of one grouping channel; unknown channels fall back to the contact glyph. */
    private static PdaGlyphs.Icon iconFor(String factionId) {
        return switch (factionId) {
            case "stalker_channel" -> PdaGlyphs.Icon.GAS_MASK;
            case "scientists" -> PdaGlyphs.Icon.ATOM;
            case "mercnet" -> PdaGlyphs.Icon.EAGLE;
            case "trade_association" -> PdaGlyphs.Icon.COIN;
            default -> PdaGlyphs.Icon.CONTACT;
        };
    }

    /** One grouping channel presented on the Contacts tab. */
    record Contact(ProjectYPdaCatalog.Faction faction, PdaGlyphs.Icon icon) {
        String factionId() {
            return faction.id();
        }

        int factionIndex() {
            return ProjectYPdaCatalog.factionIndex(faction.id());
        }

        Component name() {
            return Component.translatable(faction.nameKey());
        }

        Component role() {
            return Component.translatable(faction.roleKey());
        }

        Component status() {
            return Component.translatable(faction.statusKey());
        }
    }

    record Task(String id, String titleKey, String descriptionKey, String statusKey) {
        Component title() {
            return Component.translatable(titleKey);
        }

        Component description() {
            return Component.translatable(descriptionKey);
        }

        Component status() {
            return Component.translatable(statusKey);
        }

        int factionIndex() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? -1 : task.factionIndex();
        }

        ProjectYPdaCatalog.Type type() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? null : task.type();
        }

        int ratingReward() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? 0 : task.ratingReward();
        }

        int moneyReward() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? 0 : task.moneyReward();
        }
    }

    record RaidMap(String id, String nameKey, String subtitleKey, String descriptionKey,
                   String territoryKey, ResourceLocation preview) {
        Component name() {
            return Component.translatable(nameKey);
        }

        Component subtitle() {
            return Component.translatable(subtitleKey);
        }

        // Stable location briefing, not dynamically measured raid conditions.
        Component briefing() { return fact("briefing"); }
        Component threat() { return fact("threat"); }
        private Component fact(String field) {
            return Component.translatable("pda.examplemod.raid." + id + "." + field);
        }


        Component description() {
            return Component.translatable(descriptionKey);
        }

        Component territory() {
            return Component.translatable(territoryKey);
        }
    }

    record RaidModifier(String titleKey, String descriptionKey) {
        Component title() {
            return Component.translatable(titleKey);
        }

        Component description() {
            return Component.translatable(descriptionKey);
        }
    }
}
