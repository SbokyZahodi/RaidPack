package com.example.examplemod.ai.awareness;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.tacz.guns.api.event.common.GunFireEvent;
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
 * Combat awareness for TACZ raid NPCs: gunshots, screams of the wounded and
 * deaths propagate through the zone as "noise" that nearby NPCs react to.
 *
 * <p>TACZ NPCs already see enemies within their follow range and retaliate
 * when personally hurt, and {@code AlertAlliesGoal} copies targets only from
 * allies within 24 blocks. This module covers the missing gap: a fight that
 * starts far away or out of sight. NPC reactions:</p>
 * <ul>
 *   <li>within follow range with line of sight — immediately join the fight
 *       (standard TACZ combat takes over);</li>
 *   <li>otherwise — investigation: the NPC suspends roaming and walks short
 *       hops toward the last known noise position, looking around, then
 *       returns to its route. {@link TaczSimulationAdapter#move} yields
 *       steering to this module while an investigation is running.</li>
 * </ul>
 *
 * <p>Server-thread only, raid-scoped: bound by the raid lifecycle, inert
 * outside it. Noise sources: player and NPC gunshots ({@link GunFireEvent}),
 * any raid NPC being hurt and any raid NPC death with a known attacker.
 * NPCs never react to non-hostile threats and never react while already
 * in combat.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class CombatAwareness {
    /** Everything that hears the shot knows roughly where it came from. */
    public static final double GUNSHOT_RADIUS = 96.0;
    /** Wounded ally scream / suppressed nearby fight. */
    public static final double HURT_RADIUS = 64.0;
    /** A death is loud: nearby groups learn that this area is lost. */
    public static final double DEATH_RADIUS = 80.0;
    /** Noise ignores mostly-flat vertical offsets but not cliffs and floors. */
    public static final double VERTICAL_RADIUS = 24.0;
    /** Investigation lasts 10 seconds before the NPC returns to its route. */
    private static final long INVESTIGATE_TICKS = 200;
    /** Distance at which the NPC considers the noise point reached. */
    private static final double ARRIVED_SQR = 8 * 8;
    /** Investigation hop length, mirroring the roaming movement hop. */
    private static final double MOVE_HOP = 8.0;
    private static final int MAX_PENDING = 256;
    private static final Random RANDOM = new Random();

    private record Alert(UUID npcId, UUID threatId, Vec3 noise, long dueTick) {}
    private record Investigation(Vec3 noise, long untilTick, long nextHopTick) {}

    private static ServerLevel level;
    private static Predicate<BlockPos> restricted;
    private static final Map<UUID, Alert> pending = new LinkedHashMap<>();
    private static final Map<UUID, Investigation> investigating = new HashMap<>();
    /**
     * Blowout hold, driven by the zone blowout director: while the emission
     * runs, NPCs hunker down instead of chasing distant noise. Ongoing fights
     * keep their targets; only NEW investigations are suppressed.
     */
    private static volatile boolean blowoutHold;

    private CombatAwareness() {}

    /** Called by the blowout director; fails open to normal behaviour. */
    public static void setBlowoutHold(boolean active) {
        blowoutHold = active;
        if (active) {
            pending.clear();
        }
    }

    /** Activates awareness for the raid level; the predicate marks protected ground. */
    public static void bind(ServerLevel raidLevel, Predicate<BlockPos> restrictedGround) {
        level = raidLevel;
        restricted = restrictedGround;
        pending.clear();
        investigating.clear();
    }

    /** Releases the raid level; all pending alerts and investigations are dropped. */
    public static void unbind() {
        level = null;
        restricted = null;
        pending.clear();
        investigating.clear();
    }

    /** True while the NPC is investigating a noise instead of following its route. */
    public static boolean isInvestigating(Mob mob) {
        return mob != null && investigating.containsKey(mob.getUUID());
    }

    /** Active noise of a player or NPC gunshot; the shooter is the threat. */
    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.getShooter() == null
                || event.getShooter().level().isClientSide) {
            return;
        }
        broadcast(event.getShooter(), event.getShooter().position(), GUNSHOT_RADIUS, null);
    }

    /** A raid NPC crying out in pain reveals the direction of its attacker. */
    @SubscribeEvent
    public static void onNpcHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Mob victim) || victim.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) return;
        broadcast(attacker, victim.position(), HURT_RADIUS, victim);
    }

    /** A killed raid NPC passes its last known position to everyone nearby. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onNpcDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob victim) || victim.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) return;
        broadcast(attacker, victim.position(), DEATH_RADIUS, victim);
    }

    /**
     * Schedules reactions for every raid NPC within earshot of the noise.
     * Squadmates of the victim react fastest; other groups take a moment to
     * realize where the sound came from.
     */
    private static void broadcast(LivingEntity threat, Vec3 noise, double radius, Mob context) {
        if (blowoutHold) {
            return;
        }
        ServerLevel current = level;
        if (current == null || current != threat.level() || current.isClientSide || !threat.isAlive()) return;
        UUID threatId = threat.getUUID();
        UUID contextGroup = context != null ? groupOf(context) : null;
        for (AutoGunOperator npc : current.getEntitiesOfClass(AutoGunOperator.class, box(noise, radius),
                CombatAwareness::isRaidNpc)) {
            if (npc == threat || !npc.isAlive()) continue;
            if (npc.getTarget() != null) continue; // Already fighting; TACZ owns it.
            if (!npc.isOpposedTo(threat)) continue; // Friendly shots do not cause panic.
            UUID npcGroup = groupOf(npc);
            boolean squadmate = contextGroup != null && contextGroup.equals(npcGroup);
            long due = current.getGameTime() + (squadmate ? 5 + RANDOM.nextInt(10) : 15 + RANDOM.nextInt(30));
            pending.put(npc.getUUID(), new Alert(npc.getUUID(), threatId, noise, due));
        }
        // Simulation mutants share the protocol with their own perception: a
        // fight nearby draws packs to the noise, both to help packmates and to
        // scavenge other groups' battles.
        for (MutantEntity mutant : current.getEntitiesOfClass(MutantEntity.class, box(noise, radius),
                CombatAwareness::isSimulationMutant)) {
            if (mutant == threat || !mutant.isAlive()) continue;
            if (mutant.getTarget() != null) continue; // Already busy with its own fight.
            UUID mutantGroup = groupOf(mutant);
            boolean packmate = contextGroup != null && contextGroup.equals(mutantGroup);
            long due = current.getGameTime() + (packmate ? 5 + RANDOM.nextInt(10) : 15 + RANDOM.nextInt(30));
            pending.put(mutant.getUUID(), new Alert(mutant.getUUID(), threatId, noise, due));
        }
        while (pending.size() > MAX_PENDING) {
            Iterator<UUID> oldest = pending.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    /** Only raid-simulation mutants answer noise; hand-summoned beasts stay vanilla. */
    private static boolean isSimulationMutant(MutantEntity mutant) {
        return mutant.isAlive() && mutant.getTags().contains(TaczSimulationAdapter.TAG);
    }

    private static boolean isRaidNpc(AutoGunOperator npc) {
        return npc.isAlive() && (npc.getTags().contains(TaczSimulationAdapter.TAG)
                || npc.getTags().contains(RaidSquadDirector.ENTITY_TAG));
    }

    private static UUID groupOf(Mob npc) {
        return TaczSimulationAdapter.identity(npc).map(identity -> identity.group()).orElse(null);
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
        if (npc instanceof AutoGunOperator operator && !operator.isOpposedTo(threat)) return;
        // Mutants charge anything that made the noise: their target selector
        // is player-only, so setTarget is what lets packs defend themselves.
        double followRange = npc.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (npc.distanceTo(threat) <= followRange && npc.getSensing().hasLineOfSight(threat)) {
            npc.setTarget(threat); // Sees the threat up close: join the fight.
            return;
        }
        investigating.put(npc.getUUID(), new Investigation(alert.noise(),
                current.getGameTime() + INVESTIGATE_TICKS, current.getGameTime()));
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
                iterator.remove(); // Gave up, joined the fight, or was ambushed.
                continue;
            }
            if (mob.distanceToSqr(state.noise()) < ARRIVED_SQR) {
                iterator.remove(); // At the noise point: look around, then resume the route.
                mob.getNavigation().stop();
                mob.getLookControl().setLookAt(state.noise().x, state.noise().y + 1.5, state.noise().z);
                continue;
            }
            if (now < state.nextHopTick()) continue;
            entry.setValue(new Investigation(state.noise(), state.untilTick(), now + 20));
            hopToward(mob, state.noise());
        }
    }

    /** Short navigation hop toward the noise; the mob walks, it never teleports. */
    private static void hopToward(Mob mob, Vec3 noise) {
        Vec3 delta = new Vec3(noise.x - mob.getX(), 0, noise.z - mob.getZ());
        double length = delta.length();
        if (length < 1) return;
        if (length > MOVE_HOP) delta = delta.scale(MOVE_HOP / length);
        Vec3 hop = mob.position().add(delta);
        BlockPos column = BlockPos.containing(hop.x, mob.getY(), hop.z);
        if (restricted != null && restricted.test(column)) {
            mob.getNavigation().stop(); // The noise came from protected ground.
            return;
        }
        if (!level.hasChunk(column.getX() >> 4, column.getZ() >> 4)) return;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        mob.getNavigation().moveTo(hop.x, ground, hop.z, 1.0);
        mob.getLookControl().setLookAt(noise.x, noise.y + 1.5, noise.z);
    }
}
