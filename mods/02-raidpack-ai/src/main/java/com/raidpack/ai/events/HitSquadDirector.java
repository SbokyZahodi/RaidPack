package com.raidpack.ai.events;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.RankedNpcEquipment;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.item.VectorPdaItem;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.Position;
import com.raidpack.world.RaidEncounterChunks;
import com.raidpack.world.RaidSpawnSafety;
import com.raidpack.world.RaidTier;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Tier-2 location-agnostic event: a quiet mercenary hit squad of four veterans
 * arrives hunting the player. No radio, speech or markers precede it; after
 * the whole squad is killed, the last mercenary carries the client's PDA.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HitSquadDirector {
    public static final String TAG = "project_y_hit_squad_event";
    private static final String SESSION = "project_y_hit_squad_session";

    private static HitSquadDirector active;

    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final String locationId;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private final RaidEncounterChunks chunks;
    private RaidEventRules.Schedule schedule;
    private HitState state;
    private String lastResult = "Событий ещё не было.";

    private static final class HitState {
        final String locationId;
        final Vec3 anchor;
        final Set<UUID> entities = new HashSet<>();
        final Set<UUID> dead = new HashSet<>();
        boolean pdaDropped;
        Vec3 lastDeath;

        HitState(String locationId, Vec3 anchor) {
            this.locationId = locationId;
            this.anchor = anchor;
        }

        boolean allDead() {
            return !entities.isEmpty() && dead.containsAll(entities);
        }

        int aliveCount() {
            return entities.size() - dead.size();
        }
    }

    private HitSquadDirector(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        this.level = player.serverLevel();
        this.owner = player.getUUID();
        this.session = session;
        this.locationId = AgropromRaid.location(player).id();
        this.adapter = adapter;
        this.placement = new RaidEventPlacement(level, adapter, false);
        this.chunks = new RaidEncounterChunks(level);
        this.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.HIT, now(),
                () -> level.random.nextInt(10_000));
    }

    public static void begin(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        finish();
        active = new HitSquadDirector(player, session, adapter);
    }

    public static void onRaidStarted(ServerPlayer player) {
        if (active != null && active.owner.equals(player.getUUID())) {
            active.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.HIT, active.now(),
                    () -> active.level.random.nextInt(10_000));
        }
    }

    public static void tick(ServerPlayer player) {
        if (active != null && active.owner.equals(player.getUUID())) {
            active.update(player);
        }
    }

    public static void finish() {
        if (active != null) {
            active.cleanup();
            active = null;
        }
    }

    public static String statusLine() {
        if (active == null) return null;
        HitState current = active.state;
        String detail = current == null
                ? (active.schedule.used() ? "cleared" : "waiting")
                : "hunting(" + current.aliveCount() + ")";
        return "HIT: " + active.lastResult + " active=" + detail + " used=" + active.schedule.used();
    }

    public static String lastResult() {
        return active == null ? "нет активного рейда" : active.lastResult;
    }

    public static String lastError() {
        return lastResult();
    }

    /** Administrative command entry point; tier and safe placement rules still apply. */
    public static boolean spawnNow(ServerPlayer player) {
        HitSquadDirector current = active;
        if (current == null || player == null || !current.owner.equals(player.getUUID())
                || player.serverLevel() != current.level || !AgropromRaid.isActive(player)) {
            return false;
        }
        if (current.state != null) {
            current.lastResult = "Облава уже активна.";
            return false;
        }
        return current.spawn(player);
    }

    private void update(ServerPlayer player) {
        if (!AgropromRaid.isActive(player) || player.serverLevel() != level || !player.isAlive()) {
            finish();
            return;
        }
        if (now() % 20 != 0) {
            return;
        }
        HitState current = state;
        if (current == null) {
            schedule.check(now(), 0L, CombatAwareness.holding(), () -> level.random.nextInt(10_000))
                    .ifPresent(kind -> spawn(player));
            return;
        }
        if (current.allDead()) {
            if (!current.pdaDropped) {
                dropPda(current, current.lastDeath);
                if (!current.pdaDropped) return;
            }
            lastResult = "HIT cleared " + coordinates(current.anchor);
            LogUtils.getLogger().info("[Hit squad] Cleared at {} session={}",
                    current.anchor, session);
            cleanup();
            return;
        }
        hunt(player, current);
    }

    private void hunt(ServerPlayer player, HitState current) {
        for (UUID id : current.entities) {
            if (current.dead.contains(id)) continue;
            Entity entity = level.getEntity(id);
            if (!(entity instanceof AutoGunOperator npc) || !npc.isAlive()) continue;
            if (npc.getTarget() != player) {
                NpcCombatGoals.noticeThreat(npc, player, ThreatSelectionRules.Signal.DIRECT_HIT, player.position());
                npc.setTarget(player);
            }
            if (npc.getNavigation().isDone() || now() % 40 == 0) {
                npc.getNavigation().moveTo(player, 1.2D);
            }
        }
    }

    private boolean spawn(ServerPlayer player) {
        if (state != null) {
            lastResult = "Облава уже активна.";
            return false;
        }
        if (!HitSquadRules.eligible(RaidTier.ratingTier(locationId))) {
            lastResult = "Облава доступна только на локациях Тир-2.";
            return false;
        }
        Vec3 anchor = pickAnchor(player);
        if (anchor == null) {
            lastResult = "Не найдено безопасное загруженное место для облавы.";
            return false;
        }
        List<Vec3> posts = pickPosts(anchor, HitSquadRules.SQUAD_SIZE);
        if (posts.size() < HitSquadRules.SQUAD_SIZE) {
            lastResult = "Не найдено безопасное загруженное место для облавы.";
            return false;
        }
        HitState created = new HitState(locationId, anchor);
        // Entity join events fire inside addFreshEntity; state must already be visible for validation.
        state = created;
        String squadId = session + "_hit";
        List<UUID> added = new ArrayList<>();
        for (Vec3 post : posts) {
            AutoGunOperator hunter = createHunter(post, HitSquadRules.SQUAD_RANK, squadId);
            if (hunter == null) continue;
            if (!level.noCollision(hunter) || !addEntity(hunter, created)) {
                hunter.discard();
                continue;
            }
            added.add(hunter.getUUID());
        }
        if (added.size() < HitSquadRules.SQUAD_SIZE) {
            for (UUID id : added) adapter.remove(id);
            created.entities.clear();
            state = null;
            lastResult = "Не удалось разместить отряд облавы.";
            return false;
        }
        chunks.retain(BlockPos.containing(anchor));
        schedule.spawned();
        lastResult = "HIT " + coordinates(anchor);
        LogUtils.getLogger().info("[Hit squad] Spawned {} veterans on location={} at {} session={}",
                added.size(), locationId, anchor, session);
        return true;
    }

    private AutoGunOperator createHunter(Vec3 point, SquadRank rank, String squadId) {
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(rank.templateId(), Faction.MERCENARY));
        if (npc == null || npc.getTemplate() == null) {
            return null;
        }
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360.0F, 0.0F);
        TaczSimulationAdapter.applyRaidHealth(npc);
        FactionMembership.assign(npc, Faction.MERCENARY);
        RankedNpcEquipment.equip(npc, rank, Faction.MERCENARY, level);
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString("project_y_squad_id", squadId);
        npc.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.prepare(npc, rank.templateId(), Faction.MERCENARY, level));
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            npc.setDropChance(slot, 0.0F);
        }
        npc.setCustomName(Component.literal(Faction.MERCENARY.memberTitle()));
        npc.setCustomNameVisible(false);
        return npc;
    }

    private boolean addEntity(Entity entity, HitState current) {
        entity.addTag(TAG);
        entity.getPersistentData().putUUID(SESSION, session);
        current.entities.add(entity.getUUID());
        if (level.addFreshEntity(entity)) {
            return true;
        }
        current.entities.remove(entity.getUUID());
        return false;
    }

    private Vec3 pickAnchor(ServerPlayer player) {
        String dimension = level.dimension().location().toString();
        double[][] bands = {
                {HitSquadRules.MIN_SPAWN_DISTANCE, HitSquadRules.MAX_SPAWN_DISTANCE},
                {HitSquadRules.FALLBACK_MIN_DISTANCE, HitSquadRules.FALLBACK_MAX_DISTANCE}
        };
        for (double[] band : bands) {
            double minDist = band[0];
            double maxDist = band[1];
            double minDistSqr = minDist * minDist;
            for (int attempt = 0; attempt < HitSquadRules.MAX_SPAWN_ATTEMPTS; attempt++) {
                double angle = level.random.nextDouble() * Math.PI * 2.0D;
                double dist = minDist + level.random.nextDouble() * (maxDist - minDist);
                double x = player.getX() + Math.cos(angle) * dist;
                double z = player.getZ() + Math.sin(angle) * dist;
                Vec3 candidate = placement.ground(x, z, false);
                if (candidate == null) continue;
                BlockPos pos = BlockPos.containing(candidate);
                if (RaidSpawnSafety.protectedSpawn(level, pos)) continue;
                if (isProtectedRegion(dimension, pos)) continue;
                if (level.players().stream().filter(p -> !p.isSpectator())
                        .anyMatch(p -> horizontalDistSqr(p.getX(), p.getZ(), candidate.x, candidate.z) < minDistSqr)) {
                    continue;
                }
                List<Vec3> posts = pickPosts(candidate, HitSquadRules.SQUAD_SIZE);
                if (posts.size() >= HitSquadRules.SQUAD_SIZE) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private List<Vec3> pickPosts(Vec3 anchor, int targetCount) {
        List<Vec3> posts = new ArrayList<>(targetCount);
        String dimension = level.dimension().location().toString();
        double baseAngle = level.random.nextDouble() * Math.PI * 2.0D;
        double minSepSqr = HitSquadRules.MIN_POST_SEPARATION * HitSquadRules.MIN_POST_SEPARATION;
        for (int attempt = 0; attempt < HitSquadRules.MAX_POST_ATTEMPTS && posts.size() < targetCount; attempt++) {
            double angle = baseAngle + attempt * (Math.PI * 2.0D / Math.max(targetCount, 4))
                    + (level.random.nextDouble() - 0.5D) * 0.45D;
            double radius = HitSquadRules.HOLD_RADIUS_MIN
                    + level.random.nextDouble() * (HitSquadRules.HOLD_RADIUS_MAX - HitSquadRules.HOLD_RADIUS_MIN);
            Vec3 point = placement.ground(anchor.x + Math.cos(angle) * radius,
                    anchor.z + Math.sin(angle) * radius, false);
            if (point == null || Math.abs(point.y - anchor.y) > 4.0D) continue;
            BlockPos pos = BlockPos.containing(point);
            if (RaidSpawnSafety.protectedSpawn(level, pos) || isProtectedRegion(dimension, pos)) continue;
            if (posts.stream().anyMatch(other -> other.distanceToSqr(point) < minSepSqr)) continue;
            posts.add(point);
        }
        return posts;
    }

    private boolean isProtectedRegion(String dimension, BlockPos pos) {
        return ZoneRegionStore.get(level).all().stream().anyMatch(region ->
                (region.type().equals("extraction") || region.type().equals("safe")
                        || region.type().startsWith("anomaly"))
                        && region.containsHorizontal(dimension, pos));
    }

    private void dropPda(HitState current, Vec3 position) {
        if (current.pdaDropped) return;
        if (!HitSquadRules.eligible(RaidTier.ratingTier(current.locationId))) {
            current.pdaDropped = true;
            return;
        }
        ItemStack stack = VectorPdaItem.create(current.locationId);
        Vec3 at = (position == null ? current.anchor : position).add(0.0D, 0.55D, 0.0D);
        ItemEntity drop = new ItemEntity(level, at.x, at.y, at.z, stack);
        drop.setDefaultPickUpDelay();
        drop.setUnlimitedLifetime();
        drop.setDeltaMovement(Vec3.ZERO);
        if (level.addFreshEntity(drop)) {
            current.pdaDropped = true;
            LogUtils.getLogger().info("[Hit squad] Dropped Vector PDA at {} location={} session={}",
                    at, current.locationId, session);
        } else {
            LogUtils.getLogger().warn("[Hit squad] Failed to drop Vector PDA at {} session={}", at, session);
        }
    }

    private void cleanup() {
        chunks.close();
        if (state != null) {
            for (UUID id : state.entities) {
                adapter.remove(id);
            }
            state = null;
        }
    }

    private long now() {
        return level.getServer().overworld().getGameTime();
    }

    private static double horizontalDistSqr(double x1, double z1, double x2, double z2) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        return dx * dx + dz * dz;
    }

    private static Position position(Vec3 vector) {
        return new Position(vector.x, vector.y, vector.z);
    }

    private static String coordinates(Vec3 vector) {
        return ProjectYQuestDirector.formatTarget(BlockPos.containing(vector));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
        HitSquadDirector current = active;
        if (current == null || current.state == null || current.level != event.getLevel()
                || !entity.getPersistentData().hasUUID(SESSION)
                || !current.session.equals(entity.getPersistentData().getUUID(SESSION))
                || !current.state.entities.contains(entity.getUUID())) {
            event.setCanceled(true);
            entity.discard();
            return;
        }
        if (entity instanceof Mob mob) {
            TaczSimulationAdapter.configureMovement(mob);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onHitEntityDeath(LivingDeathEvent event) {
        HitSquadDirector current = active;
        if (current == null || current.state == null || event.getEntity().level().isClientSide) return;
        HitState state = current.state;
        UUID id = event.getEntity().getUUID();
        if (!state.entities.contains(id)) return;
        if (!state.dead.add(id)) return;
        state.lastDeath = event.getEntity().position();
        if (state.allDead()) {
            current.dropPda(state, state.lastDeath);
        }
    }
}
