package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.infection.PlayerInfections;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * Shared base for consumable healing items.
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
public class MedicalItem extends Item {
    private final float healAmount;
    private final int useTicks;
    private final int radiationCure;
    private final SoundEvent startSound;
    private final SoundEvent useTickSound;
    private final SoundEvent endSound;
    private final String statusKey;
    private final String animationKey;

    public MedicalItem(float healAmount, int useTicks, int radiationCure,
                       SoundEvent startSound, SoundEvent useTickSound, SoundEvent endSound,
                       String statusKey, String animationKey, Rarity rarity) {
        super(new Item.Properties().stacksTo(MedicalBalance.STACK_SIZE).rarity(rarity));
        this.healAmount = healAmount;
        this.useTicks = useTicks;
        this.radiationCure = radiationCure;
        this.startSound = startSound;
        this.useTickSound = useTickSound;
        this.endSound = endSound;
        this.statusKey = statusKey;
        this.animationKey = animationKey;
    }

    /** Translation key for the HUD progress label, e.g. {@code hud.examplemod.medical.medkit}. */
    public String statusKey() {
        return statusKey;
    }

    /** Pose/animation selector shared by the first- and third-person animators: {@code medkit} or {@code bandage}. */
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
            // Vanilla heal() clamps to max health; a full-health use still
            // consumes the item so the cost stays predictable.
            serverPlayer.heal(healAmount);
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
     * Field medkit: the case is brought to the chest, opened with leather
     * rustles, the wound is packed with slow press cycles, then the case is
     * pulled away and closed.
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
}
