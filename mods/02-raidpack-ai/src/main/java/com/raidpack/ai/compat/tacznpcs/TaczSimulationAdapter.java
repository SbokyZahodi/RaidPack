package com.raidpack.ai.compat.tacznpcs;

import com.raidpack.ai.SquadRank;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.NpcScavengeGoal;
import com.raidpack.ai.corpse.*;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OfflineGunfirePacket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.raidpack.compat.tacz.GunfireAcoustics;
import com.raidpack.simulation.api.GunfireCadence;
import com.raidpack.ai.awareness.AwarenessTiming;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.behavior.NpcBrain;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.tactics.CoverMoveGoal;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.simulation.api.NpcAdapter;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import com.raidpack.world.StandingSurface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static com.raidpack.simulation.api.SimulationTypes.*;

/**
 * Conservative simulation population adapter: roaming TACZ operator squads and
 * mutant packs share one safety protocol. Activated NPCs are retained until
 * raid completion.
 */
public final class TaczSimulationAdapter implements NpcAdapter {
    public static final String TAG = "project_y_simulation";
    private static final double STANDABLE_RADIUS = 3.0;
    private final ServerLevel level;
    private final Map<UUID, Mob> staged = new HashMap<>();
    private final Map<UUID, Long> nextMove = new HashMap<>();
    private static final class RouteMotion {
        Vec3 destination, planned, progress;
        long progressAt, lookUntil;
    }
    private final Map<UUID, RouteMotion> routeMotion = new HashMap<>();
    private final Map<UUID, Map<UUID, Position>> resolved = new HashMap<>();
    private final Map<UUID, String> denialDetails = new HashMap<>();
    private final LinkedHashMap<BlockPos, Long> visited = new LinkedHashMap<>();
    private final java.util.function.Predicate<BlockPos> inside;
    private final java.util.function.Predicate<BlockPos> restricted;
    public TaczSimulationAdapter(ServerLevel level, java.util.function.Predicate<BlockPos> inside,
                                 java.util.function.Predicate<BlockPos> restricted) {
        this.level = level; this.inside = inside; this.restricted = restricted;
    }
    public void observe(Position observer) {
        long now = level.getGameTime();
        visited.entrySet().removeIf(entry -> now - entry.getValue() > 600);
        visited.put(BlockPos.containing(observer.x(), observer.y(), observer.z()), now);
        while (visited.size() > 128) visited.remove(visited.keySet().iterator().next());
    }
    @Override public Optional<Position> ground(Position target) {
        return Optional.ofNullable(StandingSurface.find(level, target.x(), target.y(), target.z(), .6, 2).position());
    }
    @Override public boolean restricted(Position target) {
        BlockPos pos = BlockPos.containing(target.x(), target.y(), target.z());
        return restricted.test(pos) || AnomalyManager.insideAnomalyZone(level, pos, 0);
    }
    @Override public Denial check(GroupView group, Position observer) {
        resolved.remove(group.id());
        denialDetails.remove(group.id());
        double body = requiredHeight(group.template());
        double width = requiredWidth(group.template());
        List<Position> placed = new ArrayList<>();
        Map<UUID, Position> memberPositions = new HashMap<>();
        for (int i = 0; i < group.slots().size(); i++) {
            if (!group.members().get(i).alive()) continue;
            Position slot = group.slots().get(i);
            BlockPos pos = BlockPos.containing(slot.x(), slot.y(), slot.z());
            if (!inside.test(pos) || !level.getWorldBorder().isWithinBounds(pos))
                return denied(group, i, Denial.NO_VALID_SLOTS, "позиция вне границы рейда");
            if (!loadedBox(pos)) return denied(group, i, Denial.CHUNKS_NOT_READY, "ожидание загрузки позиции");
            Placement placement = findStandable(slot, placed, width, body);
            Position standable = placement.position();
            if (standable == null) return denied(group, i, placement.denial(), placement.detail());
            BlockPos standableBlock = BlockPos.containing(standable.x(), standable.y(), standable.z());
            if (restricted.test(standableBlock)) {
                return denied(group, i, Denial.RESTRICTED, "защищённая зона");
            }
            if (AnomalyManager.insideHazardFast(level, standableBlock, 0)) {
                return denied(group, i, Denial.RESTRICTED, "аномальная зона");
            }
            if (com.raidpack.world.RaidSpawnSafety.near(standable.x(), standable.z(), observer.x(), observer.z())
                    || com.raidpack.world.RaidSpawnSafety.protectedSpawn(level,
                            BlockPos.containing(standable.x(), standable.y(), standable.z())))
                return denied(group, i, Denial.TOO_CLOSE, "ближе 64 блоков к игроку или заброске");
            for (BlockPos old : visited.keySet()) if (old.distSqr(BlockPos.containing(
                    standable.x(), standable.y(), standable.z())) < 48 * 48)
                return denied(group, i, Denial.RECENTLY_OBSERVED, "место недавно посещено игроком");
            Vec3 eye = vec(observer);
            // Ray tracing must not load chunks implicitly. Unknown space is not safe cover.
            for (double height : new double[]{0.15, body * 0.5, body - 0.1}) for (double side : new double[]{-0.35, 0.35}) {
                Vec3 target = new Vec3(standable.x() + side, standable.y() + height, standable.z() + side);
                int samples = (int) Math.ceil(eye.distanceTo(target) / 4);
                for (int n = 0; n <= samples; n++) {
                    Vec3 step = eye.lerp(target, n / (double) Math.max(1, samples));
                    if (!loadedBox(BlockPos.containing(step)))
                        return denied(group, i, Denial.CHUNKS_NOT_READY, "ожидание загрузки линии видимости");
                }
                if (level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null))
                        .getType() == HitResult.Type.MISS)
                    return denied(group, i, Denial.VISIBLE, "место появления видно игроку");
            }
            placed.add(standable);
            memberPositions.put(group.members().get(i).id(), standable);
        }
        resolved.put(group.id(), Map.copyOf(memberPositions));
        return Denial.NONE;
    }
    @Override public String denialDetail(GroupView group) { return denialDetails.getOrDefault(group.id(), ""); }
    private Denial denied(GroupView group, int member, Denial denial, String detail) {
        denialDetails.put(group.id(), "участник " + (member + 1) + "/" + group.members().size() + ": " + detail);
        return denial;
    }
    /** Collision/vision height of the template's body; mutant bodies differ from operator size. */
    private static double requiredHeight(String template) {
        MutantContent.Kind kind = MutantContent.find(template);
        return kind != null ? Math.max(0.5, kind.height()) : 2.0;
    }
    private static double requiredWidth(String template) {
        MutantContent.Kind kind = MutantContent.find(template);
        return kind != null ? kind.width() : .6;
    }
    private record Placement(Position position, Denial denial, String detail) {}
    /** Horizontal search and terrain height are independent; each member resolves its own slot. */
    private Placement findStandable(Position slot, List<Position> placed, double width, double body) {
        BlockPos center = BlockPos.containing(slot.x(), slot.y(), slot.z());
        Position best = null;
        double bestDistance = Double.MAX_VALUE;
        StandingSurface.Failure failure = StandingSurface.Failure.NO_SUPPORT;
        boolean crowded = false, unloaded = false;
        for (int radius = 0; radius <= (int) Math.ceil(STANDABLE_RADIUS); radius++) {
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                int x = center.getX() + dx, z = center.getZ() + dz;
                double distance = Math.hypot(x + .5 - slot.x(), z + .5 - slot.z());
                if (distance > STANDABLE_RADIUS) continue;
                if (!loadedBox(new BlockPos(x, 64, z))) { unloaded = true; continue; }
                StandingSurface.Result surface = StandingSurface.find(level, x + .5, slot.y(), z + .5, width, body);
                Position candidate = surface.position();
                if (candidate == null) {
                    if (surface.failure() == StandingSurface.Failure.UNLOADED) unloaded = true;
                    else if (surface.failure().ordinal() > failure.ordinal()) failure = surface.failure();
                    continue;
                }
                BlockPos candidateBlock = BlockPos.containing(candidate.x(), candidate.y(), candidate.z());
                if (!inside.test(candidateBlock) || AnomalyManager.insideHazardFast(level, candidateBlock, 0)) continue;
                boolean overlaps = false;
                for (Position other : placed) {
                    if (Math.abs(candidate.x() - other.x()) < width && Math.abs(candidate.z() - other.z()) < width
                            && Math.abs(candidate.y() - other.y()) < body) { overlaps = true; break; }
                }
                if (overlaps) { crowded = true; continue; }
                if (distance < bestDistance) { bestDistance = distance; best = candidate; }
            }
            if (best != null) return new Placement(best, Denial.NONE, "");
        }
        String detail = crowded ? "не хватает места между участниками" : switch (failure) {
            case OBSTRUCTED -> "тело не помещается над поверхностью";
            case FLUID -> "позиция в воде или другой жидкости";
            default -> "нет опоры в пределах 3 блоков по горизонтали и ±6 по высоте";
        };
        return new Placement(null, unloaded ? Denial.CHUNKS_NOT_READY : Denial.NO_VALID_SLOTS,
                unloaded ? "поиск опоры ждёт загрузки чанков" : detail);
    }
    private boolean loadedBox(BlockPos position) {
        for (int x : new int[]{position.getX() - 1, position.getX() + 1})
            for (int z : new int[]{position.getZ() - 1, position.getZ() + 1})
                if (!level.hasChunk(x >> 4, z >> 4)) return false;
        return true;
    }
    @Override public void requireTemplate(String template) {
        // Mutant kinds are first-party and fully known; concrete TACZ loadouts stay validated at creation.
        if (template.startsWith("mutant_") && MutantContent.find(template) == null) {
            throw new IllegalArgumentException("Unknown mutant template: " + template);
        }
    }
    @Override public UUID stage(Identity identity, String template, MemberView member, Position slot) {
        if (template.startsWith("mutant_")) return stageMutant(identity, template, member, slot);
        // The identity was prepared before any encounter. Never reroll its loadout here.
        CompoundTag state = NpcSupplies.decode(member.payload());
        String loadout = state.getString("Template");
        Faction faction = Faction.parse(state.getString("Faction"));
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(loadout, faction));
        if (npc.getTemplate() == null) throw new IllegalArgumentException("Unknown TACZ template: " + loadout);
        Position spawn = resolved.getOrDefault(identity.group(), Map.of()).getOrDefault(identity.member(), slot);
        npc.setNoAi(true);
        npc.moveTo(spawn.x(), spawn.y(), spawn.z(), 0, 0);
        applyRaidHealth(npc);
        restoreHealth(npc, identity, member);
        NpcSupplies.restoreEquipment(state, npc);
        npc.getPersistentData().put(NpcSupplies.KEY, state);
        FactionMembership.assign(npc, faction);
        // Rank rides with the entity so the display name survives chunk
        // reloads without a reroll: NpcNames rebuilds "Фракция (Ранг)" from
        // faction membership plus this value.
        npc.getPersistentData().putString(NpcNames.RANK_KEY, SquadRank.forTemplate(loadout).name());
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot equipmentSlot : EquipmentSlot.values()) {
            npc.setDropChance(equipmentSlot, 0.0F);
        }
        applyFactionMovement(npc, faction);
        configureMovement(npc);
        npc.addTag(TAG);
        CompoundTag data = npc.getPersistentData();
        data.putUUID("sim_session", identity.session()); data.putUUID("sim_group", identity.group());
        data.putUUID("sim_member", identity.member()); data.putInt("sim_generation", identity.generation());
        // Equipment never drops loose: CorpseSpawnEvents transfers the
        // generated NPC loot into the physical corpse on death. Technical
        // removal uses discard, never kill.
        staged.put(npc.getUUID(), npc);
        if (!level.addFreshEntity(npc)) { staged.remove(npc.getUUID()); npc.discard(); throw new IllegalStateException("NPC insertion refused"); }
        return npc.getUUID();
    }
    /** Mutant pack member: same identity protocol as operators, no equipment and no loadout. */
    private UUID stageMutant(Identity identity, String template, MemberView member, Position slot) {
        MutantContent.Kind kind = MutantContent.find(template);
        if (kind == null) throw new IllegalArgumentException("Unknown mutant template: " + template);
        MutantEntity mutant = kind.type().get().create(level);
        if (mutant == null) throw new IllegalStateException("Mutant creation refused: " + template);
        Position spawn = resolved.getOrDefault(identity.group(), Map.of()).getOrDefault(identity.member(), slot);
        mutant.setNoAi(true);
        mutant.moveTo(spawn.x(), spawn.y(), spawn.z(), 0, 0);
        restoreHealth(mutant, identity, member);
        mutant.setPersistenceRequired();
        mutant.setCanPickUpLoot(false);
        mutant.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.decode(member.payload()));
        mutant.addTag(TAG);
        CompoundTag data = mutant.getPersistentData();
        data.putUUID("sim_session", identity.session()); data.putUUID("sim_group", identity.group());
        data.putUUID("sim_member", identity.member()); data.putInt("sim_generation", identity.generation());
        configureMovement(mutant);
        staged.put(mutant.getUUID(), mutant);
        if (!level.addFreshEntity(mutant)) {
            staged.remove(mutant.getUUID()); mutant.discard();
            throw new IllegalStateException("Mutant insertion refused");
        }
        return mutant.getUUID();
    }
    public boolean isStaged(UUID id) { return staged.containsKey(id); }
    /**
     * Raid NPCs are ~1.5x tankier than the vanilla 20 HP baseline.
     * Applied before {@link #restoreHealth} so re-materialized members keep
     * their saved wound state instead of healing to full.
     */
    public static void applyRaidHealth(Mob mob) {
        var attr = mob.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(30.0D);
        mob.setHealth(mob.getMaxHealth());
    }
    /**
     * Prepared identities keep real species health, including wounds before their first appearance.
     * The empty-payload branch retains compatibility with older adapter callers.
     */
    private static void restoreHealth(Mob mob, Identity identity, MemberView member) {
        if (!member.payload().isEmpty() || identity.generation() > 1) mob.setHealth(member.health());
    }
    /** Shared with the awareness module so investigations respect protected zones. */
    public boolean isRestricted(BlockPos position) { return restricted.test(position); }
    public boolean insideRaid(BlockPos position) { return inside.test(position); }
    public boolean recentlyObserved(BlockPos position) {
        return visited.keySet().stream().anyMatch(old -> old.distSqr(position) < 48 * 48);
    }
    @Override public void activate(UUID entity) {
        Mob mob = staged.remove(entity);
        if (mob == null) throw new IllegalStateException("Staged NPC missing");
        mob.setNoAi(false); // No setTarget(player): normal TACZ perception owns combat.
    }
    @Override public void remove(UUID entity) {
        nextMove.remove(entity);
        routeMotion.remove(entity);
        Mob pending = staged.remove(entity);
        Entity found = pending != null ? pending : level.getEntity(entity);
        if (found != null) found.discard();
    }
    @Override public Optional<Snapshot> snapshot(UUID entity) {
        if (entity == null || !(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return Optional.empty();
        CompoundTag state = mob.getPersistentData().getCompound(NpcSupplies.KEY);
        if (!(mob instanceof MutantEntity)) NpcSupplies.captureEquipment(state, mob);
        return Optional.of(new Snapshot(entity, new Position(mob.getX(), mob.getY(), mob.getZ()), mob.getHealth(), state.toString()));
    }
    /** Squads may return to the virtual population once they are out of every player's sight. */
    @Override public boolean supportsVirtualization() { return true; }
    @Override public boolean canVirtualize(UUID entity) {
        if (!(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return false;
        if (mob instanceof AutoGunOperator) {
            if (!NpcBrain.canVirtualize(mob)) return false;
        } else {
            if (mob.getTarget() != null) return false; // Combat owns the body until the fight ends.
            if (fleeing(mob)) return false; // A panicking herd finishes its flight in the world.
            if (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200) return false;
        }
        if (CombatAwareness.isAlert(mob)) return false;
        for (var player : level.players()) if (player.distanceToSqr(mob) < 64 * 64) return false;
        return true;
    }
    /** Prey in flight, escaping an anomaly, mid-attack or investigating noise owns its own navigation and gaze. */
    private static boolean fleeing(Mob mob) {
        return mob instanceof MutantEntity mutant
                && (mutant.isFleeing() || mutant.isEscapingAnomaly()
                        || mutant.isAttacking() || mutant.isInvestigatingNoise());
    }
    /** Liquids, cliff walls and authored anomaly zones block a virtual route; unloaded chunks stay unjudged. */
    @Override public boolean segmentPassable(Position from, Position to) {
        if (AnomalyManager.hazardIndex(level).segmentCrossesZone(
                from.x(), from.y(), from.z(), to.x(), to.y(), to.z(), 0, 4.0D)) {
            return false;
        }
        double length = from.distance(to);
        int steps = (int) Math.ceil(length / 4);
        int previousY = Integer.MIN_VALUE;
        for (int i = 0; i <= steps; i++) {
            Position sample = from.toward(to, length * i / Math.max(1, steps));
            BlockPos column = BlockPos.containing(sample.x(), 64, sample.z());
            if (!loadedBox(column)) continue; // Unknown terrain is not a verdict.
            int x = column.getX(), z = column.getZ();
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (!level.getFluidState(new BlockPos(x, Math.max(y - 1, level.getMinBuildHeight()), z)).isEmpty()) return false;
            if (previousY != Integer.MIN_VALUE && Math.abs(y - previousY) > 5) return false;
            previousY = y;
        }
        return true;
    }
    @Override public void move(UUID entity, Position target) {
        if (!(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return;
        if (mob instanceof AutoGunOperator) {
            com.raidpack.ai.ambient.NpcAmbientGoal.routeChanged(mob, vec(target));
            if (!NpcBrain.allowsPatrol(mob)) return;
        } else {
            if (mob.getTarget() != null || fleeing(mob)
                    || (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200)) return;
        }
        long now = level.getGameTime();
        RouteMotion state = routeMotion.computeIfAbsent(entity, id -> new RouteMotion());
        Vec3 dest = vec(target);
        boolean changed = state.destination == null || state.destination.distanceToSqr(dest) > 4;
        if (changed) {
            if (!(mob instanceof MutantEntity) && state.destination != null
                    && mob.position().distanceToSqr(state.destination) < 9) {
                state.lookUntil = now + 12 + Math.floorMod(mob.getId(), 10);
                mob.getNavigation().stop();
            }
            state.destination = dest;
            nextMove.remove(entity);
        }
        if (state.progress == null || mob.position().distanceToSqr(state.progress) > .25) {
            state.progress = mob.position();
            state.progressAt = now;
        }
        lookAlongPath(mob, dest.x, mob.getEyeY(), dest.z, 20, 20);
        if (now < state.lookUntil || mob.position().distanceToSqr(dest) < 4) return;
        if (now < nextMove.getOrDefault(entity, 0L)) return;
        boolean stalled = now - state.progressAt >= 30;
        var path = mob.getNavigation().getPath();
        boolean replan = state.planned == null || state.planned.distanceToSqr(dest) > 4;
        boolean farFromDest = mob.position().distanceToSqr(dest) > 36;
        int chainNodes = path != null && path.getNodeCount() >= 8 ? 5 : 2;
        if (!replan && !stalled && !mob.getNavigation().isDone() && path != null && path.getEndNode() != null
                && (!farFromDest || path.getNodeCount() - path.getNextNodeIndex() > chainNodes)) return;
        long hash = mob.getUUID().getLeastSignificantBits();
        double pace = mob instanceof AutoGunOperator ? .77 + Math.floorMod(hash, 5L) * .035
                : mob instanceof MutantEntity ? .55 : .85;
        pace = FactionTraits.walkingPace(FactionMembership.of(mob), pace);
        boolean found = walkTo(mob, dest, pace, stalled);
        if (found) state.planned = dest;
        nextMove.put(entity, now + (found ? 6 : 8));
        if (stalled && found) {
            state.progress = mob.position();
            state.progressAt = now;
        }
    }
    /**
     * Keeps the route gaze alive between scheduler turns. {@link #move} runs only
     * once per group turn, but the vanilla look controller forgets a target after
     * two ticks and turns the head back toward the body: a calm NPC whose route
     * is refreshed every few ticks therefore shakes its head left-right all the
     * time. Re-applying the same point every tick keeps the head steady. Any
     * behaviour that owns the look (combat, investigation, scavenging, resting by
     * the fire) wins, exactly as it does for movement.
     */
    @Override public void look(UUID entity, Position target) {
        if (!(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return;
        if (mob instanceof AutoGunOperator) {
            if (!NpcBrain.allowsPatrol(mob)) return;
        } else {
            if (mob.getTarget() != null || fleeing(mob)
                    || (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200)) return;
        }
        lookAlongPath(mob, target.x(), mob.getEyeY(), target.z(), 20, 20);
    }

    /**
     * Steers gaze several nodes ahead along an active path so walking NPCs look where they are
     * actually going instead of craning sideways through hills or trees toward a distant waypoint.
     */
    public static void lookAlongPath(Mob mob, double fallbackX, double fallbackY, double fallbackZ,
                                     float maxYaw, float maxPitch) {
        Path path = mob.getNavigation().getPath();
        if (!mob.getNavigation().isDone() && path != null && path.getNextNodeIndex() < path.getNodeCount()) {
            int lookIdx = Math.min(path.getNodeCount() - 1, path.getNextNodeIndex() + 3);
            Vec3 ahead = path.getEntityPosAtNode(mob, lookIdx);
            double dx = ahead.x - mob.getX();
            double dz = ahead.z - mob.getZ();
            if (dx * dx + dz * dz >= 0.25D) {
                mob.getLookControl().setLookAt(ahead.x, mob.getEyeY(), ahead.z, maxYaw, maxPitch);
                return;
            }
        }
        mob.getLookControl().setLookAt(fallbackX, fallbackY, fallbackZ, maxYaw, maxPitch);
    }

    /**
     * Resolves a standable floor near {@code refY}, preserving indoor floors first.
     * Falls back to the tree-free outdoor terrain surface only when the mob itself is outdoors,
     * so hills steeper than StandingSurface's +-6m window do not stall navigation and indoor
     * NPCs never target roofs.
     */
    public static Position findWalkableGround(ServerLevel level, Mob mob, double x, double refY, double z) {
        Position direct = StandingSurface.find(level, x, refY, z, mob.getBbWidth(), mob.getBbHeight()).position();
        if (direct != null) return direct;
        if (isUnderRoof(level, mob.blockPosition())) return null;
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return null;
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(mob.getY()) - 18);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(bx, topY, bz);
        while (cursor.getY() >= minY) {
            var state = level.getBlockState(cursor);
            if (!state.isAir() && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)
                    && !state.getCollisionShape(level, cursor).isEmpty()) {
                double surfaceRef = cursor.getY() + 1.0D;
                if (Math.abs(surfaceRef - mob.getY()) > 16.0D) return null;
                return StandingSurface.find(level, x, surfaceRef, z, mob.getBbWidth(), mob.getBbHeight()).position();
            }
            cursor.move(0, -1, 0);
        }
        return null;
    }

    private static boolean isUnderRoof(ServerLevel level, BlockPos feet) {
        int maxY = Math.min(level.getMaxBuildHeight() - 1, feet.getY() + 26);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(feet.getX(), feet.getY() + 2, feet.getZ());
        while (cursor.getY() <= maxY) {
            var state = level.getBlockState(cursor);
            if (!state.isAir() && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)
                    && !state.getCollisionShape(level, cursor).isEmpty()) {
                return true;
            }
            cursor.move(0, 1, 0);
        }
        return false;
    }
    public static void configureMovement(Mob mob) {
        NpcSlopeMovement.install(mob);
        if (mob instanceof MutantEntity && !mob.getTags().contains(TAG)) return;
        mob.goalSelector.getAvailableGoals().stream()
                .filter(goal -> goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.RandomStrollGoal)
                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                .forEach(mob.goalSelector::removeGoal);
        if (mob instanceof MutantEntity) {
            // Simulation runtime drives patrol gaze; remove idle look goals that fight applyGaze().
            mob.goalSelector.getAvailableGoals().stream()
                    .filter(goal -> goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.LookAtPlayerGoal
                            || goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.RandomLookAroundGoal)
                    .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                    .forEach(mob.goalSelector::removeGoal);
            return;
        }
        if (!(mob instanceof AutoGunOperator operator)) {
            return;
        }
        // TaCZ registers LookAtPlayerGoal(Mob.class, 15) at priority 10. The goal
        // stares at whichever mob is closest (a squadmate marching beside it) for
        // 40-80 ticks and then drops the look, so a calm patrol snaps its head left
        // and right every few seconds. Route gaze comes from the runtime instead.
        mob.goalSelector.getAvailableGoals().stream()
                .filter(goal -> goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.LookAtPlayerGoal)
                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                .forEach(mob.goalSelector::removeGoal);
        NpcCombatGoals.install(operator);
        com.raidpack.ai.ambient.NpcAmbient.install(mob);
        Faction faction = FactionMembership.of(mob);
        if (FactionTraits.scavenges(faction)
                && mob.goalSelector.getAvailableGoals().stream().noneMatch(goal -> goal.getGoal() instanceof NpcScavengeGoal))
            mob.goalSelector.addGoal(3, new NpcScavengeGoal(mob));
        boolean hasCover = mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(goal -> goal.getGoal() instanceof CoverMoveGoal);
        if (FactionTraits.takesCover(faction) && !hasCover) {
            mob.goalSelector.addGoal(2, new CoverMoveGoal(mob));
        }
    }

    /**
     * Rank-rolled speed and perception, adjusted by faction. Applied once at creation;
     * the attributes persist with the entity across chunk reloads and virtualization.
     */
    public static void applyFactionMovement(Mob mob, Faction faction) {
        double speed = FactionTraits.movementSpeedMultiplier(faction);
        var speedAttribute = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttribute != null && speed < 1.0D) {
            speedAttribute.setBaseValue(speedAttribute.getBaseValue() * speed);
        }
        var followRange = mob.getAttribute(Attributes.FOLLOW_RANGE);
        if (followRange != null) {
            followRange.setBaseValue(FactionTraits.followRange(faction, followRange.getBaseValue()));
        }
    }
    private boolean walkTo(Mob mob, Vec3 destination, double speed, boolean stalled) {
        Vec3 delta = destination.subtract(mob.position());
        double dist = delta.length();
        if (dist < 0.5) return false;
        Vec3 dir = delta.scale(1.0 / dist);
        Vec3 tangent = new Vec3(-delta.z, 0, delta.x).normalize();
        boolean startedInZone = AnomalyManager.insideAnomalyZone(level, mob.blockPosition(), 0);
        double[] sides = stalled ? new double[]{3, -3, 0, 6, -6} : new double[]{0, 3, -3};
        double primaryStep = Math.min(16.0, dist);
        if (tryWalkLeg(mob, dir, tangent, primaryStep, sides, speed, startedInZone)) return true;
        if (dist > 10.0) {
            return tryWalkLeg(mob, dir, tangent, 9.0, new double[]{0, 4, -4}, speed, startedInZone);
        }
        return false;
    }
    private boolean tryWalkLeg(Mob mob, Vec3 dir, Vec3 tangent, double stepDist,
                               double[] sides, double speed, boolean startedInZone) {
        Vec3 waypoint = mob.position().add(dir.scale(stepDist));
        for (double side : sides) {
            Vec3 candidate = waypoint.add(tangent.scale(side));
            BlockPos column = BlockPos.containing(candidate);
            if (!loadedBox(column) || !inside.test(column) || restricted.test(column)
                    || (!startedInZone && AnomalyManager.insideAnomalyZone(level, column, 0))) continue;
            // Use the actual nearby floor, including indoor floors, with tree-free outdoor hill fallback.
            Position ground = findWalkableGround(level, mob, candidate.x, candidate.y, candidate.z);
            if (ground == null) continue;
            BlockPos feet = BlockPos.containing(ground.x(), ground.y(), ground.z());
            if (!inside.test(feet) || restricted.test(feet)
                    || (!startedInZone && AnomalyManager.insideAnomalyZone(level, feet, 0))) continue;
            var path = mob.getNavigation().createPath(feet, 0);
            if (path == null || path.isDone() || path.getEndNode() == null
                    || mob.position().distanceToSqr(path.getEndNode().asVec3()) < 1) continue;
            boolean allowed = true;
            for (int i = 0; i < path.getNodeCount(); i++) {
                BlockPos step = path.getNode(i).asBlockPos();
                if (!inside.test(step) || restricted.test(step)
                        || (!startedInZone && AnomalyManager.insideAnomalyZone(level, step, 0))) {
                    allowed = false;
                    break;
                }
            }
            if (allowed && mob.getNavigation().moveTo(path, speed)) return true;
        }
        return false;
    }
    public static Optional<Identity> identity(Entity entity) {
        CompoundTag data = entity.getPersistentData();
        if (!data.hasUUID("sim_session") || !data.hasUUID("sim_group") || !data.hasUUID("sim_member")) return Optional.empty();
        return Optional.of(new Identity(data.getUUID("sim_session"), data.getUUID("sim_group"),
                data.getUUID("sim_member"), data.getInt("sim_generation")));
    }
    private static Vec3 vec(Position pos) { return new Vec3(pos.x(), pos.y(), pos.z()); }
    @Override public MemberSeed seed(String template, Faction faction) {
        MutantContent.Kind kind = MutantContent.find(template);
        if (kind != null) {
            CompoundTag state = new CompoundTag(); state.putInt("Version", 1); state.putString("Template", template);
            state.putString("Faction", Faction.NONE.id());
            var inventory = new net.minecraft.world.SimpleContainer(NpcSupplies.SLOTS);
            inventory.setItem(0, new ItemStack(MutantContent.part(kind.type().get())));
            NpcSupplies.writeLoot(state, inventory);
            return new MemberSeed((float) kind.health(), (float) kind.damage(), state.toString());
        }
        String loadout = SquadRank.resolveTemplate(template, level.random);
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(loadout, faction));
        if (npc.getTemplate() == null) throw new IllegalArgumentException("Missing faction loadout: " + loadout + " / " + faction.id());
        applyRaidHealth(npc);
        com.raidpack.ai.RankedNpcEquipment.equip(npc, SquadRank.forTemplate(loadout), faction, level);
        CompoundTag state = NpcSupplies.prepare(npc, loadout, faction, level);
        IGun gun = IGun.getIGunOrNull(npc.getMainHandItem());
        net.minecraft.resources.ResourceLocation gunId = gun == null ? null : gun.getGunId(npc.getMainHandItem());
        float power = gunId == null ? 2 : TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> Math.max(1, index.getBulletData().getDamageAmount())
                        * com.raidpack.ai.tactics.NpcWeaponBalance.weaponDamageScale(gunId.toString()) * .3F)
                .orElse(2F);
        power *= switch (SquadRank.forTemplate(loadout)) {
            case NOVICE -> .8F;
            case SKILLED -> 1F;
            case VETERAN -> 1.2F;
            case MASTER -> 1.4F;
        };
        // The infected spray rounds instead of aiming; the virtual fight uses the same penalty.
        power *= (float) FactionTraits.damageMultiplier(faction);
        return new MemberSeed(npc.getMaxHealth(), power, 1 + npc.getArmorValue() * .06F, state.toString());
    }
    @Override public LootTransfer loot(String recipient, String body) { return NpcSupplies.transfer(recipient, body); }
    @Override public boolean combatPaused() { return CombatAwareness.holding(); }
    @Override public boolean encounterPossible(Position first, Position second) {
        if (CombatAwareness.holding() || Math.abs(first.y() - second.y()) > 6 || !segmentPassable(first, second)) return false;
        Vec3 from = vec(first).add(0, 1, 0), to = vec(second).add(0, 1, 0);
        int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) / 4));
        boolean loaded = true;
        for (int i = 0; i <= samples; i++) {
            Vec3 at = from.lerp(to, i / (double) samples);
            if (restricted.test(BlockPos.containing(at))) return false;
            if (!loadedBox(BlockPos.containing(at))) loaded = false;
        }
        return !loaded || level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null)).getType() == HitResult.Type.MISS;
    }
    @Override public void engage(UUID first, UUID second) {
        if (CombatAwareness.holding()) return;
        if (!(level.getEntity(first) instanceof Mob npc) || !(level.getEntity(second) instanceof LivingEntity target)) return;
        if (npc.getTarget() != null || !NpcFactions.attacks(npc, target) || !npc.getSensing().hasLineOfSight(target)) return;
        npc.setTarget(target);
    }
    @Override public GunfireCadence combatCadence(String template, String payload) {
        CompoundTag state = NpcSupplies.decode(payload);
        ItemStack weapon = ItemStack.of(state.getCompound("Equipment").getCompound(EquipmentSlot.MAINHAND.getName()));
        IGun gun = IGun.getIGunOrNull(weapon);
        if (gun == null) return GunfireCadence.SILENT;
        return TimelessAPI.getCommonGunIndex(gun.getGunId(weapon)).map(index -> {
            var data = index.getGunData();
            FireMode mode = gun.getFireMode(weapon);
            if (mode == null || mode == FireMode.UNKNOWN) {
                var modes = data.getFireModeSet();
                mode = modes != null && modes.contains(FireMode.AUTO) ? FireMode.AUTO
                        : modes != null && modes.contains(FireMode.BURST) ? FireMode.BURST : FireMode.SEMI;
            }
            int rpm = data.getRoundsPerMinute(mode);
            if (data.getBolt() == Bolt.MANUAL_ACTION) {
                double cycle = Math.max(60.0 / Math.max(30, rpm), data.getBoltActionTime() + data.getBoltFeedTime());
                return GunfireCadence.single((int) Math.max(30, 60 / cycle));
            }
            if (mode == FireMode.BURST && data.getBurstData() != null) {
                var burst = data.getBurstData();
                int interval = Math.max(1, (int) Math.ceil(1200.0 / Math.max(30, burst.getBpm())));
                int shots = Math.max(1, Math.min(12, burst.getCount()));
                int pause = Math.max(interval, Math.max(10, (int) Math.ceil(burst.getMinInterval() * 20)));
                return new GunfireCadence(interval, shots, shots, pause, pause + 18);
            }
            return mode == FireMode.AUTO ? GunfireCadence.automatic(rpm) : GunfireCadence.single(rpm);
        }).orElse(GunfireCadence.SILENT);
    }
    @Override public void combatNoise(String template, String payload, Position position) {
        if (CombatAwareness.holding()) return;
        CompoundTag state = NpcSupplies.decode(payload);
        ItemStack weapon = ItemStack.of(state.getCompound("Equipment").getCompound(EquipmentSlot.MAINHAND.getName()));
        IGun gun = IGun.getIGunOrNull(weapon);
        if (gun == null) return;
        for (var player : level.players()) if (player.position().distanceToSqr(vec(position))
                < (double) GunfireAcoustics.HEARING_DISTANCE * GunfireAcoustics.HEARING_DISTANCE)
            ModNetworking.sendToPlayer(player, new OfflineGunfirePacket(level.dimension().location().toString(),
                    gun.getGunId(weapon).toString(), position.x(), position.y() + 1, position.z(), level.random.nextLong()));
    }
    @Override public boolean materializeBody(BodyView body, Position observer) {
        if (level.getEntity(body.id()) instanceof CorpseEntity) return true;
        Position at = ground(body.position()).orElse(body.position());
        BlockPos block = BlockPos.containing(at.x(), at.y(), at.z());
        // Bodies are static consequences of distant deaths, streamed with the terrain.
        // Live-NPC visibility restrictions would hide an open-field battlefield forever.
        if (!loadedBox(block) || !inside.test(block) || restricted.test(block)) return false;
        CompoundTag state = NpcSupplies.decode(body.payload());
        CorpseEntity corpse;
        MutantContent.Kind kind = MutantContent.find(body.template());
        if (kind != null) {
            var mutant = CorpseContent.MUTANT_CORPSE.get().create(level);
            if (mutant == null) return false;
            mutant.setup(kind.id(), 0, Vec3.ZERO, body.id().hashCode());
            corpse = mutant;
        } else {
            AutoGunOperator presentation = AutoGunOperator.create(level,
                    NpcFactions.template(state.getString("Template"), body.faction()));
            NpcSupplies.restoreEquipment(state, presentation);
            var human = CorpseContent.NPC_CORPSE.get().create(level);
            if (human == null) return false;
            // A body streamed in from a distant firefight died of gunfire; the
            // simulation keeps no hit-part data, so it collapses like a torso wound.
            human.setup(presentation, Vec3.ZERO, body.id().hashCode(), NpcDeathKind.TORSO); corpse = human;
        }
        corpse.setUUID(body.id()); corpse.moveTo(at.x(), at.y(), at.z(), 0, 0); corpse.launch(Vec3.ZERO);
        // Immersive loot-screen titles: "Кабан"/"Снорк" for mutants (translatable),
        // faction singular for humans; the old "Тело // ..." prefix is legacy.
        corpse.setCustomName(kind == null
                ? corpseTitle(body.faction())
                : Component.translatable("entity.raidpack.mutant_" + kind.id()));
        var inventory = NpcSupplies.readLoot(state);
        for (int i = 0; i < NpcSupplies.SLOTS; i++) {
            ItemStack stack = inventory.getItem(i).copy();
            com.raidpack.discovery.api.RaidIntelEvent.annotateNpc(level, stack, corpse.blockPosition(), body.id());
            corpse.setItem(i, stack);
        }
        if (!level.addFreshEntity(corpse)) { corpse.discard(); return false; }
        CorpseSpawnEvents.enforceCap(level);
        return true;
    }

    /** Corpse naming uses the faction as a single word, never a technical prefix. */
    private static Component corpseTitle(Faction faction) {
        return Component.translatable(switch (faction) {
            case STALKER -> "g4.faction.stalker";
            case BANDIT -> "g4.faction.bandit";
            case MILITARY -> "g4.faction.military";
            case MERCENARY -> "g4.faction.mercenary";
            case ZOMBIFIED -> "g4.faction.zombified";
            default -> "g4.faction.unknown";
        });
    }
}
