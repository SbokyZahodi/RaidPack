package com.raidpack.medical;

import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.infection.InfectionDetox;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.survival.HungerConsequences;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Custom modular field medkit assembled at the hideout medbay (Tier II+).
 * Stores 2..4 distinct medical components in NBT and applies all of their
 * effects simultaneously in a single medkit use cycle.
 */
public final class CustomMedkitItem extends MedicalItem {
    public static final String NBT_COMPONENTS = "CustomComponents";

    public CustomMedkitItem() {
        super(0.0F, MedicalBalance.MEDKIT_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.custom_medkit", "medkit", Rarity.RARE,
                0, 0, 0, 0);
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        return 1;
    }

    /** Creates an ItemStack carrying the ordered unique medical component IDs. */
    public static ItemStack create(List<String> componentIds) {
        ItemStack stack = new ItemStack(MedicalContent.CUSTOM_MEDKIT.get());
        ListTag list = new ListTag();
        Set<String> seen = new LinkedHashSet<>();
        if (componentIds != null) {
            for (String id : componentIds) {
                if (CustomMedkitRules.isAllowedComponent(id) && seen.add(id)) {
                    list.add(StringTag.valueOf(id));
                }
            }
        }
        stack.getOrCreateTag().put(NBT_COMPONENTS, list);
        return stack;
    }

    /** Reads the distinct valid medical component IDs packed inside this kit. */
    public static List<String> components(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return List.of();
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(NBT_COMPONENTS, Tag.TAG_LIST)) return List.of();
        ListTag list = tag.getList(NBT_COMPONENTS, Tag.TAG_STRING);
        List<String> result = new ArrayList<>(list.size());
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < list.size(); i++) {
            String id = list.getString(i);
            if (CustomMedkitRules.isAllowedComponent(id) && seen.add(id)) {
                result.add(id);
            }
        }
        return List.copyOf(result);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        List<String> parts = components(stack);
        if (!level.isClientSide && entity instanceof ServerPlayer player && !parts.isEmpty()) {
            ArtefactProperties.Effects effects = ArtefactEquipment.effects(player);
            int currentToxicity = PlayerToxicity.get(player);
            float efficiency = ToxicityRules.medicineEfficiencyMultiplier(currentToxicity);
            float armorHealBonus = 1.0F + com.raidpack.armor.ArmorProgression.healingBonus(player);

            // 1. Pick the strongest continuous healing course (if any) so secondary kits don't overwrite it.
            String primaryHealId = null;
            int bestPriority = 0;
            for (String id : parts) {
                int prio = CustomMedkitRules.healingCoursePriority(id);
                if (prio > bestPriority) {
                    bestPriority = prio;
                    primaryHealId = id;
                }
            }

            boolean protomeduzaCourse = primaryHealId != null && effects.has(UniqueEffect.PROTOMEDUZA_SYMBIOSIS);
            int bestSpeedTicks = 0;
            int slownessTicks = 0;
            int weaknessTicks = 0;
            int nauseaTicks = 0;
            int totalToxicity = 0;
            int totalHunger = 0;

            for (String id : parts) {
                boolean isPrimaryCourse = id.equals(primaryHealId);
                if (!(isPrimaryCourse && protomeduzaCourse)) {
                    totalToxicity += CustomMedkitRules.toxicityOf(id);
                    totalHunger += CustomMedkitRules.hungerOf(id);
                }

                switch (id) {
                    case "raidpack:medkit" -> {
                        if (isPrimaryCourse) {
                            applyHealingCourse(player, effects, currentToxicity, efficiency,
                                    MedicalBalance.MEDKIT_HEAL_TICKS, 0);
                        } else {
                            // Secondary kit contributes instant supplementary heal + radiation scrub.
                            player.heal(player.getMaxHealth() * (MedicalBalance.MEDKIT_HEAL_FRACTION * 0.50F)
                                    * armorHealBonus * efficiency);
                            PlayerInfections.reduce(player, InfectionType.RADIATION,
                                    Math.max(1, Math.round(40 * efficiency)));
                        }
                    }
                    case "raidpack:army_medkit" -> {
                        if (isPrimaryCourse) {
                            applyHealingCourse(player, effects, currentToxicity, efficiency,
                                    MedicalBalance.ARMY_MEDKIT_HEAL_TICKS, 2);
                        } else {
                            player.heal(player.getMaxHealth() * (MedicalBalance.ARMY_MEDKIT_HEAL_FRACTION * 0.50F)
                                    * armorHealBonus * efficiency);
                        }
                        int speedTicks = Math.max(40, Math.round(MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS * efficiency));
                        bestSpeedTicks = Math.max(bestSpeedTicks, speedTicks);
                    }
                    case "raidpack:sci_medkit" -> {
                        if (isPrimaryCourse) {
                            applyHealingCourse(player, effects, currentToxicity, efficiency,
                                    MedicalBalance.SCI_MEDKIT_HEAL_TICKS, 3);
                        } else {
                            player.heal(player.getMaxHealth() * (MedicalBalance.SCI_MEDKIT_HEAL_FRACTION * 0.50F)
                                    * armorHealBonus * efficiency);
                            int scrub = Math.max(1, Math.round(120 * efficiency));
                            PlayerInfections.reduce(player, InfectionType.RADIATION, scrub);
                            PlayerInfections.reduce(player, InfectionType.BIO, scrub);
                        }
                    }
                    case "raidpack:med_cocktail" -> {
                        if (isPrimaryCourse) {
                            applyHealingCourse(player, effects, currentToxicity, efficiency,
                                    MedicalBalance.MED_COCKTAIL_REGEN_TICKS, 1);
                        } else {
                            player.heal(player.getMaxHealth() * (MedicalBalance.MED_COCKTAIL_HEAL_FRACTION * 0.60F)
                                    * armorHealBonus * efficiency);
                        }
                    }
                    case "raidpack:morphine" -> {
                        float missing = player.getMaxHealth() - player.getHealth();
                        if (missing > 0.0F) {
                            player.heal(missing * efficiency);
                        }
                    }
                    case "raidpack:adrenaline" -> {
                        int dur = Math.max(40, Math.round(MedicalBalance.ADRENALINE_SPEED_TICKS * efficiency));
                        bestSpeedTicks = Math.max(bestSpeedTicks, dur);
                    }
                    case "raidpack:caffeine_tablets" -> {
                        int dur = Math.max(40, Math.round(MedicalBalance.CAFFEINE_SPEED_TICKS * efficiency));
                        bestSpeedTicks = Math.max(bestSpeedTicks, dur);
                    }
                    case "raidpack:antirad_tablets" -> {
                        int units = Math.max(1, Math.round(MedicalBalance.DETOX_CURE_AMOUNT * efficiency));
                        InfectionDetox.start(player, InfectionType.RADIATION, units, MedicalBalance.DETOX_DURATION_TICKS);
                        weaknessTicks = Math.max(weaknessTicks, MedicalBalance.ANTIRAD_WEAKNESS_TICKS);
                    }
                    case "raidpack:bio_sorbent_tablets" -> {
                        int units = Math.max(1, Math.round(MedicalBalance.DETOX_CURE_AMOUNT * efficiency));
                        InfectionDetox.start(player, InfectionType.BIO, units, MedicalBalance.DETOX_DURATION_TICKS);
                        slownessTicks = Math.max(slownessTicks, MedicalBalance.BIO_SORBENT_SLOWNESS_TICKS);
                    }
                    case "raidpack:psi_blocker_tablets" -> {
                        int units = Math.max(1, Math.round(MedicalBalance.DETOX_CURE_AMOUNT * efficiency));
                        InfectionDetox.start(player, InfectionType.PSI, units, MedicalBalance.DETOX_DURATION_TICKS);
                        weaknessTicks = Math.max(weaknessTicks, MedicalBalance.PSI_BLOCKER_WEAKNESS_TICKS);
                        nauseaTicks = Math.max(nauseaTicks, MedicalBalance.PSI_BLOCKER_NAUSEA_TICKS);
                    }
                    case "raidpack:enterosorbent_tablets" -> {
                        PlayerToxicity.startDetox(player,
                                MedicalBalance.ENTEROSORBENT_CURE_AMOUNT,
                                MedicalBalance.ENTEROSORBENT_DURATION_TICKS);
                    }
                    default -> { }
                }
            }

            if (bestSpeedTicks > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                        bestSpeedTicks, MedicalBalance.CAFFEINE_SPEED_AMPLIFIER, false, false, true));
            }
            if (slownessTicks > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,
                        slownessTicks, 0, false, false, true));
            }
            if (weaknessTicks > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,
                        weaknessTicks, 0, false, false, true));
            }
            if (nauseaTicks > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION,
                        nauseaTicks, 0, false, false, true));
            }
            if (totalToxicity > 0) {
                PlayerToxicity.add(player, totalToxicity);
            }
            if (totalHunger > 0) {
                HungerConsequences.spendFood(player, Math.min(80, totalHunger));
            }
        }
        if (entity instanceof Player player && !player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return stack;
    }

    private static void applyHealingCourse(ServerPlayer player, ArtefactProperties.Effects effects,
                                           int currentToxicity, float efficiency, int baseTicks, int amplifier) {
        float speed = MedicalBalance.treatmentSpeedMultiplier(
                effects.quarters(Stat.HEALING_SPEED), currentToxicity);
        int duration = MedicalBalance.scaledTreatmentTicks(baseTicks, speed);
        player.getPersistentData().putFloat(com.raidpack.armor.ArmorProgression.TREATMENT_BONUS_KEY,
                com.raidpack.armor.ArmorProgression.healingBonus(player));
        player.getPersistentData().putFloat(MedicalEffects.TREATMENT_SPEED_KEY, speed);
        player.getPersistentData().putFloat(MedicalEffects.TREATMENT_EFFICIENCY_KEY, efficiency);
        player.removeEffect(MedicalEffects.HEALING.get());
        player.addEffect(new MobEffectInstance(MedicalEffects.HEALING.get(),
                duration, amplifier, false, false, true));
    }
}
