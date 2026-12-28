package com.raidpack.medical;

import com.raidpack.ExampleMod;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.hideout.api.HideoutRaidEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.*;

/** Separate from meals and medicine: exactly one dose, scoped to one raid. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidMutagenEffects {
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ExampleMod.MODID);
    public static final RegistryObject<MobEffect> MOBILITY = EFFECTS.register("mutagen_mobility", () ->
            new MutagenEffect().addAttributeModifier(Attributes.MOVEMENT_SPEED,
                    "5c105cb2-2de7-44c5-9e6c-34e6eb7c182a", .15, AttributeModifier.Operation.MULTIPLY_TOTAL));
    public static final RegistryObject<MobEffect> PROTECTION = EFFECTS.register("mutagen_protection", MutagenEffect::new);
    private RaidMutagenEffects() { }
    private static final class MutagenEffect extends MobEffect {
        MutagenEffect() { super(MobEffectCategory.BENEFICIAL, 0xD6AB64); }
    }
    public static void register(IEventBus bus) { EFFECTS.register(bus); }
    public static void clear(ServerPlayer player) { player.removeEffect(MOBILITY.get()); player.removeEffect(PROTECTION.get()); }
    @SubscribeEvent public static void lifecycle(HideoutRaidEvent event) { clear(event.player); }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
    private static boolean inRaidOrDungeon(ServerPlayer player) {
        return AgropromRaid.isActive(player)
                || com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player);
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player
                && !inRaidOrDungeon(player)) clear(player);
    }
    @SubscribeEvent public static void hurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && inRaidOrDungeon(player)
                && player.hasEffect(PROTECTION.get())
                && !event.getSource().is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
            event.setAmount(event.getAmount() * .85F);
    }
}
