package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Temporary client-side PDA content used to shape the first screen prototype.
 *
 * <p>This is intentionally not gameplay state. When contacts and quests get a
 * server-side model, this class can be replaced by a synced view model without
 * changing the screen layout.</p>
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
            new Task(ProjectYPdaCatalog.TASKS.get(2).id(), "pda.examplemod.task.supply_run.title",
                    "pda.examplemod.task.supply_run.description",
                    "pda.examplemod.task.new"),
            new Task(ProjectYPdaCatalog.TASKS.get(3).id(), "pda.examplemod.task.informant_pda.title",
                    "pda.examplemod.task.informant_pda.description",
                    "pda.examplemod.task.new"));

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
}
