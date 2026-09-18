package com.example.examplemod.armor;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Applies the per-suit bullet/mutant/anomaly split on top of vanilla armor.
 *
 * <p>Vanilla {@code ARMOR}/{@code ARMOR_TOUGHNESS} (re-applied by
 * {@code ProjectYArmorSync} from the detached card) cannot tell a TaCZ bullet
 * from mutant claws, so this handler multiplies the {@link LivingHurtEvent}
 * amount by the matching {@link ArmorStats} fraction <em>before</em> vanilla
 * reduction stacks on top:</p>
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
        ArmorStats stats = ArmorStats.wornStats(victim);
        if (stats == null) {
            return;
        }
        ArmorStats.DamageCategory category = classify(event.getSource());
        if (category == ArmorStats.DamageCategory.OTHER) {
            return;
        }
        event.setAmount(stats.scaleDamage(category, amount));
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
