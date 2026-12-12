package com.raidpack.compat.tacz;

import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.MutantEntity;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.KnockBackModifier;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.EntityKillByGunEvent;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.index.CommonGunIndex;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Project Y combat balance overrides for TaCZ firearms.
 *
 * <ul>
 *   <li>Caliber-based armor penetration against armored NPCs and bosses (wired in
 *   {@link com.raidpack.armor.ArmorProtectionEvents}): light 5%, medium 10%,
 *   medium-heavy 20%, heavy / sniper 30%. Player suit protection stays unchanged.</li>
 *   <li>Shotguns (type {@code shotgun} or {@code tacz:12g}) gain a damage
 *   multiplier against Zone mutants and no longer apply hit knockback.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class TaczWeaponBalance {
    public static final ResourceLocation AMMO_12G = ResourceLocation.tryBuild("tacz", "12g");
    public static final float LIGHT_PENETRATION = 0.05F;
    public static final float MEDIUM_PENETRATION = 0.10F;
    public static final float MEDIUM_HEAVY_PENETRATION = 0.20F;
    public static final float HEAVY_PENETRATION = 0.30F;
    public static final float SHOTGUN_MUTANT_DAMAGE_MULTIPLIER = 1.75F;

    private record ActiveShotgunHit(UUID victimId, long gameTime) {
        boolean matches(UUID id, long tick) {
            return victimId.equals(id) && gameTime == tick;
        }
    }

    /**
     * Tracks the living target currently inside a synchronous TaCZ shotgun
     * {@code tacAttackEntity} call on the server thread so only shotgun hit
     * knockback is suppressed while melee/slam/other knockback stays intact.
     */
    private static final ThreadLocal<ActiveShotgunHit> ACTIVE_SHOTGUN_HIT = new ThreadLocal<>();

    private TaczWeaponBalance() {
    }

    /** Caliber-based armor penetration fraction (0..1) applied against armored NPC suits. */
    public static float armorPenetration(ResourceLocation ammoId) {
        if (ammoId == null) {
            return 0.0F;
        }
        return switch (ammoId.toString()) {
            // Light: pistol, SMG and 12-gauge shells
            case "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:12g",
                    "tacz:46x30", "tacz:762x25" -> LIGHT_PENETRATION;
            // Medium: intermediate NATO/Chinese rifles, .357 Mag and 5.7x28
            case "tacz:556x45", "tacz:58x42", "tacz:357mag", "tacz:57x28",
                    "tacz:545x39" -> MEDIUM_PENETRATION;
            // Medium-heavy: 7.62x39 and comparable battle intermediates
            case "tacz:762x39", "tacz:68x51fury" -> MEDIUM_HEAVY_PENETRATION;
            // Heavy: full-power rifle, magnum handgun and sniper calibers
            case "tacz:308", "tacz:50ae", "tacz:500mag", "tacz:45_70",
                    "tacz:792x57", "tacz:30_06", "tacz:338", "tacz:50bmg",
                    "tacz:762x54" -> HEAVY_PENETRATION;
            default -> 0.0F;
        };
    }

    /** Caliber armor penetration for a direct projectile entity, or 0 for non-TaCZ sources. */
    public static float armorPenetrationOfBullet(Entity directEntity) {
        if (!(directEntity instanceof EntityKineticBullet bullet)) {
            return 0.0F;
        }
        return armorPenetration(resolveAmmoId(bullet, bullet.getGunId()));
    }

    /**
     * Scales bullet damage against an NPC suit with caliber penetration.
     *
     * <p>Applies {@code amount * (1 - suitBullet * (1 - penetration))} linearly to both
     * TaCZ damage parts so the total matches {@code dmg * pen + dmg * (1 - pen) * (1 - suitBullet)}
     * regardless of the weapon's vanilla {@code armor_ignore} value.</p>
     */
    public static float scaleNpcBulletDamage(float amount, float suitBulletProtection, float penetration) {
        if (amount <= 0.0F || !Float.isFinite(amount)) {
            return amount;
        }
        float prot = Math.max(0.0F, Math.min(1.0F, suitBulletProtection));
        float pen = Math.max(0.0F, Math.min(1.0F, penetration));
        float effectiveProtection = prot * (1.0F - pen);
        return Math.max(0.0F, amount * (1.0F - effectiveProtection));
    }

    /** Pure check for shotguns by TaCZ weapon type or 12-gauge ammunition. */
    public static boolean isShotgunWeapon(String gunType, ResourceLocation ammoId) {
        return "shotgun".equals(gunType) || AMMO_12G.equals(ammoId);
    }

    /** Pure server-side base damage scaling before headshot and AP split. */
    public static float scaleDamage(float baseDamage, ResourceLocation ammoId, String gunType,
                                    boolean mutantVictim) {
        if (baseDamage <= 0.0F || !Float.isFinite(baseDamage)) {
            return baseDamage;
        }
        return mutantVictim && isShotgunWeapon(gunType, ammoId)
                ? baseDamage * SHOTGUN_MUTANT_DAMAGE_MULTIPLIER
                : baseDamage;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onGunHurtPre(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.isCanceled()) {
            return;
        }
        Entity bullet = event.getBullet();
        ResourceLocation gunId = resolveGunId(event.getGunId(), bullet);
        ResourceLocation ammoId = resolveAmmoId(bullet, gunId);
        String gunType = resolveGunType(gunId);
        boolean mutantVictim = resolveLivingVictim(event.getHurtEntity()) instanceof MutantEntity;
        float base = event.getBaseAmount();
        float scaled = scaleDamage(base, ammoId, gunType, mutantVictim);
        if (scaled != base) {
            event.setBaseAmount(scaled);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void trackShotgunHitPre(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.isCanceled()) {
            return;
        }
        Entity bullet = event.getBullet();
        ResourceLocation gunId = resolveGunId(event.getGunId(), bullet);
        ResourceLocation ammoId = resolveAmmoId(bullet, gunId);
        String gunType = resolveGunType(gunId);
        LivingEntity living = resolveLivingVictim(event.getHurtEntity());
        if (living != null && isShotgunWeapon(gunType, ammoId)) {
            ACTIVE_SHOTGUN_HIT.set(new ActiveShotgunHit(living.getUUID(), living.level().getGameTime()));
        } else {
            ACTIVE_SHOTGUN_HIT.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void clearShotgunHitPost(EntityHurtByGunEvent.Post event) {
        if (event.getLogicalSide() == LogicalSide.SERVER) {
            ACTIVE_SHOTGUN_HIT.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void clearShotgunHitKill(EntityKillByGunEvent event) {
        if (event.getLogicalSide() == LogicalSide.SERVER) {
            ACTIVE_SHOTGUN_HIT.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide) {
            return;
        }
        ActiveShotgunHit hit = ACTIVE_SHOTGUN_HIT.get();
        if (hit == null) {
            return;
        }
        if (!hit.matches(victim.getUUID(), victim.level().getGameTime())) {
            return;
        }
        // TaCZ sets KnockBackModifier >= 0 strictly for the duration of tacAttackEntity
        // and resets it to -1 immediately afterwards.
        if (KnockBackModifier.fromLivingEntity(victim).getKnockBackStrength() >= 0.0D) {
            event.setStrength(0.0F);
            event.setCanceled(true);
        }
    }

    private static LivingEntity resolveLivingVictim(Entity entity) {
        if (entity instanceof LivingEntity living) {
            return living;
        }
        if (entity instanceof PartEntity<?> part && part.getParent() instanceof LivingEntity living) {
            return living;
        }
        return null;
    }

    private static ResourceLocation resolveGunId(ResourceLocation eventGunId, Entity bullet) {
        if (eventGunId != null) {
            return eventGunId;
        }
        return bullet instanceof EntityKineticBullet kb ? kb.getGunId() : null;
    }

    private static ResourceLocation resolveAmmoId(Entity bullet, ResourceLocation gunId) {
        if (bullet instanceof EntityKineticBullet kb && kb.getAmmoId() != null) {
            return kb.getAmmoId();
        }
        if (gunId == null) {
            return null;
        }
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(CommonGunIndex::getGunData)
                .map(data -> data == null ? null : data.getAmmoId())
                .orElse(null);
    }

    private static String resolveGunType(ResourceLocation gunId) {
        if (gunId == null) {
            return "";
        }
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(CommonGunIndex::getType)
                .orElse("");
    }
}
