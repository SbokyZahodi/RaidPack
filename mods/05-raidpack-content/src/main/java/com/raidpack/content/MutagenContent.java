package com.raidpack.content;

import com.raidpack.ExampleMod;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.medical.*;
import com.raidpack.network.ProjectYNotifications;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/** Laboratory doses reuse the established injector model and first/third-person choreography. */
public final class MutagenContent {
    public static final RegistryObject<MutagenItem> MOBILITY = ExampleMod.ITEMS.register("mutagen_mobility", () -> new MutagenItem(false));
    public static final RegistryObject<MutagenItem> PROTECTION = ExampleMod.ITEMS.register("mutagen_protection", () -> new MutagenItem(true));
    private MutagenContent() { }
    public static void register() { }
    public static final class MutagenItem extends MedicalItem {
        private final boolean protection;
        MutagenItem(boolean protection) {
            super(0, MedicalBalance.MED_COCKTAIL_USE_TICKS, null, null, null,
                    "hud.raidpack.medical.mutagen", "medcocktail", Rarity.RARE);
            this.protection = protection;
        }
        public boolean protection() { return protection; }
        private static boolean inRaidOrDungeon(Player player) {
            return AgropromRaid.isActive(player)
                    || com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player);
        }
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide && !inRaidOrDungeon(player)) {
                if (player instanceof ServerPlayer server) {
                    server.displayClientMessage(Component.translatable("g6.mutagen.only_in_raid"), true);
                }
                return InteractionResultHolder.fail(player.getItemInHand(hand));
            }
            return super.use(level, player, hand);
        }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            if (!level.isClientSide && entity instanceof ServerPlayer player && player.isAlive() && inRaidOrDungeon(player)) {
                RaidMutagenEffects.clear(player);
                player.addEffect(new MobEffectInstance(protection ? RaidMutagenEffects.PROTECTION.get()
                        : RaidMutagenEffects.MOBILITY.get(), -1, 0, false, false, true));
                if (!player.getAbilities().instabuild) stack.shrink(1);
            }
            return stack;
        }
    }
}
