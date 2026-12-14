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
import com.raidpack.discovery.RaidIntelRules;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.extraction.RaidDiscovery;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.pda.QuestLocation;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.Position;
import com.raidpack.world.RaidEncounterChunks;
import com.raidpack.world.RaidSpawnSafety;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fake-stash bandit ambush event. A discovered raid PDA disguises itself as an
 * ordinary stash lead; once read, a bandit gang lies in wait at the marked
 * spot and ambushes the player with a radio taunt as soon as they get close.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BanditAmbushDirector {
    public static final String TAG = "project_y_ambush_event";
    private static final String SESSION = "project_y_ambush_session";

    private static BanditAmbushDirector active;

    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private final RaidEncounterChunks chunks;
    private boolean used;
    private AmbushState state;
    private String lastResult = "Событий ещё не было.";

    public record StagedTrap(String cacheId, BlockPos anchor, int areaX, int areaZ) {}

    private static final class AmbushState {
        final String cacheId;
        final Vec3 anchor;
        final int areaX;
        final int areaZ;
        final Set<UUID> entities = new HashSet<>();
        final Set<UUID> dead = new HashSet<>();
        final Map<UUID, Vec3> holds = new LinkedHashMap<>();
        boolean revealed;
        boolean materialized;
        boolean triggered;
        boolean earlyCombat;
        boolean resolved;
        long nextMaterializeAttempt;

        AmbushState(String cacheId, Vec3 anchor, int areaX, int areaZ) {
            this.cacheId = cacheId;
            this.anchor = anchor;
            this.areaX = areaX;
            this.areaZ = areaZ;
        }
    }

    private BanditAmbushDirector(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        this.level = player.serverLevel();
        this.owner = player.getUUID();
        this.session = session;
        this.adapter = adapter;
        this.placement = new RaidEventPlacement(level, adapter, false);
        this.chunks = new RaidEncounterChunks(level);
    }

    public static void begin(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        finish();
        active = new BanditAmbushDirector(player, session, adapter);
    }

    public static void onRaidStarted(ServerPlayer player) {
        // Ambush is staged on demand when a raid PDA is bound (or via admin command).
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

    public static boolean canStageFromDiscovery(ServerPlayer player) {
        return active != null
                && player != null
                && active.owner.equals(player.getUUID())
                && player.serverLevel() == active.level
                && AgropromRaid.isActive(player)
                && !active.used
                && active.state == null;
    }

    /**
     * Stages a bait stash for a freshly discovered raid PDA. Returns {@code null}
     * if no safe ambush spot can be found so {@link RaidDiscovery} falls back
     * seamlessly to a real stash.
     */
    public static StagedTrap stageFromDiscovery(ServerPlayer player, BlockPos preferredOrigin) {
        if (!canStageFromDiscovery(player)) {
            return null;
        }
        return active.stage(player, preferredOrigin);
    }

    /** Called by {@link RaidDiscovery} when the player reads the bait PDA. */
    public static void onTrapRevealed(ServerPlayer player, String cacheId) {
        BanditAmbushDirector current = active;
        if (current == null || current.state == null || player == null
                || !current.owner.equals(player.getUUID())
                || cacheId == null || !cacheId.equals(current.state.cacheId)) {
            return;
        }
        if (!current.state.revealed) {
            current.state.revealed = true;
            current.lastResult = "AMBUSH revealed " + coordinates(current.state.anchor);
            LogUtils.getLogger().info("[Bandit ambush] Bait PDA read, ambush armed at {} session={}",
                    current.state.anchor, current.session);
        }
    }

    /** Administrative command entry point: stages the ambush and hands the player the bait PDA. */
    public static boolean spawnNow(ServerPlayer player) {
        BanditAmbushDirector current = active;
        if (current == null || !current.owner.equals(player.getUUID()) || !AgropromRaid.isActive(player)) {
            return false;
        }
        if (current.used || current.state != null) {
            current.lastResult = "Засада уже создана в этом рейде.";
            return false;
        }
        StagedTrap trap = current.stage(player, player.blockPosition());
        if (trap == null) {
            current.lastResult = "Для засады бандитов не найдено безопасное загруженное место.";
            return false;
        }
        if (!RaidDiscovery.registerTrapCache(player, trap.cacheId(), trap.anchor(), trap.areaX(), trap.areaZ())) {
            current.rollbackStaged();
            current.lastResult = "Лимит тайников рейда исчерпан — нельзя добавить ложную наводку.";
            return false;
        }
        ItemStack pda = RaidDiscovery.createTrapPda(player, trap.cacheId());
        if (pda.isEmpty()) {
            current.rollbackStaged();
            current.lastResult = "Не удалось выдать ПДА с ложной наводкой.";
            return false;
        }
        give(player, pda);
        current.lastResult = "AMBUSH " + coordinates(current.state.anchor);
        return true;
    }

    public static String statusLine() {
        if (active == null) return null;
        AmbushState s = active.state;
        String detail = s == null ? "none"
                : s.resolved ? "resolved"
                : s.triggered ? "triggered"
                : s.materialized ? "waiting"
                : s.revealed ? "armed" : "staged";
        return "AMBUSH: " + active.lastResult + " active=" + detail + " used=" + active.used;
    }

    public static String lastError() {
        return active == null ? "нет активного рейда" : active.lastResult;
    }

    private StagedTrap stage(ServerPlayer player, BlockPos preferredOrigin) {
        Vec3 anchor = pickAnchor(player, preferredOrigin);
        if (anchor == null) {
            return null;
        }
        BlockPos anchorPos = BlockPos.containing(anchor);
        RaidIntelRules.SearchArea area = RaidIntelRules.searchArea(
                anchorPos.getX(), anchorPos.getZ(),
                level.random.nextDouble() * Math.PI * 2.0D,
                16 + level.random.nextInt(15));
        String cacheId = UUID.randomUUID().toString();
        this.state = new AmbushState(cacheId, anchor, area.x(), area.z());
        this.used = true;
        this.lastResult = "AMBUSH staged " + coordinates(anchor);
        LogUtils.getLogger().info("[Bandit ambush] Staged at {} area=({},{}) session={}",
                anchor, area.x(), area.z(), session);
        return new StagedTrap(cacheId, anchorPos, area.x(), area.z());
    }

    private void rollbackStaged() {
        cleanup();
        this.used = false;
    }

    private void update(ServerPlayer player) {
        if (!AgropromRaid.isActive(player) || player.serverLevel() != level || !player.isAlive()) {
            finish();
            return;
        }
        if (now() % 10 != 0) {
            return;
        }
        AmbushState current = state;
        if (current == null) {
            return;
        }
        if (current.resolved) {
            boolean anyNear = current.entities.stream()
                    .map(level::getEntity)
                    .filter(e -> e != null && e.isAlive())
                    .anyMatch(e -> player.distanceToSqr(e) < 64.0D * 64.0D);
            if (!anyNear) {
                cleanup();
            }
            return;
        }
        if (!current.revealed) {
            return;
        }
        double anchorDistSqr = horizontalDistSqr(player.getX(), player.getZ(), current.anchor.x, current.anchor.z);
        if (!current.materialized) {
            if (CombatAwareness.holding()) {
                return;
            }
            if (BanditAmbushRules.shouldMaterialize(anchorDistSqr) && now() >= current.nextMaterializeAttempt) {
                if (!materialize(player, current)) {
                    current.nextMaterializeAttempt = now() + 40;
                }
            }
            return;
        }

        List<AutoGunOperator> livingBandits = new ArrayList<>();
        double minBanditDistSqr = Double.POSITIVE_INFINITY;
        boolean anyTargetedPlayer = false;
        for (UUID id : current.entities) {
            if (current.dead.contains(id)) continue;
            Entity entity = level.getEntity(id);
            if (entity instanceof AutoGunOperator npc && npc.isAlive()) {
                livingBandits.add(npc);
                double d2 = horizontalDistSqr(player.getX(), player.getZ(), npc.getX(), npc.getZ());
                if (d2 < minBanditDistSqr) {
                    minBanditDistSqr = d2;
                }
                if (npc.getTarget() == player) {
                    anyTargetedPlayer = true;
                }
            }
        }

        if (livingBandits.isEmpty()) {
            if (!current.triggered) {
                RaidDiscovery.markTrapTriggered(player, current.cacheId);
            }
            current.resolved = true;
            lastResult = "AMBUSH cleared";
            return;
        }

        if (!current.triggered && !CombatAwareness.holding()) {
            boolean engaged = current.earlyCombat || anyTargetedPlayer;
            if (BanditAmbushRules.shouldTrigger(anchorDistSqr, minBanditDistSqr, engaged)) {
                triggerAmbush(player, current, livingBandits);
            }
        }

        if (now() % 20 == 0 && !CombatAwareness.holding()) {
            for (AutoGunOperator npc : livingBandits) {
                if (npc.getTarget() == null) {
                    if (current.triggered && horizontalDistSqr(player.getX(), player.getZ(), npc.getX(), npc.getZ()) <= 64.0D * 64.0D) {
                        NpcCombatGoals.noticeThreat(npc, player, ThreatSelectionRules.Signal.ALLY_HIT, player.position());
                        npc.getNavigation().moveTo(player, 1.1D);
                    } else {
                        Vec3 hold = current.holds.get(npc.getUUID());
                        if (hold != null) {
                            adapter.move(npc.getUUID(), position(hold));
                        }
                    }
                }
            }
        }
    }

    private void triggerAmbush(ServerPlayer player, AmbushState current, List<AutoGunOperator> livingBandits) {
        current.triggered = true;
        RaidDiscovery.markTrapTriggered(player, current.cacheId);
        ProjectYNotifications.radio(player,
                Component.translatable("g4.event.ambush.speaker"),
                Component.translatable("g4.event.ambush.radio"));
        Vec3 playerPos = player.position();
        for (AutoGunOperator npc : livingBandits) {
            NpcCombatGoals.noticeThreat(npc, player, ThreatSelectionRules.Signal.DIRECT_HIT, playerPos);
            npc.setTarget(player);
            npc.getNavigation().moveTo(player, 1.15D);
        }
        lastResult = "AMBUSH triggered " + coordinates(current.anchor);
        LogUtils.getLogger().info("[Bandit ambush] Triggered at {} bandits={} session={}",
                current.anchor, livingBandits.size(), session);
    }

    private boolean materialize(ServerPlayer player, AmbushState current) {
        BlockPos anchorPos = BlockPos.containing(current.anchor);
        if (!level.hasChunk(anchorPos.getX() >> 4, anchorPos.getZ() >> 4)) {
            return false;
        }
        List<Vec3> posts = pickBanditPosts(current.anchor, BanditAmbushRules.SQUAD_SIZE);
        if (posts.size() < BanditAmbushRules.MIN_SQUAD_SIZE) {
            return false;
        }
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        List<SquadRank> ranks = BanditAmbushRules.squadRanks(locationLevel);
        String squadId = session + "_ambush";
        List<UUID> spawnedIds = new ArrayList<>();
        for (int i = 0; i < posts.size(); i++) {
            SquadRank rank = ranks.get(Math.min(i, ranks.size() - 1));
            AutoGunOperator bandit = createBandit(posts.get(i), rank, squadId);
            if (bandit == null) continue;
            if (!level.noCollision(bandit) || !addEntity(bandit, current)) {
                bandit.discard();
                continue;
            }
            current.holds.put(bandit.getUUID(), posts.get(i));
            spawnedIds.add(bandit.getUUID());
        }
        if (spawnedIds.size() < BanditAmbushRules.MIN_SQUAD_SIZE) {
            for (UUID id : spawnedIds) {
                adapter.remove(id);
                current.entities.remove(id);
                current.holds.remove(id);
            }
            return false;
        }
        chunks.retain(anchorPos);
        current.materialized = true;
        LogUtils.getLogger().info("[Bandit ambush] Materialized {} bandits at {} session={}",
                spawnedIds.size(), current.anchor, session);
        return true;
    }

    private AutoGunOperator createBandit(Vec3 point, SquadRank rank, String squadId) {
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(rank.templateId(), Faction.BANDIT));
        if (npc == null || npc.getTemplate() == null) {
            return null;
        }
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360.0F, 0.0F);
        TaczSimulationAdapter.applyRaidHealth(npc);
        FactionMembership.assign(npc, Faction.BANDIT);
        RankedNpcEquipment.equip(npc, rank, Faction.BANDIT, level);
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString("project_y_squad_id", squadId);
        npc.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.prepare(npc, rank.templateId(), Faction.BANDIT, level));
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            npc.setDropChance(slot, 0.0F);
        }
        npc.setCustomName(Component.literal(Faction.BANDIT.memberTitle()));
        npc.setCustomNameVisible(false);
        return npc;
    }

    private boolean addEntity(Entity entity, AmbushState current) {
        entity.addTag(TAG);
        entity.getPersistentData().putUUID(SESSION, session);
        current.entities.add(entity.getUUID());
        if (level.addFreshEntity(entity)) {
            return true;
        }
        current.entities.remove(entity.getUUID());
        return false;
    }

    private Vec3 pickAnchor(ServerPlayer player, BlockPos preferredOrigin) {
        String dimension = level.dimension().location().toString();
        double[][] bands = {
                {BanditAmbushRules.MIN_SPAWN_DISTANCE, BanditAmbushRules.MAX_SPAWN_DISTANCE},
                {BanditAmbushRules.FALLBACK_MIN_DISTANCE, BanditAmbushRules.MIN_SPAWN_DISTANCE}
        };
        for (double[] band : bands) {
            double minDist = band[0];
            double maxDist = band[1];
            double minDistSqr = minDist * minDist;
            for (int attempt = 0; attempt < 48; attempt++) {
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
                List<Vec3> posts = pickBanditPosts(candidate, BanditAmbushRules.SQUAD_SIZE);
                if (posts.size() >= BanditAmbushRules.MIN_SQUAD_SIZE) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private List<Vec3> pickBanditPosts(Vec3 anchor, int targetCount) {
        List<Vec3> posts = new ArrayList<>(targetCount);
        String dimension = level.dimension().location().toString();
        double baseAngle = level.random.nextDouble() * Math.PI * 2.0D;
        double minSepSqr = BanditAmbushRules.MIN_POST_SEPARATION * BanditAmbushRules.MIN_POST_SEPARATION;
        for (int attempt = 0; attempt < 24 && posts.size() < targetCount; attempt++) {
            double angle = baseAngle + attempt * (Math.PI * 2.0D / Math.max(targetCount, 4))
                    + (level.random.nextDouble() - 0.5D) * 0.45D;
            double radius = BanditAmbushRules.HOLD_RADIUS_MIN
                    + level.random.nextDouble() * (BanditAmbushRules.HOLD_RADIUS_MAX - BanditAmbushRules.HOLD_RADIUS_MIN);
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

    private static void give(ServerPlayer player, ItemStack stack) {
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAmbushEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
        BanditAmbushDirector current = active;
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
    public static void onAmbushEntityHurt(LivingHurtEvent event) {
        BanditAmbushDirector current = active;
        if (current == null || current.state == null || event.getEntity().level().isClientSide) return;
        LivingEntity victim = event.getEntity();
        if (!current.state.entities.contains(victim.getUUID())) return;
        Entity attacker = event.getSource().getEntity();
        if (attacker instanceof ServerPlayer player && current.owner.equals(player.getUUID())) {
            current.state.earlyCombat = true;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAmbushEntityDeath(LivingDeathEvent event) {
        BanditAmbushDirector current = active;
        if (current == null || current.state == null || event.getEntity().level().isClientSide) return;
        if (current.state.entities.contains(event.getEntity().getUUID())) {
            current.state.dead.add(event.getEntity().getUUID());
        }
    }
}
