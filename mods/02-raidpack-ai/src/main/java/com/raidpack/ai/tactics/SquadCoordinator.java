package com.raidpack.ai.tactics;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.RankedNpcCombat;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.EntityKineticBullet;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side coordinator for NPC suppression (from bullet near-misses, impacts
 * and hits), squad fire-and-maneuver roles, cover reservations, muzzle-flash
 * tracking and per-shot dynamic accuracy context.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class SquadCoordinator {
    private static final int MAX_TRACKED_BULLETS = 160;
    private static final long GUNSHOT_VISIBILITY_TICKS = 50L;
    private static final double CONTACT_SHARE_RADIUS = 32.0;
    private static final double DYNAMIC_SQUAD_RADIUS = 36.0;

    public record FireContext(
            int lockedTicks,
            boolean surprised,
            boolean movingFire,
            boolean suppressing,
            double targetLateralSpeed,
            long updatedTick
    ) {}

    private static final class TrackedBullet {
        final WeakReference<EntityKineticBullet> ref;
        final ServerLevel level;
        final UUID shooterId;
        Vec3 lastPos;
        final Set<UUID> suppressed = new HashSet<>();

        TrackedBullet(EntityKineticBullet bullet, ServerLevel level, UUID shooterId) {
            this.ref = new WeakReference<>(bullet);
            this.level = level;
            this.shooterId = shooterId;
            this.lastPos = bullet.position();
        }
    }

    private static final Map<UUID, SuppressionModel> SUPPRESSION = new HashMap<>();
    private static final Map<String, SquadTactics> SQUADS = new HashMap<>();
    private static final Map<UUID, String> MEMBER_SQUAD = new HashMap<>();
    private static final Map<UUID, Long> RECENT_GUNSHOTS = new HashMap<>();
    private static final Map<UUID, FireContext> FIRE_CONTEXT = new HashMap<>();
    private static final Map<UUID, WeakReference<AutoGunOperator>> ACTIVE_FIGHTERS = new HashMap<>();
    private static final List<TrackedBullet> BULLETS = new ArrayList<>();
    private static long lastSquadTick = Long.MIN_VALUE;

    private SquadCoordinator() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SUPPRESSION.clear();
        SQUADS.clear();
        MEMBER_SQUAD.clear();
        RECENT_GUNSHOTS.clear();
        FIRE_CONTEXT.clear();
        ACTIVE_FIGHTERS.clear();
        BULLETS.clear();
        lastSquadTick = Long.MIN_VALUE;
    }

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.getShooter() == null
                || event.getShooter().level().isClientSide) return;
        RECENT_GUNSHOTS.put(event.getShooter().getUUID(), event.getShooter().level().getGameTime());
    }

    @SubscribeEvent
    public static void onBulletJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || event.loadedFromDisk()
                || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof EntityKineticBullet bullet)) return;
        Entity owner = bullet.getOwner();
        if (!(owner instanceof LivingEntity shooter) || !shooter.isAlive()) return;
        if (BULLETS.size() >= MAX_TRACKED_BULLETS) {
            BULLETS.remove(0);
        }
        BULLETS.add(new TrackedBullet(bullet, level, shooter.getUUID()));
    }

    @SubscribeEvent
    public static void onBulletImpact(AmmoHitBlockEvent event) {
        if (event.getLevel() == null || event.getLevel().isClientSide
                || !(event.getLevel() instanceof ServerLevel level)
                || event.getAmmo() == null || event.getHitResult() == null) return;
        if (!(event.getAmmo().getOwner() instanceof LivingEntity shooter) || !shooter.isAlive()) return;
        Vec3 hit = event.getHitResult().getLocation();
        double radius = SuppressionModel.IMPACT_RADIUS;
        AABB area = new AABB(hit, hit).inflate(radius);
        long now = level.getGameTime();
        for (AutoGunOperator npc : level.getEntitiesOfClass(AutoGunOperator.class, area,
                mob -> mob.isAlive() && mob != shooter && NpcFactions.attacks(mob, shooter))) {
            double dist = npc.position().add(0, npc.getBbHeight() * 0.55, 0).distanceTo(hit);
            if (dist <= radius) {
                suppressionOf(npc.getUUID()).addImpact(dist, rankOf(npc), isZombified(npc),
                        combatStyleOf(npc).suppressive(), now);
            }
        }
    }

    @SubscribeEvent
    public static void onNpcHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof AutoGunOperator npc) || npc.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) return;
        if (!NpcFactions.attacks(npc, attacker)) return;
        suppressionOf(npc.getUUID()).addDirectHit(rankOf(npc), isZombified(npc),
                combatStyleOf(npc).suppressive(), npc.level().getGameTime());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null
                || event.getServer().overworld() == null) return;
        tickBullets();
        tickSuppression();
        long now = event.getServer().overworld().getGameTime();
        if (now - lastSquadTick >= 2) {
            lastSquadTick = now;
            refreshSquads(now);
            RECENT_GUNSHOTS.entrySet().removeIf(e -> now - e.getValue() > GUNSHOT_VISIBILITY_TICKS * 2);
            FIRE_CONTEXT.entrySet().removeIf(e -> now - e.getValue().updatedTick() > 100);
        }
    }

    private static void tickBullets() {
        if (BULLETS.isEmpty()) return;
        Iterator<TrackedBullet> it = BULLETS.iterator();
        while (it.hasNext()) {
            TrackedBullet tracked = it.next();
            EntityKineticBullet bullet = tracked.ref.get();
            if (bullet == null || !bullet.isAlive() || bullet.isRemoved()) {
                it.remove();
                continue;
            }
            Vec3 nextPos = bullet.position();
            Vec3 prevPos = tracked.lastPos;
            tracked.lastPos = nextPos;
            Vec3 seg = nextPos.subtract(prevPos);
            double segLenSqr = seg.lengthSqr();
            if (segLenSqr < 0.04) continue;
            Entity owner = bullet.getOwner();
            if (!(owner instanceof LivingEntity shooter) || !shooter.isAlive()) continue;

            double r = SuppressionModel.NEAR_MISS_RADIUS;
            AABB box = new AABB(prevPos, nextPos).inflate(r);
            long now = tracked.level.getGameTime();
            for (AutoGunOperator npc : tracked.level.getEntitiesOfClass(AutoGunOperator.class, box,
                    mob -> mob.isAlive() && !mob.getUUID().equals(tracked.shooterId)
                            && !tracked.suppressed.contains(mob.getUUID())
                            && NpcFactions.attacks(mob, shooter))) {
                Vec3 center = npc.position().add(0, npc.getBbHeight() * 0.65, 0);
                double t = Math.max(0.0, Math.min(1.0, center.subtract(prevPos).dot(seg) / segLenSqr));
                double dist = prevPos.add(seg.scale(t)).distanceTo(center);
                if (dist <= r) {
                    tracked.suppressed.add(npc.getUUID());
                    suppressionOf(npc.getUUID()).addNearMiss(dist, rankOf(npc), isZombified(npc),
                            combatStyleOf(npc).suppressive(), now);
                }
            }
        }
    }

    private static void tickSuppression() {
        if (SUPPRESSION.isEmpty()) return;
        Iterator<Map.Entry<UUID, SuppressionModel>> it = SUPPRESSION.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, SuppressionModel> entry = it.next();
            WeakReference<AutoGunOperator> ref = ACTIVE_FIGHTERS.get(entry.getKey());
            AutoGunOperator npc = ref == null ? null : ref.get();
            SquadRank rank = npc != null && npc.isAlive() ? rankOf(npc) : SquadRank.SKILLED;
            boolean inCover = npc != null && npc.isAlive() && CoverMoveGoal.isInCover(npc);
            boolean zombified = npc != null && npc.isAlive() && isZombified(npc);
            entry.getValue().tick(rank, inCover, zombified);
            if (entry.getValue().level() <= 0.0001) {
                it.remove();
            }
        }
    }

    private static void refreshSquads(long now) {
        Map<String, List<AutoGunOperator>> groups = new HashMap<>();
        Iterator<Map.Entry<UUID, WeakReference<AutoGunOperator>>> it = ACTIVE_FIGHTERS.entrySet().iterator();
        while (it.hasNext()) {
            AutoGunOperator npc = it.next().getValue().get();
            if (npc == null || !npc.isAlive() || npc.getTarget() == null || !npc.getTarget().isAlive()
                    || isZombified(npc)) {
                it.remove();
                continue;
            }
            String key = squadKeyOf(npc);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(npc);
        }

        for (Map.Entry<String, List<AutoGunOperator>> entry : groups.entrySet()) {
            String key = entry.getKey();
            List<AutoGunOperator> members = entry.getValue();
            if (members.isEmpty()) continue;
            // Cluster dynamic faction-only groups by proximity so distant fights don't share one overwatch pool.
            if (key.startsWith("dyn:")) {
                List<List<AutoGunOperator>> clusters = clusterByDistance(members, DYNAMIC_SQUAD_RADIUS);
                for (int i = 0; i < clusters.size(); i++) {
                    String subKey = key + "#" + i;
                    updateSquadTactics(subKey, clusters.get(i), now);
                }
            } else {
                updateSquadTactics(key, members, now);
            }
        }
        SQUADS.entrySet().removeIf(e -> now - e.getValue().lastUpdateTick() > 200);
    }

    private static void updateSquadTactics(String key, List<AutoGunOperator> members, long now) {
        SquadTactics tactics = SQUADS.computeIfAbsent(key, ignored -> new SquadTactics());
        List<SquadTactics.MemberSnapshot> snapshots = new ArrayList<>(members.size());
        for (AutoGunOperator npc : members) {
            MEMBER_SQUAD.put(npc.getUUID(), key);
            LivingEntity target = npc.getTarget();
            boolean hasLos = target != null && CombatPerception.visible(npc, target);
            boolean reloading = npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING;
            boolean healing = CoverMoveGoal.isHealing(npc);
            boolean pinned = isPinned(npc);
            boolean canShoot = !reloading && !healing && !pinned;
            double hp = npc.getMaxHealth() <= 0 ? 1.0 : npc.getHealth() / npc.getMaxHealth();
            snapshots.add(new SquadTactics.MemberSnapshot(
                    npc.getUUID(), hasLos, canShoot, reloading, healing, pinned,
                    weaponClassOf(npc), hp, CoverMoveGoal.lastManeuverEndTick(npc),
                    combatStyleOf(npc).suppressive()));
        }
        tactics.assign(now, snapshots);
    }

    private static List<List<AutoGunOperator>> clusterByDistance(List<AutoGunOperator> members, double radius) {
        List<List<AutoGunOperator>> clusters = new ArrayList<>();
        double r2 = radius * radius;
        for (AutoGunOperator npc : members) {
            List<AutoGunOperator> targetCluster = null;
            for (List<AutoGunOperator> cluster : clusters) {
                for (AutoGunOperator existing : cluster) {
                    if (existing.level() == npc.level() && existing.distanceToSqr(npc) <= r2) {
                        targetCluster = cluster;
                        break;
                    }
                }
                if (targetCluster != null) break;
            }
            if (targetCluster == null) {
                targetCluster = new ArrayList<>();
                clusters.add(targetCluster);
            }
            targetCluster.add(npc);
        }
        return clusters;
    }

    private static String squadKeyOf(AutoGunOperator npc) {
        var identity = TaczSimulationAdapter.identity(npc);
        if (identity.isPresent()) {
            return "sim:" + identity.get().session() + ":" + identity.get().group();
        }
        String questSquad = npc.getPersistentData().getString("project_y_squad_id");
        if (!questSquad.isBlank()) {
            return "quest:" + questSquad;
        }
        Faction faction = FactionMembership.of(npc);
        UUID targetId = npc.getTarget() == null ? new UUID(0, 0) : npc.getTarget().getUUID();
        return "dyn:" + faction.id() + ":" + targetId;
    }

    /** Registers a fighter as actively participating in combat so the squad director includes them. */
    public static void registerActiveFighter(Mob mob) {
        if (mob instanceof AutoGunOperator npc && npc.isAlive() && !isZombified(npc)) {
            ACTIVE_FIGHTERS.put(npc.getUUID(), new WeakReference<>(npc));
        }
    }

    public static SquadTactics.Directive directive(Mob mob) {
        if (!(mob instanceof AutoGunOperator npc) || isZombified(npc)) return SquadTactics.Directive.SOLO;
        String key = MEMBER_SQUAD.get(npc.getUUID());
        SquadTactics tactics = key == null ? null : SQUADS.get(key);
        return tactics == null ? SquadTactics.Directive.SOLO : tactics.directive(npc.getUUID());
    }

    public static void completeManeuver(Mob mob) {
        if (mob == null) return;
        String key = MEMBER_SQUAD.get(mob.getUUID());
        SquadTactics tactics = key == null ? null : SQUADS.get(key);
        if (tactics != null) tactics.completeManeuver(mob.getUUID());
    }

    public static void reserveCover(Mob mob, double x, double z, long untilTick) {
        if (mob == null) return;
        String key = MEMBER_SQUAD.get(mob.getUUID());
        SquadTactics tactics = key == null ? null : SQUADS.get(key);
        if (tactics != null) tactics.reserveCover(mob.getUUID(), x, z, untilTick);
    }

    public static void releaseCover(Mob mob) {
        if (mob == null) return;
        String key = MEMBER_SQUAD.get(mob.getUUID());
        SquadTactics tactics = key == null ? null : SQUADS.get(key);
        if (tactics != null) tactics.releaseCover(mob.getUUID());
    }

    public static boolean isCoverReservedByOther(Mob mob, double x, double z, long now) {
        if (mob == null) return false;
        String key = MEMBER_SQUAD.get(mob.getUUID());
        SquadTactics tactics = key == null ? null : SQUADS.get(key);
        return tactics != null && tactics.isReservedByOther(mob.getUUID(), x, z, now);
    }

    /** Shares a confirmed sighting with nearby squadmates without leaking live hidden coordinates. */
    public static void shareContact(AutoGunOperator spotter, LivingEntity target, Vec3 spottedPoint) {
        if (spotter == null || target == null || !(spotter.level() instanceof ServerLevel level)) return;
        if (isZombified(spotter)) return;
        AABB area = spotter.getBoundingBox().inflate(CONTACT_SHARE_RADIUS, 12.0, CONTACT_SHARE_RADIUS);
        Faction spotterFaction = FactionMembership.of(spotter);
        for (AutoGunOperator ally : level.getEntitiesOfClass(AutoGunOperator.class, area,
                mob -> mob != spotter && mob.isAlive() && !isZombified(mob))) {
            boolean sameSquad = CombatAwareness.sameSquad(spotter, ally)
                    || (spotterFaction != Faction.NONE && spotterFaction == FactionMembership.of(ally));
            if (!sameSquad || !NpcFactions.attacks(ally, target)) continue;
            NpcCombatGoals.receiveSquadCallout(ally, target, spottedPoint);
            registerActiveFighter(ally);
        }
    }

    public static boolean firedRecently(LivingEntity entity, long now) {
        if (entity == null) return false;
        Long tick = RECENT_GUNSHOTS.get(entity.getUUID());
        return tick != null && now - tick <= GUNSHOT_VISIBILITY_TICKS;
    }

    public static double suppressionLevel(Mob mob) {
        if (mob == null) return 0.0;
        SuppressionModel model = SUPPRESSION.get(mob.getUUID());
        return model == null ? 0.0 : model.level();
    }

    public static boolean isUnderFire(Mob mob) {
        if (mob == null) return false;
        SuppressionModel model = SUPPRESSION.get(mob.getUUID());
        return model != null && model.underFire();
    }

    public static boolean isPinned(Mob mob) {
        if (mob == null) return false;
        SuppressionModel model = SUPPRESSION.get(mob.getUUID());
        return model != null && model.pinned();
    }

    public static int extraHideTicks(Mob mob) {
        if (!(mob instanceof AutoGunOperator npc)) return 0;
        SuppressionModel model = SUPPRESSION.get(npc.getUUID());
        return model == null ? 0 : model.extraHideTicks(rankOf(npc));
    }

    public static void setFireContext(AutoGunOperator npc, int lockedTicks, boolean surprised,
                                      boolean movingFire, boolean suppressing, double targetLateralSpeed, long now) {
        FIRE_CONTEXT.put(npc.getUUID(), new FireContext(
                lockedTicks, surprised, movingFire, suppressing, targetLateralSpeed, now));
    }

    public static double accuracyMultiplier(AutoGunOperator npc, SquadRank rank) {
        FireContext ctx = FIRE_CONTEXT.get(npc.getUUID());
        double suppression = suppressionLevel(npc);
        NpcCombatStyle style = combatStyleOf(npc);
        if (ctx == null) {
            return CombatAccuracy.deviationMultiplier(rank, 30, false, false, false, suppression, 0.0, style);
        }
        return CombatAccuracy.deviationMultiplier(rank, ctx.lockedTicks(), ctx.surprised(),
                ctx.movingFire(), ctx.suppressing(), suppression, ctx.targetLateralSpeed(), style);
    }

    public static NpcCombatStyle combatStyleOf(Mob mob) {
        if (mob == null) return NpcCombatStyle.STANDARD;
        return NpcCombatStyle.parse(mob.getPersistentData().getString(NpcCombatStyle.NBT_KEY));
    }

    public static WeaponClass weaponClassOf(Mob mob) {
        if (mob == null) return WeaponClass.ASSAULT;
        ItemStack stack = mob.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return WeaponClass.ASSAULT;
        ResourceLocation gunId = gun.getGunId(stack);
        String idStr = gunId == null ? "" : gunId.toString();
        String type = "";
        if (gunId != null) {
            try {
                type = TimelessAPI.getCommonGunIndex(gunId).map(index -> index.getType()).orElse("");
            } catch (LinkageError | RuntimeException ignored) {
                type = "";
            }
        }
        return WeaponClass.classify(type, idStr);
    }

    private static SuppressionModel suppressionOf(UUID id) {
        return SUPPRESSION.computeIfAbsent(id, ignored -> new SuppressionModel());
    }

    private static SquadRank rankOf(AutoGunOperator npc) {
        SquadRank rank = RankedNpcCombat.rankOf(npc);
        return rank == null ? SquadRank.SKILLED : rank;
    }

    private static boolean isZombified(Mob mob) {
        return FactionTraits.shambles(FactionMembership.of(mob));
    }
}
