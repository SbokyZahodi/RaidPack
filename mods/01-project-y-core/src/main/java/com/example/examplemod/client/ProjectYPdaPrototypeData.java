package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Client-side presentation catalog for PDA contacts and task cards.
 *
 * <p>This is intentionally not gameplay state. Reputation, completion and
 * active objectives are read from the server-synchronised PDA snapshot.</p>
 */
final class ProjectYPdaPrototypeData {
    static final List<Contact> CONTACTS = List.of(
            new Contact(ProjectYPdaCatalog.TRADERS.get(0).id(), "pda.examplemod.contact.centa.name",
                    "pda.examplemod.contact.centa.role", "pda.examplemod.contact.centa.status",
                    ContactIcon.COIN),
            new Contact(ProjectYPdaCatalog.TRADERS.get(1).id(), "pda.examplemod.contact.grinch.name",
                    "pda.examplemod.contact.grinch.role", "pda.examplemod.contact.grinch.status",
                    ContactIcon.CRATE),
            new Contact(ProjectYPdaCatalog.TRADERS.get(2).id(), "pda.examplemod.contact.umnik.name",
                    "pda.examplemod.contact.umnik.role", "pda.examplemod.contact.umnik.status",
                    ContactIcon.BARS),
            new Contact(ProjectYPdaCatalog.TRADERS.get(3).id(), "pda.examplemod.contact.skif.name",
                    "pda.examplemod.contact.skif.role", "pda.examplemod.contact.skif.status",
                    ContactIcon.COMPASS),
            new Contact(ProjectYPdaCatalog.TRADERS.get(4).id(), "pda.examplemod.contact.voron.name",
                    "pda.examplemod.contact.voron.role", "pda.examplemod.contact.voron.status",
                    ContactIcon.BIRD));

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
                    new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_agroprom.png")));

    static final List<RaidModifier> RAID_MODIFIERS = List.of(
            new RaidModifier("pda.examplemod.raid.mod.fog.title",
                    "pda.examplemod.raid.mod.fog.desc"),
            new RaidModifier("pda.examplemod.raid.mod.activity.title",
                    "pda.examplemod.raid.mod.activity.desc"),
            new RaidModifier("pda.examplemod.raid.mod.loot.title",
                    "pda.examplemod.raid.mod.loot.desc"));

    private ProjectYPdaPrototypeData() {
    }

    record Contact(String traderId, String nameKey, String roleKey, String statusKey, ContactIcon icon) {
        int traderIndex() {
            return ProjectYPdaCatalog.traderIndex(traderId);
        }

        Component name() {
            return Component.translatable(nameKey);
        }

        Component role() {
            return Component.translatable(roleKey);
        }

        Component status() {
            return Component.translatable(statusKey);
        }
    }

    enum ContactIcon {
        COIN,
        CRATE,
        BARS,
        COMPASS,
        BIRD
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

        int traderIndex() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? -1 : task.traderIndex();
        }

        ProjectYPdaCatalog.Type type() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? null : task.type();
        }

        int reputationReward() {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(id);
            return task == null ? 0 : task.reputationReward();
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
