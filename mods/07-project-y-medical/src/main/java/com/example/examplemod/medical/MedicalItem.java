package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.item.CooldownConsumable;
import com.example.examplemod.survival.HungerConsequences;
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
 *
 * <p>Hold right-click to channel ({@link Player#startUsingItem}), release or
 * switch items to cancel softly (vanilla behaviour: movement and damage do
 * not cancel). Healing itself is server-authoritative in
 * {@link #finishUsingItem}.</p>
 *
 * <p>Items channel with {@link UseAnim#NONE}: vanilla arm shaking is replaced
 * by the dedicated application animation in
 * {@code MedicalFirstPersonAnimator} (first person) and
 * {@code MedicalPlayerAnimator} (third person), keyed by
 * {@link #animationKey}.</p>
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

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity) {
        this(healAmount, useTicks, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, 0, 0, 0);
    }

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier) {
        this(healAmount, useTicks, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, regenTicks, regenAmplifier, 0);
    }

    public MedicalItem(float healAmount, int useTicks,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier, int hungerPercent) {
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
    }

    /** Translation key of the application status text, e.g. {@code hud.examplemod.medical.medkit}. */
    public String statusKey() {
        return statusKey;
    }

    /** Instant heal in health points; 0 for items that grant a treatment course. */
    public float healAmount() {
        return healAmount;
    }

    /** Duration of the post-injection regeneration pulse, 0 = instant heal. */
    public int regenTicks() {
        return regenTicks;
    }

    /** Treatment mode: 0 = individual, 1 = cocktail, 2 = army, 3 = scientific. */
    public int regenAmplifier() {
        return regenAmplifier;
    }

    /** Hunger cost as a percentage of the food bar; 0 = no hunger cost. */
    public int hungerPercent() {
        return hungerPercent;
    }

    /** Fraction of maximum health restored by the treatment course. */
    public float healFraction() {
        return switch (regenAmplifier) {
            case 1 -> MedicalBalance.MED_COCKTAIL_HEAL_FRACTION;
            case 2 -> MedicalBalance.ARMY_MEDKIT_HEAL_FRACTION;
            case 3 -> MedicalBalance.SCI_MEDKIT_HEAL_FRACTION;
            default -> MedicalBalance.MEDKIT_HEAL_FRACTION;
        };
    }

    /** Pose selector: {@code medkit}, {@code medcocktail} or {@code tablets}. */
    public String animationKey() {
        return animationKey;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return useTicks;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        // NONE keeps the steady-hand pose in both perspectives; the medical
        // animators provide all application motion on top of it.
        return UseAnim.NONE;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        // Server side only: the client-side use() call would double it.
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
                    // Player.playSound excludes the player on the server. A null
                    // recipient broadcasts to the user too, once, without a client echo.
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
        // Periodic cloth/medical cue while channeling; server side only so
        // the sound is broadcast once instead of doubling on the client.
        if (!level.isClientSide && useTickSound != null
                && (useTicks - count) % 12 == 0) {
            entity.playSound(useTickSound, 0.7F,
                    0.9F + entity.getRandom().nextFloat() * 0.2F);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer serverPlayer) {
            if (regenTicks > 0) {
                // One treatment at a time. Explicit replacement prevents hidden
                // weaker courses from resuming after a faster injection expires.
                serverPlayer.getPersistentData().putFloat(com.example.examplemod.armor.ArmorProgression.TREATMENT_BONUS_KEY,
                        com.example.examplemod.armor.ArmorProgression.healingBonus(serverPlayer));
                serverPlayer.removeEffect(MedicalEffects.HEALING.get());
                serverPlayer.addEffect(new MobEffectInstance(MedicalEffects.HEALING.get(),
                        regenTicks, regenAmplifier, false, false, true));
                if (regenAmplifier == 2) {
                    serverPlayer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                            MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS,
                            MedicalBalance.CAFFEINE_SPEED_AMPLIFIER, false, false, true));
                }
            } else {
                // Vanilla heal() clamps to max health; a full-health use still
                // consumes the item so the cost stays predictable.
                float healing = healAmount * (1 + com.example.examplemod.armor.ArmorProgression.healingBonus(serverPlayer));
                serverPlayer.heal(com.example.examplemod.inventory.ArtefactEquipment.scale(serverPlayer,
                        com.example.examplemod.content.artefact.ArtefactProperties.Stat.HEALING, healing));
            }
            spendHunger(serverPlayer);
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

    /**
     * Accelerated healing and stimulants burn through the body's reserves.
     * The cost is paid only on a completed application; an interrupted channel
     * leaves hunger untouched.
     */
    protected void spendHunger(ServerPlayer player) {
        HungerConsequences.spendFood(player, hungerPercent);
    }

    /**
     * Field medkit: open the case, take one tablet, raise it to the mouth
     * and swallow, then close and lower the case. Foley follows those phases.
     * The treatment course also eases radiation slowly.
     */
    public static MedicalItem medkit() {
        return new MedicalItem(0.0F, MedicalBalance.MEDKIT_USE_TICKS,
                null, null, null,
                "hud.examplemod.medical.medkit", "medkit", Rarity.UNCOMMON,
                MedicalBalance.MEDKIT_HEAL_TICKS, 0, MedicalBalance.MEDKIT_HUNGER_PERCENT);
    }

    /**
     * Army medkit: blue molded AI clamshell case. Same
     * application animation as the individual medkit, followed by a faster
     * treatment course and thirty seconds of caffeine. It does not clear
     * radiation at all.
     */
    public static MedicalItem armyMedkit() {
        return new MedicalItem(0.0F, MedicalBalance.ARMY_MEDKIT_USE_TICKS,
                null, null, null,
                "hud.examplemod.medical.army_medkit", "medkit", Rarity.RARE,
                MedicalBalance.ARMY_MEDKIT_HEAL_TICKS, 2, MedicalBalance.ARMY_MEDKIT_HUNGER_PERCENT);
    }

    /**
     * Scientific medkit: yellow molded AI clamshell case.
     * Same application animation, followed by forty seconds of slow healing
     * and continuous clearance of all contamination except thermal.
     */
    public static MedicalItem sciMedkit() {
        return new MedicalItem(0.0F, MedicalBalance.SCI_MEDKIT_USE_TICKS,
                null, null, null,
                "hud.examplemod.medical.sci_medkit", "medkit", Rarity.EPIC,
                MedicalBalance.SCI_MEDKIT_HEAL_TICKS, 3, MedicalBalance.SCI_MEDKIT_HUNGER_PERCENT);
    }

    /**
     * Med cocktail: ampoule stimulator jabbed into the opposite wrist. The
     * channel is very short (a quick plunger push), then the body starts
     * patching itself over the next few seconds through a strong
     * regeneration pulse instead of an instant heal.
     */
    public static MedicalItem medCocktail() {
        return new MedicalItem(0.0F, MedicalBalance.MED_COCKTAIL_USE_TICKS,
                null, null, null,
                "hud.examplemod.medical.med_cocktail", "medcocktail", Rarity.UNCOMMON,
                MedicalBalance.MED_COCKTAIL_REGEN_TICKS,
                1, MedicalBalance.MED_COCKTAIL_HUNGER_PERCENT);
    }
}
