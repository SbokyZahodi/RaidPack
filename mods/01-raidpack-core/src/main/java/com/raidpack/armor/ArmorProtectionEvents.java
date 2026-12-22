package com.raidpack.armor;

import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.combat.PlayerHitZone;
import com.raidpack.compat.tacz.TaczPlayerHitZones;
import com.raidpack.compat.tacz.TaczWeaponBalance;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYArmorSync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Applies the per-suit bullet/mutant/anomaly damage split.
 *
 * <p>Suits carry no vanilla armor numbers, so this handler multiplies the
 * {@link LivingHurtEvent} amount by the matching {@link ArmorStats}
 * fraction:</p>
 * <ul>
 *   <li>projectile / TaCZ gun damage — {@code bullet};</li>
 *   <li>mob melee (mutants, wildlife) — {@code mutant}, PvP excluded;</li>
 *   <li>{@code magic} (anomaly discharge, raid boundary) — environmental
 *   average (bio/thermal/radiation);</li>
 *   <li>fire/lava/hot floor (zharka burn) — {@code thermal};</li>
 *   <li>anything else — untouched.</li>
 * </ul>
 *
 * <p>NPCs in legacy suits (vanilla chest slot) are covered too: lookup falls
 * back to the vanilla slot when the detached card is empty or the victim is
 * not a player.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArmorProtectionEvents {
    private ArmorProtectionEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingHurtEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide) {
            return;
        }
        float amount = event.getAmount();
        if (amount <= 0.0F) {
            return;
        }
        // Module bonuses (reinforced plates) must reach the damage split, so
        // read the effective numbers instead of the raw suit table.
        ArmorStats stats = ArmorModifications.effectiveStats(victim);
        ArmorStats.DamageCategory category = classify(event.getSource());
        if (category == ArmorStats.DamageCategory.OTHER) {
            return;
        }
        if (victim instanceof ServerPlayer serverPlayer && !serverPlayer.isCreative()) {
            ArtefactProperties.Effects artefactEffects = ArtefactEquipment.effects(serverPlayer);
            if ((event.getSource().is(DamageTypes.ON_FIRE) || event.getSource().is(DamageTypes.IN_FIRE))
                    && artefactEffects.has(UniqueEffect.KRIOGEN_THERMOSTASIS)) {
                serverPlayer.clearFire();
                event.setCanceled(true);
                return;
            }
            if (event.getSource().getEntity() instanceof MutantEntity mutant && mutant.isAlive()
                    && artefactEffects.has(UniqueEffect.ZERKALO_DISCHARGE)
                    && ArtefactEquipment.tryConsumeZerkaloDischarge(serverPlayer)) {
                mutant.hurt(serverPlayer.damageSources().magic(), 6.0F);
                double dx = serverPlayer.getX() - mutant.getX();
                double dz = serverPlayer.getZ() - mutant.getZ();
                mutant.knockback(1.1D, dx, dz);
            }
            if (stats != null) applyPlayerArmorWear(serverPlayer, event.getSource(), category, amount);
            Stat protectionStat = protectionStat(event.getSource(), category);
            if (protectionStat != null) {
                ItemStack wornArmor = wornArmorStack(serverPlayer);
                ArmorProfile profile = ArmorProgression.profile(wornArmor);
                boolean intact = profile != null && ArmorDurability.protectionFactor(wornArmor) > 0.0F;
                float suitFraction = stats == null ? 0.0F : stats.protectionFor(category);
                boolean headshot = category == ArmorStats.DamageCategory.BULLET
                        && TaczPlayerHitZones.zone(event.getSource(), serverPlayer) == PlayerHitZone.HEAD;
                float spiralBonus = serverPlayer.isSprinting()
                        && artefactEffects.has(UniqueEffect.SPIRAL_MOMENTUM) ? 0.30F : 0.0F;
                float total = combinedPhysicalProtection(profile, intact, suitFraction,
                        artefactEffects.quarters(protectionStat), spiralBonus, headshot);
                float remaining = Math.max(0.0F, amount * (1.0F - total));
                if (category == ArmorStats.DamageCategory.BULLET) {
                    if (artefactEffects.has(UniqueEffect.PRIZMA_REFRACTION) && headshot) {
                        remaining *= 0.70F;
                    }
                    if (remaining >= 1.5F && artefactEffects.has(UniqueEffect.KRISTAL_SHELL)
                            && ArtefactEquipment.tryConsumeKristalShell(serverPlayer)) {
                        remaining *= 0.60F;
                    }
                }
                event.setAmount(remaining);
                return;
            }
        }
        float remaining;
        if (stats == null) {
            remaining = amount;
        } else if (!(victim instanceof Player) && category == ArmorStats.DamageCategory.BULLET) {
            float penetration = TaczWeaponBalance.armorPenetrationOfBullet(event.getSource().getDirectEntity());
            remaining = TaczWeaponBalance.scaleNpcBulletDamage(amount, stats.bullet(), penetration);
        } else {
            remaining = stats.scaleDamage(category, amount);
        }
        if (victim instanceof ServerPlayer serverPlayer && !serverPlayer.isCreative()) {
            Stat artefactStat = artefactDamageStat(event.getSource(), category);
            if (artefactStat == Stat.ANOMALY_PROTECTION) {
                int quarters = ArtefactEquipment.effects(serverPlayer).quarters(Stat.ANOMALY_PROTECTION);
                float factor = Math.max(0.20F, Math.min(1.80F, 1.0F - quarters / 400.0F));
                remaining = Math.max(0.0F, remaining * factor);
            }
        }
        event.setAmount(remaining);
    }

    /**
     * Combined physical protection (suit + artefacts + movement perks), capped by suit class
     * (Combat 80%, Combined 65%, Scientific 50%, Clothing 35%, Unarmored/broken 25%).
     * Direct headshots scale suit bullet protection by the suit's helmet coverage.
     */
    public static float combinedPhysicalProtection(ArmorProfile profile, boolean intact,
                                                   float suitFraction, int artefactQuarters,
                                                   float extraBonus, boolean headshot) {
        float cap = ArmorBalanceRules.physicalProtectionCap(intact && profile != null ? profile.suitClass() : null);
        float effectiveSuit = intact ? suitFraction : 0.0F;
        if (headshot && intact && profile != null) {
            effectiveSuit *= profile.headProtection().bulletFactor();
        }
        return Math.max(0.0F, Math.min(cap, effectiveSuit + artefactQuarters / 400.0F + extraBonus));
    }

    private static ItemStack wornArmorStack(ServerPlayer player) {
        ItemStack detached = ProjectYArmorStorage.loadFor(player).getArmor();
        return !detached.isEmpty() ? detached : player.getItemBySlot(EquipmentSlot.CHEST);
    }

    /** Additive protection stat for bullet/rupture hits, or null for the old path. */
    private static Stat protectionStat(DamageSource source, ArmorStats.DamageCategory category) {
        if (source.getEntity() instanceof MutantEntity || source.getDirectEntity() instanceof MutantEntity) {
            return Stat.RUPTURE_PROTECTION;
        }
        return category == ArmorStats.DamageCategory.BULLET ? Stat.BULLET_PROTECTION : null;
    }

    private static Stat artefactDamageStat(DamageSource source, ArmorStats.DamageCategory category) {
        if (source instanceof AnomalyImpactDamage) return Stat.ANOMALY_PROTECTION;
        // Heat answers to unified anomaly protection: lava, fire, campfires and fireballs.
        if (category == ArmorStats.DamageCategory.FIRE || source.is(DamageTypeTags.IS_FIRE)) {
            return Stat.ANOMALY_PROTECTION;
        }
        return null;
    }

    private static void applyPlayerArmorWear(ServerPlayer player, DamageSource source,
                                             ArmorStats.DamageCategory category, float rawDamage) {
        PlayerHitZone zone = category == ArmorStats.DamageCategory.BULLET
                ? TaczPlayerHitZones.zone(source, player)
                : PlayerHitZone.BODY;
        applyPlayerArmorWear(player, ArmorDurability.wearForDamage(category, zone, rawDamage));
    }

    /**
     * Applies unscaled wear to the worn suit, respecting its progression wear
     * multiplier. Works for both detached suit storage and the vanilla chest slot.
     */
    public static void applyPlayerArmorWear(ServerPlayer player, float wear) {
        if (player == null || player.level().isClientSide || wear <= 0.0F
                || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            return;
        }
        ProjectYArmorStorage storage = ProjectYArmorStorage.loadFor(player);
        ItemStack detached = storage.getArmor();
        boolean fromStorage = !detached.isEmpty();
        ItemStack armor = fromStorage ? detached : player.getItemBySlot(EquipmentSlot.CHEST);
        if (armor.isEmpty() || !armor.isDamageableItem()) {
            return;
        }
        float scaledWear = wear * ArmorProgression.wearMultiplier(armor);
        if (scaledWear <= 0.0F) {
            return;
        }
        int beforeDamage = armor.getDamageValue();
        ArmorDurability.applyWear(armor, scaledWear);
        boolean durabilityChanged = armor.getDamageValue() != beforeDamage;
        if (fromStorage) {
            storage.setItem(ProjectYArmorStorage.SLOT, armor);
            if (durabilityChanged) {
                ProjectYArmorSync.syncPlayer(player);
            }
        } else if (durabilityChanged) {
            player.setItemSlot(EquipmentSlot.CHEST, armor);
        }
    }

    /** Pure classifier, unit-testable without Forge events. */
    public static ArmorStats.DamageCategory classify(DamageSource source) {
        if (source == null) {
            return ArmorStats.DamageCategory.OTHER;
        }
        if (isBullet(source)) {
            return ArmorStats.DamageCategory.BULLET;
        }
        if (isMutant(source)) {
            return ArmorStats.DamageCategory.MUTANT;
        }
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) {
            return ArmorStats.DamageCategory.ANOMALY;
        }
        if (source.is(DamageTypes.ON_FIRE) || source.is(DamageTypes.IN_FIRE)
                || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR)) {
            return ArmorStats.DamageCategory.FIRE;
        }
        return ArmorStats.DamageCategory.OTHER;
    }

    private static boolean isBullet(DamageSource source) {
        // Vanilla has no generic PROJECTILE key (1.20.1): arrows, tridents,
        // mob projectiles and TaCZ's own bullet type all arrive here.
        if (source.is(DamageTypes.ARROW) || source.is(DamageTypes.MOB_PROJECTILE)) {
            return true;
        }
        String msgId = safeMsgId(source);
        if (msgId.contains("tacz") || msgId.contains("gun") || msgId.contains("bullet")
                || msgId.contains("projectile") || msgId.contains("firearm")) {
            return true;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof net.minecraft.world.entity.projectile.Projectile) {
            return true;
        }
        if (direct != null) {
            String className = direct.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (className.contains("tacz") || className.contains("bullet")
                    || className.contains("projectile")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMutant(DamageSource source) {
        Entity direct = source.getDirectEntity();
        Entity attacker = source.getEntity();
        // PvP is never "mutant damage".
        if (direct instanceof Player || attacker instanceof Player) {
            return false;
        }
        if (direct != null) {
            String className = direct.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (className.contains("mutant")) {
                return true;
            }
        }
        if (attacker != null) {
            String className = attacker.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (className.contains("mutant")) {
                return true;
            }
        }
        return source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_PROJECTILE);
    }

    private static String safeMsgId(DamageSource source) {
        try {
            return source.type().msgId().toLowerCase(java.util.Locale.ROOT);
        } catch (Exception ignored) {
            return "";
        }
    }
}
