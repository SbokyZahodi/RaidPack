package com.raidpack.ai.awareness;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.behavior.NpcBehaviorRules;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import com.raidpack.ai.events.FieldContactWaitGoal;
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
import net.minecraft.world.level.pathfinder.Path;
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
    private static final double INVEST_SPEED = 1.12;
    private static final double ZOMBIFIED_INVEST_SPEED = 0.78;
    private static final double PROGRESS_STEP_SQR = 0.4 * 0.4;
    private static final double CLOSER_MARGIN = 1.5;
    private static final int MAX_PENDING = 256;
    private static final Random RANDOM = new Random();

    private record Alert(UUID npcId, UUID threatId, Vec3 noise, long dueTick) {}

    private static final class Investigation {
        Vec3 noise;
        Vec3 destination;
        long untilTick;
        long nextPlanTick;
        long searchPauseUntil;
        int searchLeft;
        boolean searching;
        boolean searchMoving;
        Vec3 progressPos;
        long progressTick;
        double bestDistToNoise;
        long bestDistTick;
        int failedPlans;
        int detourSign;

        Investigation(Mob mob, Vec3 noise, long untilTick, long now, int searchLeft) {
            long seed = mob.getUUID().getLeastSignificantBits();
            this.noise = noise;
            this.destination = spreadTarget(noise, seed);
            this.untilTick = untilTick;
            this.nextPlanTick = now;
            this.searchLeft = searchLeft;
            this.progressPos = mob.position();
            this.progressTick = now;
            this.bestDistToNoise = Math.sqrt(mob.distanceToSqr(noise));
            this.bestDistTick = now;
            this.detourSign = (seed & 1L) == 0L ? 1 : -1;
        }
    }

    private static ServerLevel level;
    private static Predicate<BlockPos> restricted;
    private static boolean standaloneBound;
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
        standaloneBound = false;
        pending.clear();
        investigating.clear();
        alertUntil.clear();
    }

    /**
     * Binds awareness for standalone dungeon runs (e.g. {@code /raidpack granit test}) when
     * the surface raid simulation did not call {@link #bind}. Never overrides a live raid binding.
     */
    public static void bindStandalone(ServerLevel dungeonLevel) {
        if (dungeonLevel == null || (level != null && !standaloneBound)) {
            return;
        }
        level = dungeonLevel;
        restricted = null;
        standaloneBound = true;
        pending.clear();
        investigating.clear();
        alertUntil.clear();
    }

    /** Releases a standalone dungeon binding without disturbing an active surface raid binding. */
    public static void unbindStandalone() {
        if (standaloneBound) {
            unbind();
        }
    }

    public static void unbind() {
        level = null;
        restricted = null;
        standaloneBound = false;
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
        long now = current.getGameTime();
        for (AutoGunOperator npc : current.getEntitiesOfClass(AutoGunOperator.class, box(noise, radius), CombatAwareness::isRaidNpc)) {
            if (npc.getTarget() != null || npc.distanceToSqr(noise) > radius * radius) continue;
            if (!FactionTraits.hearsDistantNoise(FactionMembership.of(npc))) continue;
            pending.remove(npc.getUUID());
            long duration = AwarenessTiming.investigationTicks(Math.sqrt(npc.distanceToSqr(noise)));
            investigating.put(npc.getUUID(), new Investigation(npc, noise, now + duration, now, AwarenessTiming.SEARCH_HOPS));
        }
    }

    public static boolean isAlert(Mob mob) {
        if (mob == null || level == null) {
            return false;
        }
        Long until = alertUntil.get(mob.getUUID());
        return until != null && level.getGameTime() < until;
    }

    /** Raises elevated alertness (e.g., right after leaving combat) without shrinking an existing window. */
    public static void markAlert(Mob mob, long durationTicks) {
        if (mob == null || level == null || durationTicks <= 0L) return;
        alertUntil.merge(mob.getUUID(), level.getGameTime() + durationTicks, Math::max);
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
        if (blowoutHold && !com.raidpack.extraction.granit.GranitDungeonLayout.isInsideDungeon(
                noise.x, noise.y, noise.z)) {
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
        // Mutants own their memory, noise investigation and navigation, including egg/quest/underground
        // creatures. Bound the hearing radius and throttle per mutant to prevent burst raycast storms.
        double hearingScale = com.raidpack.world.ActiveRaidState.current().gunshotHearingScale();
        double mutantRadius = Math.min(radius, com.raidpack.ai.mutant.MutantCombatRules.NOISE_HEAR_RADIUS * hearingScale);
        if (mutantRadius > 0.0D) {
            double mutantRadiusSqr = mutantRadius * mutantRadius;
            for (MutantEntity mutant : current.getEntitiesOfClass(MutantEntity.class, box(noise, mutantRadius),
                    mob -> mob.isAlive() && !mob.isNoAi())) {
                if (mutant == threat || mutant.distanceToSqr(noise) > mutantRadiusSqr) continue;
                mutant.hearNoise(threat, noise);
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
            Faction faction = FactionMembership.of(npc);
            boolean shambles = !FactionTraits.hearsDistantNoise(faction);
            double distSqr = npc.distanceToSqr(noise);
            double dy = npc.getY() - noise.y;
            if (shambles) {
                // Zombified ignore distant surface gunfire, but react to close gunshots and
                // dying comrades in the same room/corridor (strictly on the same floor).
                if (!FactionTraits.hearsCloseNoise(faction, distSqr, dy)) continue;
            } else {
                if (!SquadAlertRules.receives(sameSquad(npc, context), distSqr, dy, radius)) continue;
            }
            if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(npc, threat)) continue;
            boolean squadmate = alliedVictim(npc, context);
            Vec3 reportPos = (squadmate && threat.distanceToSqr(npc) <= FactionTraits.ZOMBIFIED_CLOSE_HEAR_RADIUS * FactionTraits.ZOMBIFIED_CLOSE_HEAR_RADIUS)
                    ? threat.position() : noise;
            // A wounded ally identifies the attacker even when this listener cannot
            // see them. Existing targets are reassessed rather than blanket-skipped.
            if (npc instanceof AutoGunOperator operator) {
                if (shambles) {
                    markAlert(operator, AwarenessTiming.ALERT_TICKS);
                    NpcCombatGoals.receiveSquadCallout(operator, threat, reportPos);
                } else {
                    NpcCombatGoals.noticeThreat(operator, threat, context == npc ? ThreatSelectionRules.Signal.DIRECT_HIT
                            : squadmate ? ThreatSelectionRules.Signal.ALLY_HIT : ThreatSelectionRules.Signal.GUNSHOT, noise);
                }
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
                double movedSqr = running.noise.distanceToSqr(reportPos);
                running.untilTick = Math.max(running.untilTick, now + AwarenessTiming.investigationTicks(
                        Math.sqrt(npc.distanceToSqr(reportPos))));
                running.noise = reportPos;
                if (movedSqr > 36.0) {
                    running.destination = spreadTarget(reportPos, npc.getUUID().getLeastSignificantBits());
                    running.searching = false;
                    running.searchMoving = false;
                    running.searchPauseUntil = 0L;
                    running.failedPlans = 0;
                    running.bestDistToNoise = Math.sqrt(npc.distanceToSqr(reportPos));
                    running.bestDistTick = now;
                    running.nextPlanTick = now;
                }
                continue;
            }
            Alert existing = pending.get(npc.getUUID());
            if (existing != null) {
                // Keep the first response deadline during a burst. Refresh the
                // source position as the shooter moves.
                pending.put(npc.getUUID(), new Alert(npc.getUUID(), threatId, reportPos, existing.dueTick()));
                continue;
            }
            flinch(npc, reportPos);
            int delay = AwarenessTiming.movementDelayTicks(Math.sqrt(npc.distanceToSqr(reportPos)),
                    squadmate, RANDOM.nextInt(64));
            pending.put(npc.getUUID(), new Alert(npc.getUUID(), threatId, reportPos, now + delay));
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
        if (threat == null || npc.getTarget() != null || FieldContactWaitGoal.busy(npc)) return;
        LivingEntity hurter = npc.getLastHurtByMob();
        if (hurter != null && hurter.isAlive()
                && npc.tickCount - npc.getLastHurtByMobTimestamp() < NpcBehaviorRules.HURT_CAUTION_TICKS) return;
        if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(npc, threat)) return;
        double followRange = npc.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (npc.distanceTo(threat) <= followRange && npc.getSensing().hasLineOfSight(threat)) {
            if (npc instanceof AutoGunOperator operator)
                NpcCombatGoals.noticeThreat(operator, threat, ThreatSelectionRules.Signal.GUNSHOT);
            return;
        }
        long now = current.getGameTime();
        investigating.put(npc.getUUID(), new Investigation(npc, alert.noise(),
                now + AwarenessTiming.investigationTicks(Math.sqrt(npc.distanceToSqr(alert.noise()))),
                now, AwarenessTiming.SEARCH_HOPS));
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
            LivingEntity hurter = mob.getLastHurtByMob();
            boolean recentLivingHurt = hurter != null && hurter.isAlive()
                    && mob.tickCount - mob.getLastHurtByMobTimestamp() < NpcBehaviorRules.HURT_CAUTION_TICKS;
            if (blowoutHold || now >= state.untilTick || mob.getTarget() != null
                    || FieldContactWaitGoal.busy(mob) || recentLivingHurt) {
                if (mob.getTarget() == null) {
                    alertUntil.put(mob.getUUID(), now + AwarenessTiming.ALERT_TICKS);
                }
                iterator.remove();
                continue;
            }

            // Refresh gaze every tick: follow the active route while walking, scan the noise on approach/search.
            double distToNoiseSqr = mob.distanceToSqr(state.noise);
            if (state.searching || distToNoiseSqr <= 10.0 * 10.0) {
                mob.getLookControl().setLookAt(state.noise.x, state.noise.y + 1.5, state.noise.z, 22, 20);
            } else {
                TaczSimulationAdapter.lookAlongPath(mob, state.noise.x, state.noise.y + 1.5, state.noise.z, 20, 20);
            }

            if (state.progressPos == null || mob.position().distanceToSqr(state.progressPos) >= PROGRESS_STEP_SQR) {
                state.progressPos = mob.position();
                state.progressTick = now;
            }
            double distToNoise = Math.sqrt(distToNoiseSqr);
            if (distToNoise + CLOSER_MARGIN <= state.bestDistToNoise) {
                state.bestDistToNoise = distToNoise;
                state.bestDistTick = now;
            }
            boolean stalled = now - state.progressTick >= 28L;

            if (!state.searching && distToNoiseSqr < ARRIVED_SQR) {
                state.searching = true;
                state.searchMoving = false;
                state.searchPauseUntil = now + 14L;
                state.nextPlanTick = now + 14L;
                state.failedPlans = 0;
                mob.getNavigation().stop();
                continue;
            }

            if (state.searching) {
                if (state.searchMoving) {
                    Path path = mob.getNavigation().getPath();
                    boolean walking = !mob.getNavigation().isDone() && path != null;
                    boolean reachedSpot = state.destination != null
                            && mob.position().distanceToSqr(state.destination) < 2.25;
                    if (walking && !reachedSpot && !stalled && now < state.nextPlanTick) continue;
                    mob.getNavigation().stop();
                    state.searchMoving = false;
                    state.searchPauseUntil = now + 18L;
                    state.nextPlanTick = now + 18L;
                    continue;
                }
                if (now < state.searchPauseUntil) continue;
                if (state.searchLeft <= 0) {
                    finishInvestigation(mob, state.noise, now, iterator);
                    continue;
                }
                boolean planned = false;
                while (state.searchLeft > 0 && !planned) {
                    double[] around = AwarenessTiming.searchHop(state.noise.x, state.noise.z,
                            AwarenessTiming.SEARCH_HOPS - state.searchLeft, AwarenessTiming.SEARCH_RADIUS);
                    state.searchLeft--;
                    Vec3 spot = new Vec3(around[0], state.noise.y, around[1]);
                    if (planInvestigationPath(mob, spot, state, false)) {
                        state.destination = spot;
                        state.searchMoving = true;
                        state.untilTick = Math.max(state.untilTick, now + 90L);
                        state.nextPlanTick = now + 80L;
                        state.progressPos = mob.position();
                        state.progressTick = now;
                        planned = true;
                    }
                }
                if (!planned) {
                    finishInvestigation(mob, state.noise, now, iterator);
                }
                continue;
            }

            // Approach phase: keep valid paths uninterrupted and chain the next leg before reaching endNode.
            Path path = mob.getNavigation().getPath();
            boolean hasPath = !mob.getNavigation().isDone() && path != null && path.getEndNode() != null;
            boolean farFromDest = mob.position().distanceToSqr(state.destination) > 36.0;
            int chainNodes = path != null && path.getNodeCount() >= 8 ? 5 : 2;
            boolean needChain = !hasPath
                    || (farFromDest && path.getNodeCount() - path.getNextNodeIndex() <= chainNodes);

            if (!needChain && !stalled) continue;
            if (now < state.nextPlanTick && !stalled) continue;

            if (stalled) {
                state.detourSign = -state.detourSign;
            }
            boolean planned = planInvestigationPath(mob, state.destination, state, stalled);
            if (planned) {
                state.failedPlans = 0;
                state.nextPlanTick = now + 10L;
                if (stalled) {
                    state.progressPos = mob.position();
                    state.progressTick = now;
                }
            } else {
                state.failedPlans++;
                state.nextPlanTick = now + 15L;
            }

            if (AwarenessTiming.shouldAbandonInvestigation(now - state.bestDistTick, state.failedPlans)) {
                finishInvestigation(mob, state.noise, now, iterator);
            }
        }
    }

    private static void finishInvestigation(Mob mob, Vec3 noise, long now,
                                            Iterator<Map.Entry<UUID, Investigation>> iterator) {
        mob.getNavigation().stop();
        mob.getLookControl().setLookAt(noise.x, noise.y + 1.5, noise.z, 22, 20);
        alertUntil.put(mob.getUUID(), now + AwarenessTiming.ALERT_TICKS);
        iterator.remove();
    }

    private static Vec3 spreadTarget(Vec3 noise, long seed) {
        double[] xz = AwarenessTiming.personalTarget(noise.x, noise.z, seed, AwarenessTiming.PERSONAL_SPREAD);
        return new Vec3(xz[0], noise.y, xz[1]);
    }

    private static void tickFlinch() {
        long now = level.getGameTime();
        alertUntil.entrySet().removeIf(entry -> now >= entry.getValue());
    }

    private static boolean planInvestigationPath(Mob mob, Vec3 target, Investigation state, boolean stalled) {
        Vec3 delta = target.subtract(mob.position());
        double dist = delta.length();
        if (dist < 1.0) return false;
        Vec3 dir = delta.scale(1.0 / dist);
        Vec3 tangent = new Vec3(-delta.z, 0, delta.x).normalize();
        boolean startedInZone = com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(level, mob.blockPosition(), 0);
        int s = state.detourSign;
        double[] sides = stalled
                ? new double[]{5.0 * s, -5.0 * s, 9.0 * s, -9.0 * s, 0.0}
                : new double[]{0.0, 4.0 * s, -4.0 * s};
        double primaryStep = Math.min(AwarenessTiming.INVESTIGATION_LEG, dist);
        if (tryInvestigationLeg(mob, dir, tangent, primaryStep, sides, startedInZone)) return true;
        if (dist > 10.0) {
            return tryInvestigationLeg(mob, dir, tangent, 9.0, new double[]{0.0, 4.0 * s, -4.0 * s}, startedInZone);
        }
        return false;
    }

    private static boolean tryInvestigationLeg(Mob mob, Vec3 dir, Vec3 tangent, double stepDist,
                                               double[] sides, boolean startedInZone) {
        Vec3 waypoint = mob.position().add(dir.scale(stepDist));
        for (double side : sides) {
            Vec3 candidate = waypoint.add(tangent.scale(side));
            BlockPos column = BlockPos.containing(candidate);
            if (!level.hasChunk(column.getX() >> 4, column.getZ() >> 4)) continue;
            if (!level.getWorldBorder().isWithinBounds(column)) continue;
            if (restricted != null && restricted.test(column)) continue;
            if (!startedInZone && com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(level, column, 0)) continue;
            var ground = TaczSimulationAdapter.findWalkableGround(level, mob, candidate.x, candidate.y, candidate.z);
            if (ground == null) continue;
            BlockPos feet = BlockPos.containing(ground.x(), ground.y(), ground.z());
            if (!level.getWorldBorder().isWithinBounds(feet)) continue;
            if (restricted != null && restricted.test(feet)) continue;
            if (!startedInZone && com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(level, feet, 0)) continue;
            Path path = mob.getNavigation().createPath(feet, 0);
            if (path == null || path.isDone() || path.getEndNode() == null
                    || mob.position().distanceToSqr(path.getEndNode().asVec3()) < 1.0) continue;
            boolean allowed = true;
            for (int i = 0; i < path.getNodeCount(); i++) {
                BlockPos step = path.getNode(i).asBlockPos();
                if (!level.getWorldBorder().isWithinBounds(step)
                        || (restricted != null && restricted.test(step))
                        || (!startedInZone && com.raidpack.anomalies.AnomalyManager.insideAnomalyZone(level, step, 0))) {
                    allowed = false;
                    break;
                }
            }
            double moveSpeed = FactionTraits.shambles(FactionMembership.of(mob))
                    ? ZOMBIFIED_INVEST_SPEED : INVEST_SPEED;
            if (allowed && mob.getNavigation().moveTo(path, moveSpeed)) return true;
        }
        return false;
    }
}
