package com.raidpack.medical;

import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.item.CooldownConsumable;
import com.raidpack.survival.HungerConsequences;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * Shared base for consumable medical items.
 */
public class MedicalItem extends Item implements CooldownConsumable {
    private final float healAmount;
    private final int useTicks;
    private final SoundEvent startSound;
    private final SoundEvent useTickSound;
    private final SoundEvent endSound;
    private final String statusKey;
    private final String animationKey;
    /** Duration of the post-injection regeneration pulse, 0 = instant heal. */
    private final int regenTicks;
    /** Treatment mode: 0 = individual, 1 = cocktail, 2 = army, 3 = scientific. */
    private final int regenAmplifier;
    /** Hunger cost as a percentage of the vanilla food bar; 0 = free. */
    private final int hungerPercent;
    /** Base toxicity dose added on completion (before detoxification scaling); 0 = none. */
    private final int toxicityDose;

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity) {
        this(healAmount, useTicks, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, 0, 0, 0, 0);
    }

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier) {
        this(healAmount, useTicks, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, regenTicks, regenAmplifier, 0, 0);
    }

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier, int hungerPercent) {
        this(healAmount, useTicks, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, regenTicks, regenAmplifier, hungerPercent, 0);
    }

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier, int hungerPercent, int toxicityDose) {
        super(new Item.Properties().stacksTo(MedicalBalance.STACK_SIZE).rarity(rarity));
        this.healAmount = healAmount;
        this.useTicks = useTicks;
        this.startSound = startSound;
        this.useTickSound = useTickSound;
        this.endSound = endSound;
        this.statusKey = statusKey;
        this.animationKey = animationKey;
        this.regenTicks = regenTicks;
        this.regenAmplifier = regenAmplifier;
        this.hungerPercent = Math.max(0, hungerPercent);
        this.toxicityDose = Math.max(0, toxicityDose);
    }

    public String statusKey() { return statusKey; }
    public float healAmount() { return healAmount; }
    public int regenTicks() { return regenTicks; }
    public int regenAmplifier() { return regenAmplifier; }
    public int hungerPercent() { return hungerPercent; }
    public int toxicityDose() { return toxicityDose; }

    /** Fraction of maximum health restored by the treatment course. */
    public float healFraction() {
        return switch (regenAmplifier) {
            case 1 -> MedicalBalance.MED_COCKTAIL_HEAL_FRACTION;
            case 2 -> MedicalBalance.ARMY_MEDKIT_HEAL_FRACTION;
            case 3 -> MedicalBalance.SCI_MEDKIT_HEAL_FRACTION;
            default -> MedicalBalance.MEDKIT_HEAL_FRACTION;
        };
    }

    public String animationKey() { return animationKey; }

    @Override
    public int getUseDuration(ItemStack stack) { return useTicks; }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.NONE; }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        if (!level.isClientSide && startSound != null) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    startSound, player.getSoundSource(), 0.6F, 1.0F);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int count) {
        if ("medkit".equals(animationKey)) {
            if (!level.isClientSide) {
                int elapsed = useTicks - count;
                MedkitUseSequence.Cue cue = MedkitUseSequence.cueAt(elapsed, useTicks);
                if (cue != null) {
                    SoundEvent sound = switch (cue) {
                        case OPEN -> MedicalSounds.MEDKIT_OPEN.get();
                        case TAKE -> MedicalSounds.TABLETS_POP.get();
                        case SWALLOW -> MedicalSounds.TABLETS_SWALLOW.get();
                        case CLOSE -> MedicalSounds.MEDKIT_CLOSE.get();
                    };
                    level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                            sound, entity.getSoundSource(), cue == MedkitUseSequence.Cue.SWALLOW ? .85F : .65F, 1.0F);
                }
            }
            return;
        }
        if ("medcocktail".equals(animationKey)) {
            if (!level.isClientSide && useTicks - count == Math.round(useTicks * MedCocktailUseSequence.INSERT_END)) {
                level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.HONEY_BLOCK_PLACE, entity.getSoundSource(), .45F, 1.1F);
            }
            return;
        }
        if (!level.isClientSide && useTickSound != null
                && (useTicks - count) % 12 == 0) {
            entity.playSound(useTickSound, 0.7F,
                    0.9F + entity.getRandom().nextFloat() * 0.2F);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer serverPlayer) {
            ArtefactProperties.Effects effects = ArtefactEquipment.effects(serverPlayer);
            boolean protomeduzaCourse = regenTicks > 0 && effects.has(UniqueEffect.PROTOMEDUZA_SYMBIOSIS);
            int currentToxicity = PlayerToxicity.get(serverPlayer);
            float efficiency = ToxicityRules.medicineEfficiencyMultiplier(currentToxicity);
            if (regenTicks > 0) {
                // Compute speed and efficiency from artefact healing speed and current toxicity before adding the new dose.
                float speed = MedicalBalance.treatmentSpeedMultiplier(
                        effects.quarters(Stat.HEALING_SPEED),
                        currentToxicity);
                int duration = MedicalBalance.scaledTreatmentTicks(regenTicks, speed);
                serverPlayer.getPersistentData().putFloat(com.raidpack.armor.ArmorProgression.TREATMENT_BONUS_KEY,
                        com.raidpack.armor.ArmorProgression.healingBonus(serverPlayer));
                serverPlayer.getPersistentData().putFloat(MedicalEffects.TREATMENT_SPEED_KEY, speed);
                serverPlayer.getPersistentData().putFloat(MedicalEffects.TREATMENT_EFFICIENCY_KEY, efficiency);
                serverPlayer.removeEffect(MedicalEffects.HEALING.get());
                serverPlayer.addEffect(new MobEffectInstance(MedicalEffects.HEALING.get(),
                        duration, regenAmplifier, false, false, true));
                if (regenAmplifier == 2) {
                    int speedTicks = Math.max(40, Math.round(MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS * efficiency));
                    serverPlayer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                            speedTicks,
                            MedicalBalance.CAFFEINE_SPEED_AMPLIFIER, false, false, true));
                }
            } else if (healAmount > 0) {
                float healing = healAmount * (1 + com.raidpack.armor.ArmorProgression.healingBonus(serverPlayer))
                        * efficiency;
                serverPlayer.heal(healing);
            }
            if (!protomeduzaCourse) {
                if (toxicityDose > 0) {
                    PlayerToxicity.add(serverPlayer, toxicityDose);
                }
                spendHunger(serverPlayer);
            }
            if (endSound != null) {
                level.playSound(null, serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
                        endSound, serverPlayer.getSoundSource(), 0.6F, 1.0F);
            }
        }
        if (entity instanceof Player player && !player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return stack;
    }

    protected void spendHunger(ServerPlayer player) {
        HungerConsequences.spendFood(player, hungerPercent);
    }

    public static MedicalItem medkit() {
        return new MedicalItem(0.0F, MedicalBalance.MEDKIT_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.medkit", "medkit", Rarity.UNCOMMON,
                MedicalBalance.MEDKIT_HEAL_TICKS, 0,
                MedicalBalance.MEDKIT_HUNGER_PERCENT, MedicalBalance.MEDKIT_TOXICITY);
    }

    public static MedicalItem armyMedkit() {
        return new MedicalItem(0.0F, MedicalBalance.ARMY_MEDKIT_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.army_medkit", "medkit", Rarity.RARE,
                MedicalBalance.ARMY_MEDKIT_HEAL_TICKS, 2,
                MedicalBalance.ARMY_MEDKIT_HUNGER_PERCENT, MedicalBalance.ARMY_MEDKIT_TOXICITY);
    }

    public static MedicalItem sciMedkit() {
        return new MedicalItem(0.0F, MedicalBalance.SCI_MEDKIT_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.sci_medkit", "medkit", Rarity.EPIC,
                MedicalBalance.SCI_MEDKIT_HEAL_TICKS, 3,
                MedicalBalance.SCI_MEDKIT_HUNGER_PERCENT, MedicalBalance.SCI_MEDKIT_TOXICITY);
    }

    public static MedicalItem medCocktail() {
        return new MedicalItem(0.0F, MedicalBalance.MED_COCKTAIL_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.med_cocktail", "medcocktail", Rarity.UNCOMMON,
                MedicalBalance.MED_COCKTAIL_REGEN_TICKS, 1,
                MedicalBalance.MED_COCKTAIL_HUNGER_PERCENT, MedicalBalance.MED_COCKTAIL_TOXICITY);
    }
}
