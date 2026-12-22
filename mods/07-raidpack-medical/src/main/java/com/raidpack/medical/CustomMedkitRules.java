package com.raidpack.medical;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java rules for assembling custom multi-drug field medkits at the hideout medbay
 * (Tier II: up to 3 distinct components; Tier III: up to 4 distinct components; no duplicates).
 */
public final class CustomMedkitRules {
    public static final int REQUIRED_MEDBAY_LEVEL = 2;
    public static final int MIN_COMPONENTS = 2;
    public static final int LEVEL2_MAX_COMPONENTS = 3;
    public static final int LEVEL3_MAX_COMPONENTS = 4;

    /** Ordered catalog of all medical consumables eligible for custom medkit assembly. */
    public static final List<String> ALLOWED_COMPONENT_IDS = List.of(
            "raidpack:medkit",
            "raidpack:army_medkit",
            "raidpack:sci_medkit",
            "raidpack:med_cocktail",
            "raidpack:morphine",
            "raidpack:adrenaline",
            "raidpack:caffeine_tablets",
            "raidpack:antirad_tablets",
            "raidpack:bio_sorbent_tablets",
            "raidpack:psi_blocker_tablets",
            "raidpack:enterosorbent_tablets");

    private static final Set<String> ALLOWED_SET = Set.copyOf(ALLOWED_COMPONENT_IDS);

    private CustomMedkitRules() { }

    public static int maxComponentsForMedbayLevel(int medbayLevel) {
        if (medbayLevel < REQUIRED_MEDBAY_LEVEL) return 0;
        return medbayLevel >= 3 ? LEVEL3_MAX_COMPONENTS : LEVEL2_MAX_COMPONENTS;
    }

    public static boolean isAllowedComponent(String itemId) {
        return itemId != null && ALLOWED_SET.contains(itemId);
    }

    /**
     * Validates a proposed component list for a given medbay level.
     * Returns an empty string when valid, or a translation key describing the rejection reason.
     */
    public static String validate(List<String> componentIds, int medbayLevel) {
        int max = maxComponentsForMedbayLevel(medbayLevel);
        if (max <= 0) return "g2.medbay.custom_requires_level";
        if (componentIds == null || componentIds.size() < MIN_COMPONENTS) {
            return "g2.medbay.custom_too_few";
        }
        if (componentIds.size() > max) {
            return "g2.medbay.custom_too_many";
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String id : componentIds) {
            if (!isAllowedComponent(id)) return "g2.medbay.custom_invalid_item";
            if (!seen.add(id)) return "g2.medbay.custom_duplicate";
        }
        return "";
    }

    /** Priority rank for selecting the primary healing course when multiple kits are combined. */
    public static int healingCoursePriority(String itemId) {
        if (itemId == null) return 0;
        return switch (itemId) {
            case "raidpack:sci_medkit" -> 4;
            case "raidpack:army_medkit" -> 3;
            case "raidpack:medkit" -> 2;
            case "raidpack:med_cocktail" -> 1;
            default -> 0;
        };
    }

    /** Base toxicity of a single medical component before detoxification scaling. */
    public static int toxicityOf(String itemId) {
        if (itemId == null) return 0;
        return switch (itemId) {
            case "raidpack:medkit" -> MedicalBalance.MEDKIT_TOXICITY;
            case "raidpack:army_medkit" -> MedicalBalance.ARMY_MEDKIT_TOXICITY;
            case "raidpack:sci_medkit" -> MedicalBalance.SCI_MEDKIT_TOXICITY;
            case "raidpack:med_cocktail" -> MedicalBalance.MED_COCKTAIL_TOXICITY;
            case "raidpack:morphine" -> MedicalBalance.MORPHINE_TOXICITY;
            case "raidpack:adrenaline" -> MedicalBalance.ADRENALINE_TOXICITY;
            case "raidpack:caffeine_tablets" -> MedicalBalance.CAFFEINE_TOXICITY;
            case "raidpack:antirad_tablets", "raidpack:bio_sorbent_tablets", "raidpack:psi_blocker_tablets" ->
                    MedicalBalance.DETOX_TOXICITY_DOSE;
            default -> 0;
        };
    }

    /** Base hunger cost percentage of a single medical component. */
    public static int hungerOf(String itemId) {
        if (itemId == null) return 0;
        return switch (itemId) {
            case "raidpack:medkit" -> MedicalBalance.MEDKIT_HUNGER_PERCENT;
            case "raidpack:army_medkit" -> MedicalBalance.ARMY_MEDKIT_HUNGER_PERCENT;
            case "raidpack:sci_medkit" -> MedicalBalance.SCI_MEDKIT_HUNGER_PERCENT;
            case "raidpack:med_cocktail" -> MedicalBalance.MED_COCKTAIL_HUNGER_PERCENT;
            case "raidpack:morphine" -> MedicalBalance.MORPHINE_HUNGER_PERCENT;
            case "raidpack:adrenaline" -> MedicalBalance.ADRENALINE_HUNGER_PERCENT;
            case "raidpack:caffeine_tablets" -> MedicalBalance.CAFFEINE_HUNGER_PERCENT;
            case "raidpack:antirad_tablets" -> MedicalBalance.ANTIRAD_HUNGER_PERCENT;
            case "raidpack:bio_sorbent_tablets" -> MedicalBalance.BIO_SORBENT_HUNGER_PERCENT;
            case "raidpack:psi_blocker_tablets" -> MedicalBalance.PSI_BLOCKER_HUNGER_PERCENT;
            case "raidpack:enterosorbent_tablets" -> MedicalBalance.ENTEROSORBENT_HUNGER_PERCENT;
            default -> 0;
        };
    }

    public static int totalToxicity(List<String> componentIds) {
        if (componentIds == null) return 0;
        int sum = 0;
        for (String id : componentIds) sum += toxicityOf(id);
        return sum;
    }

    public static int totalHunger(List<String> componentIds) {
        if (componentIds == null) return 0;
        int sum = 0;
        for (String id : componentIds) sum += hungerOf(id);
        return Math.min(80, sum);
    }
}
