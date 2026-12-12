package com.raidpack.combat;

import com.raidpack.ExampleMod;
import com.raidpack.compat.tacz.TaczPlayerHitZones;
import com.raidpack.armor.ArmorProtectionEvents;
import com.raidpack.armor.ArmorStats;
import com.raidpack.combat.CombatImpact;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.network.CombatImpactPacket;
import com.raidpack.network.ModNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server source of truth for player combat impact. Runs after armor scaling
 * so the client punch matches the damage that actually landed.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class CombatImpactEvents {
    private CombatImpactEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingDamageEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide || player.isSpectator()) {
            return;
        }
        float amount = event.getAmount();
        if (amount < CombatImpact.MIN_AMOUNT) {
            return;
        }
        CombatImpact.Kind kind = CombatImpact.kindOf(ArmorProtectionEvents.classify(event.getSource()));
        if (kind == null) {
            return;
        }
        float dirX = 0.0F;
        float dirZ = 0.0F;
        Entity attacker = attackerOf(event.getSource());
        if (attacker != null && attacker != player) {
            dirX = (float) (attacker.getX() - player.getX());
            dirZ = (float) (attacker.getZ() - player.getZ());
        }
        boolean armored = CombatImpact.armored(ArmorStats.wornStats(player), kind);
        ArtefactProperties.Effects effects = ArtefactEquipment.effects(player);
        if (amount >= 1.0F && effects.has(UniqueEffect.OSKOLOK_ADRENALINE)) {
            ArtefactEquipment.triggerOskolokAdrenaline(player);
        }
        float punchScale = Math.max(0.20F, Math.min(1.40F,
                1.0F - effects.quarters(Stat.COMBAT_STABILITY) / 400.0F));
        if (ArtefactEquipment.isOskolokAdrenalineActive(player)) {
            punchScale = Math.min(punchScale, 0.15F);
        }
        ModNetworking.sendToPlayer(player, new CombatImpactPacket(
                kind.ordinal(), amount, dirX, dirZ, armored,
                TaczPlayerHitZones.zone(event.getSource(), player).ordinal(), punchScale));
    }

    private static Entity attackerOf(DamageSource source) {
        if (source == null) {
            return null;
        }
        Entity owner = source.getEntity();
        if (owner != null) {
            return owner;
        }
        return source.getDirectEntity();
    }
}
