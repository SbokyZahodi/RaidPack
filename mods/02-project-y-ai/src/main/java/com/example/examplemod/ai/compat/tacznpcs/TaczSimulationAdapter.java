package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ai.SquadRank;
import com.example.examplemod.ai.awareness.AwarenessTiming;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.tactics.CoverMoveGoal;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.simulation.api.NpcAdapter;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/**
 * Conservative simulation population adapter: roaming TACZ operator squads and
 * mutant packs share one safety protocol. Activated NPCs are retained until
 * raid completion.
 */
public final class TaczSimulationAdapter implements NpcAdapter {
    public static final String TAG = "project_y_simulation";
    private static final double STANDABLE_RADIUS = 3.0;
    private static final double MOVE_HOP = 8.0;
    private final ServerLevel level;
    private final Map<UUID, Mob> staged = new HashMap<>();
    private final Map<UUID, Long> nextMove = new HashMap<>();
    private final Map<UUID, List<Position>> resolved = new HashMap<>();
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
        BlockPos column = BlockPos.containing(target.x(), 64, target.z());
        if (!loadedBox(column)) return Optional.empty();
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        return Optional.of(new Position(target.x(), y, target.z()));
    }
    @Override public boolean restricted(Position target) {
        return restricted.test(BlockPos.containing(target.x(), target.y(), target.z()));
    }
    @Override public Denial check(GroupView group, Position observer) {
        resolved.remove(group.id());
        double body = requiredHeight(group.template());
        List<Position> placed = new ArrayList<>();
        for (int i = 0; i < group.slots().size(); i++) {
            if (!group.members().get(i).alive()) continue;
            Position slot = group.slots().get(i);
            BlockPos pos = BlockPos.containing(slot.x(), slot.y(), slot.z());
            if (!inside.test(pos) || !level.getWorldBorder().isWithinBounds(pos)) return Denial.NO_VALID_SLOTS;
            if (!loadedBox(pos)) return Denial.CHUNKS_NOT_READY;
            // Authored slots ignore terrain, so accept the nearest standable spot within a small radius.
            Position standable = findStandable(slot, placed, body);
            if (standable == null) return Denial.NO_VALID_SLOTS;
            if (restricted.test(BlockPos.containing(standable.x(), standable.y(), standable.z()))) {
                return Denial.RESTRICTED;
            }
            if (standable.distance(observer) < 64) return Denial.TOO_CLOSE;
            for (BlockPos old : visited.keySet()) if (old.distSqr(BlockPos.containing(
                    standable.x(), standable.y(), standable.z())) < 48 * 48) return Denial.RECENTLY_OBSERVED;
            Vec3 eye = vec(observer);
            // Ray tracing must not load chunks implicitly. Unknown space is not safe cover.
            for (double height : new double[]{0.15, body * 0.5, body - 0.1}) for (double side : new double[]{-0.35, 0.35}) {
                Vec3 target = new Vec3(standable.x() + side, standable.y() + height, standable.z() + side);
                int samples = (int) Math.ceil(eye.distanceTo(target) / 4);
                for (int n = 0; n <= samples; n++) {
                    Vec3 step = eye.lerp(target, n / (double) Math.max(1, samples));
                    if (!loadedBox(BlockPos.containing(step))) return Denial.CHUNKS_NOT_READY;
                }
                if (level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null))
                        .getType() == HitResult.Type.MISS) return Denial.VISIBLE;
            }
            placed.add(standable);
        }
        resolved.put(group.id(), List.copyOf(placed));
        return Denial.NONE;
    }
    /** Collision/vision height of the template's body; mutant bodies differ from operator size. */
    private static double requiredHeight(String template) {
        MutantContent.Kind kind = MutantContent.find(template);
        return kind != null ? Math.max(0.5, kind.height()) : 2.0;
    }
    /** Nearest valid standing spot to the authored slot; null when nothing within radius works. */
    private Position findStandable(Position slot, List<Position> placed, double body) {
        BlockPos center = BlockPos.containing(slot.x(), slot.y(), slot.z());
        Position best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= (int) Math.ceil(STANDABLE_RADIUS); radius++) {
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                int x = center.getX() + dx, z = center.getZ() + dz;
                if (!loadedBox(new BlockPos(x, 64, z))) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos feet = new BlockPos(x, y, z);
                if (!level.getWorldBorder().isWithinBounds(feet)) continue;
                AABB volume = new AABB(x - 0.4, y, z - 0.4, x + 0.4, y + body, z + 0.4);
                if (!level.noCollision(volume) || !level.getFluidState(feet).isEmpty()) continue;
                BlockPos below = feet.below();
                BlockState groundState = level.getBlockState(below);
                if (!groundState.isFaceSturdy(level, below, Direction.UP)) continue;
                if (groundState.is(BlockTags.LEAVES) || groundState.is(BlockTags.LOGS)) continue;
                Position candidate = new Position(x + 0.5, y, z + 0.5);
                double distance = candidate.distance(slot);
                if (distance > STANDABLE_RADIUS) continue;
                for (Position other : placed) if (candidate.distance(other) < 1.2) { distance = -1; break; }
                if (distance < 0) continue;
                if (distance < bestDistance) { bestDistance = distance; best = candidate; }
            }
            if (best != null) return best;
        }
        return null;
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
        // The generic ranked template rolls an individual rank per member;
        // the rank template owns the loadout (weapon + armor).
        String loadout = SquadRank.resolveTemplate(template, level.random);
        AutoGunOperator npc = AutoGunOperator.create(level, loadout);
        if (npc.getTemplate() == null) throw new IllegalArgumentException("Unknown TACZ template: " + loadout);
        Position spawn = resolved.getOrDefault(identity.group(), List.of()).stream()
                .min(Comparator.comparingDouble(position -> position.distance(slot)))
                .orElse(slot);
        npc.setNoAi(true);
        npc.moveTo(spawn.x(), spawn.y(), spawn.z(), 0, 0);
        applyRaidHealth(npc);
        restoreHealth(npc, identity, member);
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot equipmentSlot : EquipmentSlot.values()) {
            npc.setDropChance(equipmentSlot, 0.0F);
        }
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
        Position spawn = resolved.getOrDefault(identity.group(), List.of()).stream()
                .min(Comparator.comparingDouble(position -> position.distance(slot)))
                .orElse(slot);
        mutant.setNoAi(true);
        mutant.moveTo(spawn.x(), spawn.y(), spawn.z(), 0, 0);
        restoreHealth(mutant, identity, member);
        mutant.setPersistenceRequired();
        mutant.setCanPickUpLoot(false);
        // Mutants carry no equipment and no loot table: death yields nothing yet.
        mutant.addTag(TAG);
        CompoundTag data = mutant.getPersistentData();
        data.putUUID("sim_session", identity.session()); data.putUUID("sim_group", identity.group());
        data.putUUID("sim_member", identity.member()); data.putInt("sim_generation", identity.generation());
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
     * A re-materialized member keeps the health captured at dematerialization;
     * the first staging (generation 1) always spawns fresh — the runtime seeds
     * new members with a generic 20 points that is not a real wound state.
     */
    private static void restoreHealth(Mob mob, Identity identity, MemberView member) {
        if (identity.generation() > 1) mob.setHealth(Math.max(1.0F, member.health()));
    }
    /** Shared with the awareness module so investigations respect protected zones. */
    public boolean isRestricted(BlockPos position) { return restricted.test(position); }
    @Override public void activate(UUID entity) {
        Mob mob = staged.remove(entity);
        if (mob == null) throw new IllegalStateException("Staged NPC missing");
        mob.setNoAi(false); // No setTarget(player): normal TACZ perception owns combat.
    }
    @Override public void remove(UUID entity) {
        nextMove.remove(entity);
        Mob pending = staged.remove(entity);
        Entity found = pending != null ? pending : level.getEntity(entity);
        if (found != null) found.discard();
    }
    @Override public Optional<Snapshot> snapshot(UUID entity) {
        if (entity == null || !(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return Optional.empty();
        return Optional.of(new Snapshot(entity, new Position(mob.getX(), mob.getY(), mob.getZ()), mob.getHealth(), ""));
    }
    /** Squads may return to the virtual population once they are out of every player's sight. */
    @Override public boolean supportsVirtualization() { return true; }
    @Override public boolean canVirtualize(UUID entity) {
        if (!(level.getEntity(entity) instanceof Mob mob) || !mob.isAlive()) return false;
        if (mob.getTarget() != null) return false; // Combat owns the body until the fight ends.
        if (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200) return false;
        if (CombatAwareness.isInvestigating(mob) || CombatAwareness.isAlert(mob)) return false;
        for (var player : level.players()) if (player.distanceToSqr(mob) < 64 * 64) return false;
        return true;
    }
    /** Liquids and cliff walls block a route; unloaded chunks stay unjudged and count as passable. */
    @Override public boolean segmentPassable(Position from, Position to) {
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
        if (!(level.getEntity(entity) instanceof Mob mob) || mob.getTarget() != null
                || (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200)) return;
        if (CombatAwareness.isInvestigating(mob)) return;
        long now = level.getGameTime();        if (now < nextMove.getOrDefault(entity, 0L)) return;
        nextMove.put(entity, now + 20);
        Vec3 dest = vec(target);
        if (mob.position().distanceToSqr(dest) <= 36) {
            idleAt(mob, dest, now);
            return;
        }
        BlockPos goal = BlockPos.containing(target.x(), target.y(), target.z());
        if (restricted.test(goal)) {
            mob.getNavigation().stop();
            return;
        }
        long hash = mob.getUUID().getLeastSignificantBits();
        if (Math.floorMod(now + hash, 160L) < 12L) {
            mob.getNavigation().stop();
            lookAround(mob, dest, now, hash);
            return;
        }
        double side = (Math.floorMod(hash, 7L) - 3) * 0.7;
        double[] xz = AwarenessTiming.hop(mob.getX(), mob.getZ(), dest.x, dest.z, MOVE_HOP, side);
        walkTo(mob, xz[0], xz[1], dest, 0.8);
    }
    public static void configureMovement(Mob mob) {
        mob.goalSelector.getAvailableGoals().stream()
                .filter(goal -> goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.RandomStrollGoal)
                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                .forEach(mob.goalSelector::removeGoal);
        if (!(mob instanceof AutoGunOperator)) {
            return;
        }
        boolean hasCover = mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(goal -> goal.getGoal() instanceof CoverMoveGoal);
        if (!hasCover) {
            mob.goalSelector.addGoal(2, new CoverMoveGoal(mob));
        }
    }
    private void idleAt(Mob mob, Vec3 anchor, long now) {
        long hash = mob.getUUID().getLeastSignificantBits();
        int role = Math.floorMod((int) (now / 100) + Long.hashCode(hash), 3);
        if (role == 1) {
            double angle = hash * 0.13 + now / 40.0;
            double radius = 3.5 + Math.abs(hash % 3);
            double[] xz = {
                    anchor.x + Math.cos(angle) * radius,
                    anchor.z + Math.sin(angle) * radius
            };
            walkTo(mob, xz[0], xz[1], anchor, 0.7);
            return;
        }
        mob.getNavigation().stop();
        lookAround(mob, anchor, now, hash);
    }
    private void lookAround(Mob mob, Vec3 focus, long now, long hash) {
        double angle = now / 12.0 + hash * 0.01;
        mob.getLookControl().setLookAt(
                mob.getX() + Math.cos(angle) * 6,
                mob.getY() + 1.5,
                mob.getZ() + Math.sin(angle) * 6);
        if (roleLookAtAnchor(hash, now)) {
            mob.getLookControl().setLookAt(focus.x, focus.y + 1.5, focus.z);
        }
    }
    private static boolean roleLookAtAnchor(long hash, long now) {
        return Math.floorMod(hash + now, 40L) < 8L;
    }
    private void walkTo(Mob mob, double x, double z, Vec3 look, double speed) {
        BlockPos column = BlockPos.containing(x, mob.getY(), z);
        if (restricted.test(column)) {
            mob.getNavigation().stop();
            return;
        }
        if (!loadedBox(column)) {
            return;
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        mob.getNavigation().moveTo(x, ground, z, speed);
        mob.getLookControl().setLookAt(look.x, look.y + 1.5, look.z);
    }
    public static Optional<Identity> identity(Entity entity) {
        CompoundTag data = entity.getPersistentData();
        if (!data.hasUUID("sim_session") || !data.hasUUID("sim_group") || !data.hasUUID("sim_member")) return Optional.empty();
        return Optional.of(new Identity(data.getUUID("sim_session"), data.getUUID("sim_group"),
                data.getUUID("sim_member"), data.getInt("sim_generation")));
    }
    private static Vec3 vec(Position pos) { return new Vec3(pos.x(), pos.y(), pos.z()); }
}
