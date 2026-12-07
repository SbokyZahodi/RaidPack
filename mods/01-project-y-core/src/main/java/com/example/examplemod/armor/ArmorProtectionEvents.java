package com.example.examplemod.armor;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.anomalies.AnomalyImpactDamage;
import com.example.examplemod.combat.PlayerHitZone;
import com.example.examplemod.compat.tacz.TaczPlayerHitZones;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import com.example.examplemod.inventory.ArtefactEquipment;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYArmorSync;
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
            // Falls have no suit split, but artefacts can still soften or worsen
            // them, so they get their own multiplier before the early exit.
            if (victim instanceof ServerPlayer faller && !faller.isCreative()
                    && event.getSource().is(DamageTypeTags.IS_FALL)) {
                event.setAmount(ArtefactEquipment.scale(faller, Stat.FALL_DAMAGE, amount));
            }
            return;
        }
        float remaining = stats == null ? amount : stats.scaleDamage(category, amount);
        if (victim instanceof ServerPlayer serverPlayer && !serverPlayer.isCreative()) {
            if (stats != null) applyPlayerArmorWear(serverPlayer, event.getSource(), category, amount);
            Stat artefactStat = artefactDamageStat(event.getSource(), category);
            if (artefactStat != null) remaining = ArtefactEquipment.scale(serverPlayer, artefactStat, remaining);
        }
        event.setAmount(remaining);
    }

    private static Stat artefactDamageStat(DamageSource source, ArmorStats.DamageCategory category) {
        if (source instanceof AnomalyImpactDamage) return Stat.ANOMALY_DAMAGE;
        // Heat answers to anomaly protection before the mutant/bullet branches:
        // lava, fire ticks, campfires and fireballs are all artefact anomalies.
        if (category == ArmorStats.DamageCategory.FIRE || source.is(DamageTypeTags.IS_FIRE)) {
            return Stat.ANOMALY_DAMAGE;
        }
        if (source.getEntity() instanceof MutantEntity || source.getDirectEntity() instanceof MutantEntity) {
            return Stat.MUTANT_DAMAGE;
        }
        return category == ArmorStats.DamageCategory.BULLET ? Stat.BULLET_DAMAGE : null;
    }

    private static void applyPlayerArmorWear(ServerPlayer player, DamageSource source,
                                             ArmorStats.DamageCategory category, float rawDamage) {
        ProjectYArmorStorage storage = ProjectYArmorStorage.loadFor(player);
        ItemStack detached = storage.getArmor();
        boolean fromStorage = !detached.isEmpty();
        ItemStack armor = fromStorage ? detached : player.getItemBySlot(EquipmentSlot.CHEST);
        if (armor.isEmpty() || !armor.isDamageableItem()) {
            return;
        }
        PlayerHitZone zone = category == ArmorStats.DamageCategory.BULLET
                ? TaczPlayerHitZones.zone(source, player)
                : PlayerHitZone.BODY;
        float wear = ArmorDurability.wearForDamage(category, zone, rawDamage);
        if (wear <= 0.0F) {
            return;
        }
        int beforeDamage = armor.getDamageValue();
        ArmorDurability.applyWear(armor, wear);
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
