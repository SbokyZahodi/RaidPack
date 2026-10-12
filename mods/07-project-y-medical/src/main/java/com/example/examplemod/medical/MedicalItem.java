package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.infection.PlayerInfections;
import com.example.examplemod.item.CooldownConsumable;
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
    private final int radiationCure;
    private final SoundEvent startSound;
    private final SoundEvent useTickSound;
    private final SoundEvent endSound;
    private final String statusKey;
    private final String animationKey;
    /** Duration of the post-injection regeneration pulse, 0 = instant heal. */
    private final int regenTicks;
    /** Regeneration amplifier for the regeneration pulse. */
    private final int regenAmplifier;

    public MedicalItem(float healAmount, int useTicks, int radiationCure,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity) {
        this(healAmount, useTicks, radiationCure, startSound, useTickSound, endSound,
                statusKey, animationKey, rarity, 0, 0);
    }

    public MedicalItem(float healAmount, int useTicks, int radiationCure,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity,
                       int regenTicks, int regenAmplifier) {
        super(new Item.Properties().stacksTo(MedicalBalance.STACK_SIZE).rarity(rarity));
        this.healAmount = healAmount;
        this.useTicks = useTicks;
        this.radiationCure = radiationCure;
        this.startSound = startSound;
        this.useTickSound = useTickSound;
        this.endSound = endSound;
        this.statusKey = statusKey;
        this.animationKey = animationKey;
        this.regenTicks = regenTicks;
        this.regenAmplifier = regenAmplifier;
    }

    /** Translation key for the HUD progress label, e.g. {@code hud.examplemod.medical.medkit}. */
    public String statusKey() {
        return statusKey;
    }

    /** Pose selector: {@code medkit}, {@code bandage}, {@code medcocktail} or {@code tablets}. */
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
                if (elapsed == Math.round(useTicks * 0.14F) || elapsed == Math.round(useTicks * 0.86F)) {
                    entity.playSound(SoundEvents.ARMOR_EQUIP_LEATHER, 0.55F, 1.15F);
                } else if (useTickSound != null && (elapsed == Math.round(useTicks * 0.36F)
                        || elapsed == Math.round(useTicks * 0.60F) || elapsed == Math.round(useTicks * 0.72F))) {
                    entity.playSound(useTickSound, 0.55F, elapsed < useTicks * 0.5F ? 1.2F : 0.9F);
                }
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
                // Stimulators do not patch wounds instantly: they kick off a
                // short strong regeneration pulse instead. The heal ticks
                // arrive over the following seconds, spread out one HP at a
                // time. A full-health use still consumes the item so the
                // cost stays predictable.
                serverPlayer.addEffect(new MobEffectInstance(MobEffects.REGENERATION,
                        regenTicks, regenAmplifier, true, false));
            } else {
                // Vanilla heal() clamps to max health; a full-health use still
                // consumes the item so the cost stays predictable.
                serverPlayer.heal(healAmount);
            }
            if (radiationCure > 0) {
                PlayerInfections.reduce(serverPlayer, InfectionType.RADIATION, radiationCure);
                // Raid ticks re-sync the HUD every second, but at base no
                // tick runs, so push the fresh values immediately.
                AgropromRaid.refreshHud(serverPlayer);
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

    /**
     * Field medkit: open the case, extract a dressing, compress the wrist
     * twice, then close and lower the case. Foley follows those phases.
     */
    public static MedicalItem medkit() {
        return new MedicalItem(MedicalBalance.MEDKIT_HEAL, MedicalBalance.MEDKIT_USE_TICKS,
                MedicalBalance.MEDKIT_RADIATION_CURE,
                SoundEvents.ARMOR_EQUIP_LEATHER, SoundEvents.WOOL_PLACE, SoundEvents.ARMOR_EQUIP_LEATHER,
                "hud.examplemod.medical.medkit", "medkit", Rarity.UNCOMMON);
    }

    /**
     * Army medkit: rigid olive service case with steel latches. Same
     * application animation as the field medkit, stronger heal and a bigger
     * radiation flush for the longer channel.
     */
    public static MedicalItem armyMedkit() {
        return new MedicalItem(MedicalBalance.ARMY_MEDKIT_HEAL, MedicalBalance.ARMY_MEDKIT_USE_TICKS,
                MedicalBalance.ARMY_MEDKIT_RADIATION_CURE,
                SoundEvents.ARMOR_EQUIP_LEATHER, SoundEvents.WOOL_PLACE, SoundEvents.ARMOR_EQUIP_LEATHER,
                "hud.examplemod.medical.army_medkit", "medkit", Rarity.RARE);
    }

    /**
     * Scientific medkit: sealed prototype case with a glowing applicator.
     * Same application animation as the field medkit, strongest heal and
     * radiation flush, longest channel.
     */
    public static MedicalItem sciMedkit() {
        return new MedicalItem(MedicalBalance.SCI_MEDKIT_HEAL, MedicalBalance.SCI_MEDKIT_USE_TICKS,
                MedicalBalance.SCI_MEDKIT_RADIATION_CURE,
                SoundEvents.ARMOR_EQUIP_LEATHER, SoundEvents.WOOL_PLACE, SoundEvents.ARMOR_EQUIP_LEATHER,
                "hud.examplemod.medical.sci_medkit", "medkit", Rarity.EPIC);
    }

    /** Field bandage: wrapped around the limb with soft cloth sounds. */
    public static MedicalItem bandage() {
        return new MedicalItem(MedicalBalance.BANDAGE_HEAL, MedicalBalance.BANDAGE_USE_TICKS,
                0,
                SoundEvents.WOOL_PLACE, SoundEvents.WOOL_PLACE, SoundEvents.WOOL_PLACE,
                "hud.examplemod.medical.bandage", "bandage", Rarity.COMMON);
    }

    /**
     * Med cocktail: ampoule stimulator jabbed into the opposite wrist. The
     * channel is very short (a quick plunger push), then the body starts
     * patching itself over the next few seconds through a strong
     * regeneration pulse instead of an instant heal.
     */
    public static MedicalItem medCocktail() {
        return new MedicalItem(0.0F, MedicalBalance.MED_COCKTAIL_USE_TICKS,
                0,
                SoundEvents.HONEY_BLOCK_PLACE, null, null,
                "hud.examplemod.medical.med_cocktail", "medcocktail", Rarity.UNCOMMON,
                MedicalBalance.MED_COCKTAIL_REGEN_TICKS,
                MedicalBalance.MED_COCKTAIL_REGEN_AMPLIFIER);
    }
}
