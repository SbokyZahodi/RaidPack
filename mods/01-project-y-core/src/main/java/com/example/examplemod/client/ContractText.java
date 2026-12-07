package com.example.examplemod.client;

import com.example.examplemod.pda.ContractRules;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Resolve target names in the client's language; never bake a server translation into saved terms. */
final class ContractText {
    private ContractText() { }
    static Component target(ProjectYPdaCatalog.Type type, ContractRules.Objective objective) {
        if (type == ProjectYPdaCatalog.Type.CONTRACT_MUTANT_KILL
                || type == ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT) {
            return Component.translatable("pda.examplemod.contract.mutant." + objective.targetId());
        }
        if (ContractRules.category(type) == ProjectYPdaCatalog.Type.CONTRACT_NPC) {
            return Component.translatable("pda.examplemod.contract.npc." + objective.targetId());
        }
        if (ContractRules.isCategory(type)) {
            return Component.translatable(ContractRules.categoryLabelKey(objective.targetId()));
        }
        if (type == ProjectYPdaCatalog.Type.CONTRACT_ARTEFACT) {
            return Component.translatable(ContractRules.artefactCategoryLabelKey(objective.targetId()));
        }
        return Component.translatable("item." + objective.targetId().replace(':', '.'));
    }
    static Component title(ProjectYPdaCatalog.Type type, ContractRules.Objective objective) {
        if (type == ProjectYPdaCatalog.Type.CONTRACT_MUTANT_KILL) {
            return Component.translatable("pda.examplemod.contract.mutant.title", target(type, objective));
        }
        if (type == ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT) {
            return Component.translatable("pda.examplemod.contract.elite.title", target(type, objective));
        }
        return ContractRules.category(type) == ProjectYPdaCatalog.Type.CONTRACT_NPC
                ? Component.translatable("pda.examplemod.contract.random_npc.title", target(type, objective))
                : target(type, objective);
    }
    static Component description(ProjectYPdaCatalog.Type type, ContractRules.Objective objective) {
        if (type == ProjectYPdaCatalog.Type.CONTRACT_ARTEFACT) {
            return Component.translatable("pda.examplemod.contract.deliver_artefact.description",
                    objective.required(), target(type, objective),
                    examples(ContractRules.artefactCategoryExampleIds(objective.targetId(), 3)));
        }
        if (ContractRules.isCategory(type)) {
            return Component.translatable("pda.examplemod.contract.deliver_category.description",
                    objective.required(), target(type, objective),
                    examples(ContractRules.categoryExampleIds(objective.targetId(), 3)));
        }
        return Component.translatable(ContractRules.category(type) == ProjectYPdaCatalog.Type.CONTRACT_NPC
                        ? "pda.examplemod.contract.random_npc.description" : "pda.examplemod.contract.deliver.description",
                objective.required(), target(type, objective));
    }

    /** A few cheap family members make the family concrete without listing the whole pool. */
    private static Component examples(java.util.List<String> ids) {
        MutableComponent result = Component.empty();
        boolean first = true;
        for (String id : ids) {
            if (!first) result.append(", ");
            first = false;
            result.append(Component.translatable("item." + id.replace(':', '.')));
        }
        return result;
    }
}
