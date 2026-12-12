package com.raidpack.ai.corpse;

import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.simulation.api.FactionMembership;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Project Y's custom physical corpse path for mutants and raid NPCs.
 *
 * <p>Tracks exact TaCZ gunfire hits (headshot, hit height, shoulder side, bullet vector,
 * shotgun burst damage) and melee/explosion/anomaly damage right before death so the
 * server ragdoll receives localized, weapon-scaled physical impact on frame 0.</p>
 */
@Mod.EventBusSubscriber(modid = com.raidpack.ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpseSpawnEvents {
    /** Victims already replaced by a corpse; their drops must be suppressed. */
    private static final Set<UUID> REPLACED = new HashSet<>();
    /** Short-lived recent hit memory keyed by living victim; accumulates shotgun pellets in one tick. */
    private static final Map<LivingEntity, TrackedHit> RECENT_HITS = new WeakHashMap<>();

    private static final class TrackedHit {
        long tick;
        float dirX, dirY, dirZ;
        float heightSum, lateralSum, weightSum;
        float totalDamage;
        boolean headshot;
        boolean gunfire;
    }

    private CorpseSpawnEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGunHit(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.isCanceled()) return;
        if (!(event.getHurtEntity() instanceof LivingEntity victim)) return;
        if (!isCorpseCandidate(victim)) return;

        long now = victim.level().getGameTime();
        Entity bullet = event.getBullet();
        Entity attacker = event.getAttacker();
        Vec3 dir = Vec3.ZERO;
        float height = 0.62F;
        float lateral = 0.0F;
        if (bullet != null) {
            Vec3 vel = bullet.getDeltaMovement();
            if (vel.lengthSqr() > 1e-6D) dir = vel.normalize();
            double tall = Math.max(0.35D, victim.getBbHeight());
            height = clamp((float) ((bullet.getY() - victim.getY()) / tall), 0F, 1F);
            double yaw = Math.toRadians(victim.yBodyRot);
            double dx = bullet.getX() - victim.getX();
            double dz = bullet.getZ() - victim.getZ();
            double right = dx * Math.cos(yaw) + dz * Math.sin(yaw);
            lateral = clamp((float) (right / Math.max(0.22D, victim.getBbWidth() * 0.5D)), -1F, 1F);
        }
        if (dir.lengthSqr() < 1e-6D && attacker != null) {
            Vec3 diff = victim.position().subtract(attacker.position());
            if (diff.lengthSqr() > 1e-6D) dir = diff.normalize();
        }
        boolean headshot = event.isHeadShot() || height > 0.78F;
        float dmg = Math.max(1F, event.getBaseAmount())
                * (headshot ? Math.max(1F, event.getHeadshotMultiplier()) : 1F);
        recordHit(victim, now, dir, height, lateral, dmg, headshot, true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.isCanceled() || event.getAmount() <= 0F) return;
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !isCorpseCandidate(victim)) return;

        long now = victim.level().getGameTime();
        TrackedHit existing = RECENT_HITS.get(victim);
        // Do not overwrite exact TaCZ bullet coordinates captured in the same tick; just refresh damage if larger.
        if (existing != null && existing.gunfire && now - existing.tick <= 1) {
            if (event.getAmount() > existing.totalDamage) {
                existing.totalDamage = event.getAmount();
            }
            return;
        }
        DamageSource source = event.getSource();
        Vec3 dir = directionFromSource(victim, source);
        float height = 0.58F;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()) {
            height = clamp((float) ((direct.getY() - victim.getY()) / Math.max(0.35D, victim.getBbHeight())), 0F, 1F);
        }
        recordHit(victim, now, dir, height, 0F, event.getAmount(), height > 0.78F, false);
    }

    private static void recordHit(LivingEntity victim, long tick, Vec3 dir, float height, float lateral,
                                  float damage, boolean headshot, boolean gunfire) {
        TrackedHit hit = RECENT_HITS.get(victim);
        if (hit == null || tick - hit.tick > 2 || hit.gunfire != gunfire) {
            hit = new TrackedHit();
            RECENT_HITS.put(victim, hit);
        }
        hit.tick = tick;
        hit.gunfire = gunfire;
        float w = Math.max(1F, damage);
        hit.dirX += (float) dir.x * w;
        hit.dirY += (float) dir.y * w;
        hit.dirZ += (float) dir.z * w;
        hit.heightSum += height * w;
        hit.lateralSum += lateral * w;
        hit.weightSum += w;
        hit.totalDamage += damage;
        hit.headshot |= headshot;
    }

    private static boolean isCorpseCandidate(LivingEntity victim) {
        return victim instanceof MutantEntity
                || (victim instanceof AutoGunOperator operator && isProjectYNpc(operator));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (event.isCanceled() || victim.level().isClientSide()
                || !(victim.level() instanceof ServerLevel level)) {
            return;
        }
        TrackedHit tracked = RECENT_HITS.remove(victim);
        if (tracked != null && level.getGameTime() - tracked.tick > 4) {
            tracked = null;
        }
        if (victim instanceof MutantEntity mutant) {
            if (spawnMutantCorpse(mutant, level, event.getSource(), tracked)) {
                replaceVictim(victim);
            }
            return;
        }
        if (victim instanceof AutoGunOperator operator && isProjectYNpc(operator)) {
            if (spawnNpcCorpse(operator, level, event.getSource(), tracked)) {
                replaceVictim(victim);
            }
        }
    }

    /** Suppresses every vanilla/XP-adjacent drop of a replaced victim: loot is inside the corpse. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (REPLACED.remove(event.getEntity().getUUID())) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCorpseInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof CorpseEntity corpse)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        corpse.interact(player);
    }

    private static void replaceVictim(LivingEntity victim) {
        REPLACED.add(victim.getUUID());
        victim.discard();
        if (REPLACED.size() > 256) {
            REPLACED.clear();
        }
    }

    private static boolean isProjectYNpc(AutoGunOperator operator) {
        return operator.getTags().contains(TaczSimulationAdapter.TAG)
                || RaidSquadDirector.usesCorpseLoot(operator);
    }

    private static DeathImpact buildImpact(LivingEntity victim, DamageSource source, TrackedHit tracked,
                                           ServerLevel level) {
        boolean explosion = source.is(DamageTypeTags.IS_EXPLOSION);
        boolean fall = source.is(DamageTypeTags.IS_FALL);
        boolean hasAttacker = source.getEntity() != null || source.getDirectEntity() != null;
        boolean anomaly = !explosion && !fall && !hasAttacker && (tracked == null || !tracked.gunfire);

        Vector3f dir = new Vector3f();
        float height = 0.62F;
        float lateral = 0F;
        boolean headshot = false;
        float damage = 0F;

        if (tracked != null && tracked.weightSum > 0F) {
            dir.set(tracked.dirX, tracked.dirY, tracked.dirZ);
            height = tracked.heightSum / tracked.weightSum;
            lateral = tracked.lateralSum / tracked.weightSum;
            headshot = tracked.headshot && !explosion && !fall;
            damage = tracked.totalDamage;
        }
        if (dir.lengthSquared() < 1e-4F) {
            Vec3 fallback = directionFromSource(victim, source);
            dir.set((float) fallback.x, (float) fallback.y, (float) fallback.z);
        }
        if (dir.lengthSquared() < 1e-4F && anomaly) {
            float angle = level.random.nextFloat() * (float) (Math.PI * 2.0);
            dir.set((float) Math.sin(angle), 0F, (float) Math.cos(angle));
        }
        float force;
        if (fall) {
            force = 0.15F;
        } else if (anomaly) {
            // Anomalies (electro/fire/etc.) deliver a decisive jolt so bodies collapse immediately.
            force = Math.max(0.55F, DeathImpact.forceFromDamage(damage, false, false));
        } else {
            force = DeathImpact.forceFromDamage(damage > 0F ? damage : 8F, explosion, headshot);
        }
        return new DeathImpact(dir, height, lateral, force, headshot, explosion, anomaly);
    }

    private static boolean spawnMutantCorpse(MutantEntity mutant, ServerLevel level, DamageSource source,
                                             TrackedHit tracked) {
        MutantCorpseEntity corpse = CorpseContent.MUTANT_CORPSE.get().create(level);
        if (corpse == null) {
            return false;
        }
        DeathImpact impact = buildImpact(mutant, source, tracked, level);
        Vec3 movement = preservedMutantVelocity(mutant);
        float yaw = mutantVisualYaw(mutant);
        corpse.moveTo(mutant.getX(), mutant.getY(), mutant.getZ(), yaw, 0.0F);
        corpse.setup(MutantContent.kind(mutant.getType()).id(), yaw, movement, level.random.nextInt());
        corpse.setDeathImpact(impact);
        corpse.launch(movement);
        corpse.setCustomName(Component.translatable(mutant.getType().getDescriptionId()));
        ItemStack part = new ItemStack(MutantContent.part(mutant.getType()));
        boolean insideSvalka = com.raidpack.pda.ContractLoot.insideSvalka(level, mutant.blockPosition());
        if (insideSvalka) {
            com.raidpack.pda.ContractLoot.markFound(part);
        }
        corpse.addLoot(part);
        double bonusPartChance = com.raidpack.world.ActiveRaidState.current().extraMutantPartChance();
        if (bonusPartChance > 0.0D && level.random.nextDouble() < bonusPartChance) {
            ItemStack bonusPart = new ItemStack(MutantContent.part(mutant.getType()));
            if (insideSvalka) {
                com.raidpack.pda.ContractLoot.markFound(bonusPart);
            }
            corpse.addLoot(bonusPart);
        }
        if (level.addFreshEntity(corpse)) {
            mutant.markCorpseSpawned();
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    /** Matches MutantRenderer's motionYaw when the mutant is sprinting/leaping so frame 0 never snaps. */
    private static float mutantVisualYaw(MutantEntity mutant) {
        Vec3 vel = mutant.getDeltaMovement();
        if (vel.horizontalDistanceSqr() > 0.0025D) {
            return (float) Math.toDegrees(Math.atan2(vel.z, vel.x)) - 90.0F;
        }
        return mutant.yBodyRot;
    }

    /** Keeps a sprinting/leaping mutant's real momentum bounded to realistic limits. */
    private static Vec3 preservedMutantVelocity(MutantEntity mutant) {
        Vec3 vel = mutant.getDeltaMovement();
        double horiz = Math.hypot(vel.x, vel.z);
        double maxHoriz = CorpseBalance.IMPULSE_MAX;
        double sx = vel.x, sz = vel.z;
        if (horiz > maxHoriz && horiz > 1e-6D) {
            double s = maxHoriz / horiz;
            sx *= s;
            sz *= s;
        }
        double sy = Math.max(-0.75D, Math.min(0.28D, vel.y));
        return new Vec3(sx, sy, sz);
    }

    private static boolean spawnNpcCorpse(AutoGunOperator operator, ServerLevel level, DamageSource source,
                                          TrackedHit tracked) {
        DeathImpact impact = buildImpact(operator, source, tracked, level);
        Vector3f hitDir = impact.direction(new Vector3f());
        Vec3 direction = hitDir.lengthSquared() > 1e-4F
                ? new Vec3(hitDir.x, 0.0D, hitDir.z)
                : directionFromSource(operator, source);
        NpcDeathKind kind = npcDeathKind(operator, source, impact);
        NpcCorpseEntity corpse = createNpcCorpse(operator, level, operator.getDeltaMovement(),
                kind, direction, impact);
        if (corpse == null) return false;
        if (level.addFreshEntity(corpse)) {
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    /** Builds the same lootable body for a death that happened before the encounter. */
    public static NpcCorpseEntity createNpcCorpse(AutoGunOperator operator, ServerLevel level) {
        return createNpcCorpse(operator, level, Vec3.ZERO, NpcDeathKind.TORSO, Vec3.ZERO, DeathImpact.NONE);
    }

    private static NpcCorpseEntity createNpcCorpse(AutoGunOperator operator, ServerLevel level,
                                                  Vec3 movement, NpcDeathKind kind, Vec3 direction,
                                                  DeathImpact impact) {
        NpcCorpseEntity corpse = CorpseContent.NPC_CORPSE.get().create(level);
        if (corpse == null) return null;
        corpse.moveTo(operator.getX(), operator.getY(), operator.getZ(), operator.yBodyRot, 0.0F);
        corpse.setup(operator, movement, level.random.nextInt(), kind);
        corpse.setDeathDirection(direction);
        corpse.setDeathImpact(impact);
        corpse.launch(movement);
        corpse.setCustomName(factionTitle(operator));
        NpcSupplies.dropInto(operator, corpse, level);
        if (com.raidpack.pda.ContractLoot.insideSvalka(level, operator.blockPosition())) {
            for (int slot = 0; slot < corpse.getContainerSize(); slot++) {
                ItemStack stack = corpse.getItem(slot);
                if (stack.getItem() instanceof com.raidpack.content.TradeLootContent.LootItem) {
                    com.raidpack.pda.ContractLoot.markFound(stack);
                }
            }
        }
        return corpse;
    }

    private static Component factionTitle(AutoGunOperator operator) {
        if (operator.getPersistentData().getBoolean(com.raidpack.ai.boss.BossDirector.LEADER_KEY)
                && operator.getCustomName() != null) {
            return operator.getCustomName();
        }
        return Component.translatable(switch (FactionMembership.of(operator)) {
            case STALKER -> "g4.faction.stalker";
            case BANDIT -> "g4.faction.bandit";
            case MILITARY -> "g4.faction.military";
            case MERCENARY -> "g4.faction.mercenary";
            case ZOMBIFIED -> "g4.faction.zombified";
            case NONE -> "g4.faction.unknown";
        });
    }

    private static Vec3 directionFromSource(LivingEntity victim, DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()
                && direct.getDeltaMovement().horizontalDistanceSqr() > 1e-6D) {
            return direct.getDeltaMovement();
        }
        Vec3 origin = source.getSourcePosition();
        if (origin != null) {
            Vec3 direction = victim.position().subtract(origin);
            if (direction.horizontalDistanceSqr() > 1e-6D) return direction;
        }
        Entity attacker = source.getEntity();
        return attacker == null ? Vec3.ZERO : victim.position().subtract(attacker.position());
    }

    private static NpcDeathKind npcDeathKind(LivingEntity victim, DamageSource source, DeathImpact impact) {
        if (source.is(DamageTypeTags.IS_EXPLOSION) || impact.explosion) return NpcDeathKind.BLAST;
        if (source.is(DamageTypeTags.IS_FALL)) return NpcDeathKind.FALL;
        if (impact.headshot) return NpcDeathKind.HEADSHOT;
        if (!impact.anomaly && impact.force > 0.1F && impact.hitHeight < 0.38F) return NpcDeathKind.LIMB;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()) {
            float height = (float) (direct.getY() - victim.getY());
            float tall = victim.getBbHeight();
            if (height > tall * .78F) return NpcDeathKind.HEADSHOT;
            if (height < tall * .40F) return NpcDeathKind.LIMB;
        }
        return (source.getEntity() != null || (!impact.anomaly && impact.force > 0.1F))
                ? NpcDeathKind.TORSO : NpcDeathKind.GENERIC;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : value > max ? max : value;
    }

    /** Keeps the corpse population bounded; the oldest bodies give way first. */
    public static void enforceCap(ServerLevel level) {
        List<CorpseEntity> corpses = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CorpseEntity corpse && corpse.isAlive()) {
                corpses.add(corpse);
            }
        }
        if (corpses.size() <= CorpseBalance.MAX_CORPSES) {
            return;
        }
        corpses.sort(Comparator.comparing(CorpseEntity::hasReservedLoot).reversed()
                .thenComparingInt(corpse -> corpse.tickCount));
        for (int i = CorpseBalance.MAX_CORPSES; i < corpses.size(); i++) {
            corpses.get(i).discard();
        }
    }

    /** Discards every corpse in every loaded level; called when a raid ends. */
    public static void cleanupCorpses(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            List<CorpseEntity> corpses = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof CorpseEntity corpse) {
                    corpses.add(corpse);
                }
            }
            for (CorpseEntity corpse : corpses) {
                corpse.discard();
            }
        }
    }
}
