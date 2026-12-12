package com.raidpack.ai.awareness;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.ai.mutant.MutantEntity;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Combat awareness for TACZ raid NPCs: gunshots, nearby impacts, screams of
 * the wounded and deaths propagate through the zone as noise.
 *
 * <p>Close shots flinch immediately (look + stop).</p>
 * Movement toward the sound waits a distance-scaled beat, then investigates
 * with sidestep hops and a short search circle before returning to the route
 * still alert.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class CombatAwareness {
    public static final double GUNSHOT_RADIUS = 160.0;
    public static final double HURT_RADIUS = 64.0;
    public static final double DEATH_RADIUS = 80.0;
    public static final double VERTICAL_RADIUS = SquadAlertRules.NOISE_VERTICAL_RADIUS;
    private static final double ARRIVED_SQR = 8 * 8;
    private static final int MAX_PENDING = 256;
    private static final Random RANDOM = new Random();

    private record Alert(UUID npcId, UUID threatId, Vec3 noise, long dueTick) {}
    private record Investigation(Vec3 noise, long untilTick, long nextHopTick, int searchLeft) {}

    private static ServerLevel level;
    private static Predicate<BlockPos> restricted;
    private static final Map<UUID, Alert> pending = new LinkedHashMap<>();
    private static final Map<UUID, Investigation> investigating = new HashMap<>();
    private static final Map<UUID, Long> alertUntil = new HashMap<>();
    private static volatile boolean blowoutHold;

    private CombatAwareness() {}

    public static void setBlowoutHold(boolean active) {
        blowoutHold = active;
        if (active) {
            pending.clear();
        }
    }

    public static boolean holding() {
        return blowoutHold;
    }

    public static void bind(ServerLevel raidLevel, Predicate<BlockPos> restrictedGround) {
        level = raidLevel;
        restricted = restrictedGround;
        pending.clear();
        investigating.clear();
        alertUntil.clear();
    }

    public static void unbind() {
        level = null;
        restricted = null;
        pending.clear();
        investigating.clear();
        alertUntil.clear();
    }

    public static boolean isInvestigating(Mob mob) {
        return mob != null && (investigating.containsKey(mob.getUUID()) || pending.containsKey(mob.getUUID()));
    }

    /** Loud neutral events attract idle listeners without falsely identifying the player as a threat. */
    public static void investigateNoise(ServerLevel current, Vec3 noise, double radius) {
        if (current != level || blowoutHold) return;
        for (AutoGunOperator npc : current.getEntitiesOfClass(AutoGunOperator.class, box(noise, radius), CombatAwareness::isRaidNpc)) {
            if (npc.getTarget() != null || npc.distanceToSqr(noise) > radius * radius) continue;
            if (!FactionTraits.hearsDistantNoise(FactionMembership.of(npc))) continue;
            pending.remove(npc.getUUID());
            investigating.put(npc.getUUID(), new Investigation(noise, current.getGameTime() + 1200,
                    current.getGameTime(), AwarenessTiming.SEARCH_HOPS));
        }
    }

    public static boolean isAlert(Mob mob) {
        if (mob == null || level == null) {
            return false;
        }
        Long until = alertUntil.get(mob.getUUID());
        return until != null && level.getGameTime() < until;
    }

    public static boolean isRestricted(BlockPos position) {
        if (position == null) return false;
        if (restricted != null && restricted.test(position)) return true;
        return level != null && com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(level, position, 0);
    }

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.getShooter() == null
                || event.getShooter().level().isClientSide) {
            return;
        }
        double scale = com.raidpack.world.ActiveRaidState.current().gunshotHearingScale();
        broadcast(event.getShooter(), event.getShooter().position(), GUNSHOT_RADIUS * scale, null);
    }

    @SubscribeEvent
    public static void onAmmoHitBlock(AmmoHitBlockEvent event) {
        if (event.getLevel() == null || event.getLevel().isClientSide || event.getAmmo() == null
                || event.getHitResult() == null) {
            return;
        }
        Entity owner = event.getAmmo().getOwner();
        if (!(owner instanceof LivingEntity shooter) || !shooter.isAlive()) {
            return;
        }
        broadcast(shooter, event.getHitResult().getLocation(), AwarenessTiming.IMPACT_RADIUS, null);
    }

    @SubscribeEvent
    public static void onNpcHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Mob victim) || victim.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) return;
        if (victim instanceof AutoGunOperator operator && isRaidNpc(operator))
            NpcCombatGoals.noticeThreat(operator, attacker, ThreatSelectionRules.Signal.DIRECT_HIT);
        double scale = com.raidpack.world.ActiveRaidState.current().gunshotHearingScale();
        broadcast(attacker, victim.position(), HURT_RADIUS * scale, victim);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onNpcDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob victim) || victim.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) return;
        double scale = com.raidpack.world.ActiveRaidState.current().gunshotHearingScale();
        broadcast(attacker, victim.position(), DEATH_RADIUS * scale, victim);
    }

    private static void broadcast(LivingEntity threat, Vec3 noise, double radius, Mob context) {
        if (blowoutHold) {
            return;
        }
        if (!(threat.level() instanceof ServerLevel current) || !threat.isAlive()) return;
        UUID threatId = threat.getUUID();
        if (current == level) {
            // Use actual membership for long-range reports, not the entire faction.
            // Only loaded entities participate; this never loads distant squad chunks.
            AABB listeners = context == null ? box(noise, radius)
                    : box(noise, Math.max(radius, SquadAlertRules.SQUAD_RADIUS)).inflate(0,
                            SquadAlertRules.SQUAD_VERTICAL_RADIUS - VERTICAL_RADIUS, 0);
            hear(current.getEntitiesOfClass(AutoGunOperator.class, listeners, CombatAwareness::isRaidNpc),
                    threat, threatId, noise, radius, context, current.getGameTime());
        }
        // Mutants own their memory and navigation, including egg/quest creatures.
        // Never enqueue them in the NPC flinch/search controller as a second mover.
        boolean threatInZone = com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(
                current, threat.getBlockX(), threat.getBlockZ(), 0);
        if (com.raidpack.ai.mutant.MutantCombatRules.allowSightTarget(threatInZone)) {
            for (MutantEntity mutant : current.getEntitiesOfClass(MutantEntity.class, box(noise, radius),
                    mob -> mob.isAlive() && !mob.isNoAi())) {
                if (mutant == threat || mutant.distanceToSqr(noise) > radius * radius) continue;
                if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(mutant, threat)) continue;
                mutant.noticeThreat(threat, ThreatSelectionRules.Signal.GUNSHOT);
            }
        }
        while (pending.size() > MAX_PENDING) {
            Iterator<UUID> oldest = pending.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private static void hear(Iterable<? extends Mob> listeners, LivingEntity threat, UUID threatId,
                             Vec3 noise, double radius, Mob context, long now) {
        for (Mob npc : listeners) {
            if (npc == threat || !npc.isAlive()) continue;
            // The infected ignore distant reports: only a threat they can see matters.
            if (!FactionTraits.hearsDistantNoise(FactionMembership.of(npc))) continue;
            if (!SquadAlertRules.receives(sameSquad(npc, context), npc.distanceToSqr(noise),
                    npc.getY() - noise.y, radius)) continue;
            if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(npc, threat)) continue;
            boolean squadmate = alliedVictim(npc, context);
            // A wounded ally identifies the attacker even when this listener cannot
            // see them. Existing targets are reassessed rather than blanket-skipped.
            if (npc instanceof AutoGunOperator operator) {
                NpcCombatGoals.noticeThreat(operator, threat, context == npc ? ThreatSelectionRules.Signal.DIRECT_HIT
                        : squadmate ? ThreatSelectionRules.Signal.ALLY_HIT : ThreatSelectionRules.Signal.GUNSHOT, noise);
            }
            if (npc.getTarget() != null && npc.getTarget().isAlive()) {
                pending.remove(npc.getUUID());
                investigating.remove(npc.getUUID());
                continue;
            }
            Investigation running = investigating.get(npc.getUUID());
            if (running != null) {
                // Automatic fire must keep the search alive without cancelling
                // its current path on every round.
                investigating.put(npc.getUUID(), new Investigation(noise,
                        Math.max(running.untilTick(), now + AwarenessTiming.investigationTicks(
                                Math.sqrt(npc.distanceToSqr(noise)))), now, running.searchLeft()));
                continue;
            }
            Alert existing = pending.get(npc.getUUID());
            if (existing != null) {
                // Keep the first response deadline during a burst. Refresh the
                // source position as the shooter moves.
                pending.put(npc.getUUID(), new Alert(npc.getUUID(), threatId, noise, existing.dueTick()));
                continue;
            }
            flinch(npc, noise);
            int delay = AwarenessTiming.movementDelayTicks(Math.sqrt(npc.distanceToSqr(noise)),
                    squadmate, RANDOM.nextInt(64));
            pending.put(npc.getUUID(), new Alert(npc.getUUID(), threatId, noise, now + delay));
        }
    }

    private static void flinch(Mob npc, Vec3 noise) {
        npc.getLookControl().setLookAt(noise.x, noise.y + 1.5, noise.z);
        if (npc.distanceToSqr(noise) <= 32 * 32) {
            npc.getNavigation().stop();
        }
    }

    private static boolean isRaidNpc(AutoGunOperator npc) {
        return npc.isAlive() && (npc.getTags().contains(TaczSimulationAdapter.TAG)
                || RaidSquadDirector.usesCorpseLoot(npc));
    }

    /**
     * Marks every living member of the victim's squad with the killer's UUID,
     * so survivors treat that player as a legitimate target until the mark
     * expires. Loaded entities only: this never loads distant squad chunks.
     */
    public static void markSquadKiller(ServerLevel current, Mob victim, LivingEntity killer) {
        if (current == null || victim == null || killer == null || !killer.isAlive()) return;
        double radius = Math.max(SquadAlertRules.SQUAD_RADIUS, 64.0);
        var area = box(victim.position(), radius).inflate(0,
                SquadAlertRules.SQUAD_VERTICAL_RADIUS - VERTICAL_RADIUS, 0);
        for (AutoGunOperator npc : current.getEntitiesOfClass(AutoGunOperator.class,
                area, CombatAwareness::isMarkableSquadNpc)) {
            if (npc == victim || !npc.isAlive()) continue;
            boolean squadmate = sameSquad(npc, victim);
            boolean closeAlly = npc.distanceToSqr(victim) <= 64 * 64
                    && FactionMembership.of(npc) == FactionMembership.of(victim)
                    && FactionMembership.of(npc) != Faction.NONE;
            if (!squadmate && !closeAlly) continue;
            StalkerKillRules.markKiller(npc.getPersistentData(), killer.getUUID(), current.getGameTime());
            Vec3 reportPos = killer.distanceToSqr(victim) <= 48 * 48
                    ? killer.position() : victim.position();
            NpcCombatGoals.noticeThreat(npc, killer, ThreatSelectionRules.Signal.ALLY_HIT, reportPos);
        }
    }

    private static boolean isMarkableSquadNpc(AutoGunOperator npc) {
        return npc.isAlive() && (npc.getTags().contains(TaczSimulationAdapter.TAG)
                || RaidSquadDirector.usesCorpseLoot(npc)
                || npc.getPersistentData().contains(FactionMembership.KEY));
    }

    public static boolean sameSquad(Mob npc, Mob victim) {
        if (victim == null) return false;
        var first = TaczSimulationAdapter.identity(npc);
        var second = TaczSimulationAdapter.identity(victim);
        if (first.isPresent() && second.isPresent()) {
            return first.get().session().equals(second.get().session())
                    && first.get().group().equals(second.get().group());
        }
        return RaidSquadDirector.sameSquad(npc, victim);
    }

    private static boolean alliedVictim(Mob npc, Mob victim) {
        if (victim == null) return false;
        if (sameSquad(npc, victim)) return true;
        Faction faction = FactionMembership.of(npc);
        return victim instanceof AutoGunOperator && faction != Faction.NONE && faction == FactionMembership.of(victim);
    }

    private static LivingEntity threatOf(ServerLevel current, UUID threatId) {
        Entity entity = current.getEntity(threatId);
        if (entity instanceof LivingEntity living && living.isAlive()) return living;
        if (current.getServer() != null) {
            ServerPlayer player = current.getServer().getPlayerList().getPlayer(threatId);
            if (player != null && player.isAlive() && player.serverLevel() == current) return player;
        }
        return null;
    }

    private static AABB box(Vec3 center, double radius) {
        return new AABB(center.x - radius, center.y - VERTICAL_RADIUS, center.z - radius,
                center.x + radius, center.y + VERTICAL_RADIUS, center.z + radius);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || level == null) return;
        processAlerts();
        tickInvestigations();
        tickFlinch();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        unbind();
    }

    private static void processAlerts() {
        if (pending.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, Alert>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            Alert alert = iterator.next().getValue();
            if (alert.dueTick() > now) continue;
            iterator.remove();
            apply(level, alert);
        }
    }

    private static void apply(ServerLevel current, Alert alert) {
        if (!(current.getEntity(alert.npcId()) instanceof Mob npc) || !npc.isAlive()) return;
        LivingEntity threat = threatOf(current, alert.threatId());
        if (threat == null || npc.getTarget() != null) return;
        if (npc.getLastHurtByMob() != null && npc.tickCount - npc.getLastHurtByMobTimestamp() < 200) return;
        if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(npc, threat)) return;
        double followRange = npc.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (npc.distanceTo(threat) <= followRange && npc.getSensing().hasLineOfSight(threat)) {
            if (npc instanceof AutoGunOperator operator)
                NpcCombatGoals.noticeThreat(operator, threat, ThreatSelectionRules.Signal.GUNSHOT);
            return;
        }
        investigating.put(npc.getUUID(), new Investigation(alert.noise(),
                current.getGameTime() + AwarenessTiming.investigationTicks(
                        Math.sqrt(npc.distanceToSqr(alert.noise()))), current.getGameTime(),
                AwarenessTiming.SEARCH_HOPS));
    }

    private static void tickInvestigations() {
        if (investigating.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, Investigation>> iterator = investigating.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Investigation> entry = iterator.next();
            if (!(level.getEntity(entry.getKey()) instanceof Mob mob) || !mob.isAlive()) {
                iterator.remove();
                continue;
            }
            Investigation state = entry.getValue();
            if (now >= state.untilTick() || mob.getTarget() != null
                    || (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200)) {
                if (mob.getTarget() == null) {
                    alertUntil.put(mob.getUUID(), now + AwarenessTiming.ALERT_TICKS);
                }
                iterator.remove();
                continue;
            }
            if (now < state.nextHopTick()) continue;
            if (mob.distanceToSqr(state.noise()) < ARRIVED_SQR) {
                if (state.searchLeft() <= 0) {
                    mob.getNavigation().stop();
                    mob.getLookControl().setLookAt(state.noise().x, state.noise().y + 1.5, state.noise().z);
                    alertUntil.put(mob.getUUID(), now + AwarenessTiming.ALERT_TICKS);
                    iterator.remove();
                    continue;
                }
                double[] around = AwarenessTiming.searchHop(state.noise().x, state.noise().z,
                        AwarenessTiming.SEARCH_HOPS - state.searchLeft(), AwarenessTiming.SEARCH_RADIUS);
                hopToward(mob, new Vec3(around[0], state.noise().y, around[1]), 0);
                entry.setValue(new Investigation(state.noise(),
                        Math.max(state.untilTick(), now + 80), now + 25, state.searchLeft() - 1));
                continue;
            }
            double side = RANDOM.nextDouble() * 6.0 - 3.0;
            hopToward(mob, state.noise(), side);
            entry.setValue(new Investigation(state.noise(), state.untilTick(), now + 20, state.searchLeft()));
        }
    }

    private static void tickFlinch() {
        long now = level.getGameTime();
        alertUntil.entrySet().removeIf(entry -> now >= entry.getValue());
    }

    private static void hopToward(Mob mob, Vec3 dest, double side) {
        double[] xz = AwarenessTiming.hop(mob.getX(), mob.getZ(), dest.x, dest.z,
                AwarenessTiming.MOVE_HOP, side);
        BlockPos column = BlockPos.containing(xz[0], mob.getY(), xz[1]);
        if (restricted != null && restricted.test(column)) {
            mob.getNavigation().stop();
            return;
        }
        if (!level.hasChunk(column.getX() >> 4, column.getZ() >> 4)) return;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        mob.getNavigation().moveTo(xz[0], ground, xz[1], 1.15);
        mob.getLookControl().setLookAt(dest.x, dest.y + 1.5, dest.z);
    }
}
