package com.example.examplemod.client;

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
            new Contact("pda.examplemod.contact.sych.name", "pda.examplemod.contact.sych.role",
                    "pda.examplemod.contact.sych.status"),
            new Contact("pda.examplemod.contact.lada.name", "pda.examplemod.contact.lada.role",
                    "pda.examplemod.contact.lada.status"),
            new Contact("pda.examplemod.contact.mark.name", "pda.examplemod.contact.mark.role",
                    "pda.examplemod.contact.mark.status"),
            new Contact("pda.examplemod.contact.tuman.name", "pda.examplemod.contact.tuman.role",
                    "pda.examplemod.contact.tuman.status"),
            new Contact("pda.examplemod.contact.grom.name", "pda.examplemod.contact.grom.role",
                    "pda.examplemod.contact.grom.status"));

    static final List<Task> TASKS = List.of(
            new Task("pda.examplemod.task.old_trail.title", "pda.examplemod.task.old_trail.description",
                    "pda.examplemod.task.old_trail.status"),
            new Task("pda.examplemod.task.quiet_exchange.title", "pda.examplemod.task.quiet_exchange.description",
                    "pda.examplemod.task.quiet_exchange.status"),
            new Task("pda.examplemod.task.grass_trace.title", "pda.examplemod.task.grass_trace.description",
                    "pda.examplemod.task.grass_trace.status"),
            new Task("pda.examplemod.task.empty_frequency.title", "pda.examplemod.task.empty_frequency.description",
                    "pda.examplemod.task.empty_frequency.status"),
            new Task("pda.examplemod.task.far_light.title", "pda.examplemod.task.far_light.description",
                    "pda.examplemod.task.far_light.status"));

    private ProjectYPdaPrototypeData() {
    }

    record Contact(String nameKey, String roleKey, String statusKey) {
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

    record Task(String titleKey, String descriptionKey, String statusKey) {
        Component title() {
            return Component.translatable(titleKey);
        }

        Component description() {
            return Component.translatable(descriptionKey);
        }

        Component status() {
            return Component.translatable(statusKey);
        }
    }
}
