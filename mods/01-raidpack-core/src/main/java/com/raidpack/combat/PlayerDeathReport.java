package com.raidpack.combat;

import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.armor.ArmorProtectionEvents;
import com.raidpack.armor.ArmorStats;
import com.raidpack.combat.PlayerDeathEvents.Classification;
import com.raidpack.combat.PlayerDeathRadio.RadioCause;
import com.raidpack.compat.tacz.TaczPlayerHitZones;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * Immersive in-world cause-of-death lines shown inside the failed raid summary
 * card and stored in the PDA raid history: shooter, weapon and hit zone for
 * gunfire; species-aware lines for mutants; distinct lines for each anomaly,
 * contamination type and Zone hazard.
 */
public final class PlayerDeathReport {
    private PlayerDeathReport() {
    }

    public static Component fromDeath(DamageSource source, ServerPlayer player,
                                      Classification forced, Classification classified) {
        if (forced != null) {
            return fromForced(forced);
        }
        RadioCause radioCause = classified != null ? classified.radioCause() : RadioCause.GENERIC;
        if (source == null) {
            return forRadioCause(radioCause);
        }

        String msgId = safeMsgId(source);

        // 1. Contamination / drug toxicity
        if (msgId.contains("infection") || source.is(DamageTypes.WITHER)) {
            return forRadioCause(radioCause);
        }

        // 2. Direct anomaly impacts
        if (source instanceof AnomalyImpactDamage anomalyDamage) {
            if (anomalyDamage.roamingType() != null) {
                return forRoamingAnomaly(anomalyDamage.roamingType());
            }
            return forAnomaly(anomalyDamage.anomalyType());
        }

        // 3. Bullet / projectile hits (shooter, weapon and exact TaCZ hit zone)
        ArmorStats.DamageCategory category = ArmorProtectionEvents.classify(source);
        if (category == ArmorStats.DamageCategory.BULLET) {
            PlayerHitZone zone = TaczPlayerHitZones.trackedZone(source, player);
            Entity attacker = source.getEntity();
            Component shooter = (attacker != null && attacker != player)
                    ? entityDisplayName(attacker) : null;
            Component weapon = resolveGunWeapon(source, player, attacker);
            return formatGunfire(shooter, weapon, zone);
        }

        // 4. Mutants
        if (category == ArmorStats.DamageCategory.MUTANT
                || source.getEntity() instanceof MutantEntity
                || source.getDirectEntity() instanceof MutantEntity) {
            if (radioCause != RadioCause.MUTANT_GENERIC) {
                return forRadioCause(radioCause);
            }
            Entity mutant = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
            Component name = (mutant != null && mutant != player) ? entityDisplayName(mutant) : null;
            return name != null
                    ? Component.translatable("death.raidpack.summary.mutant.named", name)
                    : Component.translatable("death.raidpack.summary.mutant.generic");
        }

        // 5. Blowout / Emission
        if (msgId.contains("blowout") || msgId.contains("emission")) {
            return Component.translatable("death.raidpack.summary.blowout");
        }

        // 6. Explosions
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            Entity attacker = source.getEntity();
            Component killer = (attacker != null && attacker != player) ? entityDisplayName(attacker) : null;
            return killer != null
                    ? Component.translatable("death.raidpack.summary.explosion_by", killer)
                    : Component.translatable("death.raidpack.summary.explosion");
        }

        // 7. Environmental / survival hazards
        if (source.is(DamageTypes.FALL)) {
            return Component.translatable("death.raidpack.summary.fall");
        }
        if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR)) {
            return Component.translatable("death.raidpack.summary.fire");
        }
        if (source.is(DamageTypes.DROWN)) {
            return Component.translatable("death.raidpack.summary.drown");
        }
        if (source.is(DamageTypes.STARVE)) {
            return Component.translatable("death.raidpack.summary.starve");
        }
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
            return Component.translatable("death.raidpack.summary.void");
        }
        if (source.is(DamageTypes.IN_WALL)) {
            return Component.translatable("death.raidpack.summary.in_wall");
        }
        if (source.is(DamageTypes.CRAMMING)) {
            return Component.translatable("death.raidpack.summary.cramming");
        }
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) {
            return Component.translatable("death.raidpack.summary.anomaly.generic");
        }

        // 8. Melee or other entity attacker
        Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        if (attacker != null && attacker != player) {
            Component killer = entityDisplayName(attacker);
            if (killer != null) {
                Component weapon = attacker instanceof LivingEntity living && !living.getMainHandItem().isEmpty()
                        ? living.getMainHandItem().getHoverName().copy() : null;
                return weapon != null
                        ? Component.translatable("death.raidpack.summary.melee.attacker_weapon", killer, weapon)
                        : Component.translatable("death.raidpack.summary.melee.attacker", killer);
            }
        }

        return forRadioCause(radioCause);
    }

    public static Component fromForced(Classification forced) {
        if (forced == null) {
            return Component.translatable("death.raidpack.summary.generic");
        }
        return switch (forced.radioCause()) {
            case HEADSHOT -> formatGunfire(null, null, PlayerHitZone.HEAD);
            case GUNFIRE -> formatGunfire(null, null, PlayerHitZone.BODY);
            default -> forRadioCause(forced.radioCause());
        };
    }

    public static Component formatGunfire(Component shooter, Component weapon, PlayerHitZone zone) {
        boolean hasShooter = shooter != null && !shooter.getString().isBlank();
        boolean hasWeapon = weapon != null && !weapon.getString().isBlank();
        if (zone != null) {
            String prefix = "death.raidpack.summary.gun." + zone.name().toLowerCase(Locale.ROOT);
            if (hasShooter && hasWeapon) {
                return Component.translatable(prefix + ".attacker_weapon", shooter, weapon);
            }
            if (hasShooter) {
                return Component.translatable(prefix + ".attacker", shooter);
            }
            if (hasWeapon) {
                return Component.translatable(prefix + ".weapon", weapon);
            }
            return Component.translatable(prefix);
        }
        if (hasShooter && hasWeapon) {
            return Component.translatable("death.raidpack.summary.gun.attacker_weapon", shooter, weapon);
        }
        if (hasShooter) {
            return Component.translatable("death.raidpack.summary.gun.attacker", shooter);
        }
        if (hasWeapon) {
            return Component.translatable("death.raidpack.summary.gun.weapon", weapon);
        }
        return Component.translatable("death.raidpack.summary.gun.generic");
    }

    public static Component forRoamingAnomaly(com.raidpack.anomalies.roaming.RoamingAnomalyType type) {
        if (type == null) {
            return Component.translatable("death.raidpack.summary.anomaly.generic");
        }
        return switch (type) {
            case KATUN -> Component.translatable("death.raidpack.summary.anomaly.katun");
            case BALL_LIGHTNING -> Component.translatable("death.raidpack.summary.anomaly.ball_lightning");
            case MOLE -> Component.translatable("death.raidpack.summary.anomaly.mole");
            case VORTEX -> Component.translatable("death.raidpack.summary.anomaly.vortex");
        };
    }

    public static Component forAnomaly(AnomalyType type) {
        if (type == null) {
            return Component.translatable("death.raidpack.summary.anomaly.generic");
        }
        return switch (type) {
            case ELECTRA -> Component.translatable("death.raidpack.summary.anomaly.electra");
            case LIGHTER -> Component.translatable("death.raidpack.summary.anomaly.lighter");
            case KISSEL -> Component.translatable("death.raidpack.summary.anomaly.kissel");
            case STEAM -> Component.translatable("death.raidpack.summary.anomaly.steam");
            case CAROUSEL -> Component.translatable("death.raidpack.summary.anomaly.carousel");
            case TRAMPOLINE -> Component.translatable("death.raidpack.summary.anomaly.trampoline");
            case BLACKHOLE -> Component.translatable("death.raidpack.summary.anomaly.blackhole");
        };
    }

    public static Component forRadioCause(RadioCause cause) {
        if (cause == null) {
            return Component.translatable("death.raidpack.summary.generic");
        }
        return switch (cause) {
            case HEADSHOT -> Component.translatable("death.raidpack.summary.gun.head");
            case GUNFIRE -> Component.translatable("death.raidpack.summary.gun.generic");
            case MUTANT_BLOODSUCKER -> Component.translatable("death.raidpack.summary.mutant.bloodsucker");
            case MUTANT_SNORK -> Component.translatable("death.raidpack.summary.mutant.snork");
            case MUTANT_CHIMERA -> Component.translatable("death.raidpack.summary.mutant.chimera");
            case MUTANT_DOG -> Component.translatable("death.raidpack.summary.mutant.dog");
            case MUTANT_PSEUDODOG -> Component.translatable("death.raidpack.summary.mutant.pseudodog");
            case MUTANT_BOAR -> Component.translatable("death.raidpack.summary.mutant.boar");
            case MUTANT_FLESH -> Component.translatable("death.raidpack.summary.mutant.flesh");
            case MUTANT_GIANT -> Component.translatable("death.raidpack.summary.mutant.giant");
            case MUTANT_CAT -> Component.translatable("death.raidpack.summary.mutant.cat");
            case MUTANT_TUSHKAN -> Component.translatable("death.raidpack.summary.mutant.tushkan");
            case MUTANT_GENERIC -> Component.translatable("death.raidpack.summary.mutant.generic");
            case INFECTION_RADIATION -> Component.translatable("death.raidpack.summary.infection.radiation");
            case INFECTION_BIO -> Component.translatable("death.raidpack.summary.infection.bio");
            case INFECTION_THERMAL -> Component.translatable("death.raidpack.summary.infection.thermal");
            case INFECTION_PSI -> Component.translatable("death.raidpack.summary.infection.psi");
            case INFECTION_TOXICITY -> Component.translatable("death.raidpack.summary.infection.toxicity");
            case ANOMALY_ELECTRA -> Component.translatable("death.raidpack.summary.anomaly.electra");
            case ANOMALY_LIGHTER -> Component.translatable("death.raidpack.summary.anomaly.lighter");
            case ANOMALY_KISSEL -> Component.translatable("death.raidpack.summary.anomaly.kissel");
            case ANOMALY_STEAM -> Component.translatable("death.raidpack.summary.anomaly.steam");
            case ANOMALY_CAROUSEL -> Component.translatable("death.raidpack.summary.anomaly.carousel");
            case ANOMALY_TRAMPOLINE -> Component.translatable("death.raidpack.summary.anomaly.trampoline");
            case ANOMALY_BLACKHOLE -> Component.translatable("death.raidpack.summary.anomaly.blackhole");
            case ANOMALY_GENERIC -> Component.translatable("death.raidpack.summary.anomaly.generic");
            case BLOWOUT -> Component.translatable("death.raidpack.summary.blowout");
            case FALL -> Component.translatable("death.raidpack.summary.fall");
            case EXPLOSION -> Component.translatable("death.raidpack.summary.explosion");
            case FIRE -> Component.translatable("death.raidpack.summary.fire");
            case DROWN -> Component.translatable("death.raidpack.summary.drown");
            case GENERIC -> Component.translatable("death.raidpack.summary.generic");
        };
    }

    private static Component resolveGunWeapon(DamageSource source, ServerPlayer player, Entity attacker) {
        if (attacker instanceof LivingEntity living) {
            ItemStack mainHand = living.getMainHandItem();
            if (!mainHand.isEmpty()) {
                return mainHand.getHoverName().copy();
            }
        }
        ResourceLocation gunId = TaczPlayerHitZones.trackedGunId(source, player);
        if (gunId != null) {
            try {
                ItemStack built = GunItemBuilder.create().setId(gunId).build();
                if (!built.isEmpty()) {
                    return built.getHoverName().copy();
                }
            } catch (RuntimeException ignored) {
                // Fall back to omitting weapon rather than leaking a raw id.
            }
        }
        return null;
    }

    private static Component entityDisplayName(Entity entity) {
        if (entity == null) {
            return null;
        }
        Component name = entity.getDisplayName();
        if (name == null) {
            return null;
        }
        String text = name.getString().trim();
        if (text.isEmpty() || text.startsWith("entity.")) {
            return null;
        }
        return name.copy();
    }

    private static String safeMsgId(DamageSource source) {
        try {
            return source.type().msgId().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return "";
        }
    }
}
