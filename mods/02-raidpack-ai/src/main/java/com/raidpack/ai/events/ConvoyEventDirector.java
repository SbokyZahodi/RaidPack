package com.raidpack.ai.events;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.ai.NpcLootTable;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.RankedNpcEquipment;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.extraction.RaidSafeZoneGuard;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.SyncMapMarkersPacket;
import com.raidpack.pda.QuestLocation;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.Position;
import com.raidpack.world.RaidEncounterChunks;
import com.raidpack.world.RaidTier;
import com.raidpack.world.StandingSurface;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Server director for the mercenary convoy interception event ({@link RaidEventRules.Channel#CONVOY}).
 *
 * <p>The five-man squad marches virtually across the raid boundary along a route from
 * {@link ConvoyEventRules}, materializing when a player closes within 192 blocks and
 * returning to virtual state once all players retreat beyond 288 blocks and combat calms.
 * The carrier holds a sealed artefact case that drops with his corpse on death.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ConvoyEventDirector {
    public static final String TAG = "project_y_convoy_event";
    private static final String SESSION = "project_y_convoy_session";
    private static final String CASE_ID_KEY = "project_y_convoy_case";
    private static final String MARKER_SOURCE = "rare_event_convoy";
    private static final String UNKNOWN_STALKER = "Неизвестный сталкер";

    private static ConvoyEventDirector active;

    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private final RaidEncounterChunks chunks;
    private RaidEventRules.Schedule schedule;
    private ConvoyState convoy;
    private String lastResult = "Событий ещё не было.";

    private static final class Member {
        final SquadRank rank;
        final boolean carrier;
        final String name;
        boolean alive = true;
        float health = -1.0F;
        CompoundTag supplies;
        UUID entityId;

        Member(SquadRank rank, boolean carrier, String name) {
            this.rank = rank;
            this.carrier = carrier;
            this.name = name;
        }
    }

    private static final class ConvoyState {
        final long started;
        final ConvoyEventRules.Route route;
        final ConvoyEventRules.March march;
        final List<Member> members;
        final UUID caseId;
        final ItemStack sealedCase;
        boolean materialized;
        boolean carrierDead;
        boolean caseTaken;
        boolean markerLive;
        Vec3 carrierDeathPos;
        long lastMarkerTick;
        long nextMaterializeAttempt;
        long calmSinceTick = -1L;
        long lastHurtTick = -1L;
        double stuckCheckX;
        double stuckCheckZ;
        long stuckCheckTick;

        ConvoyState(long started, ConvoyEventRules.Route route, List<Member> members,
                    UUID caseId, ItemStack sealedCase) {
            this.started = started;
            this.route = route;
            this.march = new ConvoyEventRules.March(route);
            this.members = members;
            this.caseId = caseId;
            this.sealedCase = sealedCase;
            this.stuckCheckX = march.x();
            this.stuckCheckZ = march.z();
            this.stuckCheckTick = started;
        }

        Member carrier() {
            for (Member member : members) {
                if (member.carrier) return member;
            }
            return null;
        }

        Member byEntity(UUID id) {
            if (id == null) return null;
            for (Member member : members) {
                if (id.equals(member.entityId)) return member;
            }
            return null;
        }

        boolean ownsEntity(UUID id) {
            return byEntity(id) != null;
        }
    }

    private ConvoyEventDirector(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        this.level = player.serverLevel();
        this.owner = player.getUUID();
        this.session = session;
        this.adapter = adapter;
        this.placement = new RaidEventPlacement(level, adapter, false);
        this.chunks = new RaidEncounterChunks(level);
        this.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.CONVOY, now(),
                () -> level.random.nextInt(10_000));
    }

    public static void begin(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        finish();
        active = new ConvoyEventDirector(player, session, adapter);
    }

    public static void onRaidStarted(ServerPlayer player) {
        if (active == null || !active.owner.equals(player.getUUID())) return;
        active.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.CONVOY, active.now(),
                () -> active.level.random.nextInt(10_000));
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

    public static boolean spawnNow(ServerPlayer player) {
        return active != null && active.owner.equals(player.getUUID())
                && AgropromRaid.isActive(player) && active.spawn(player);
    }

    public static String statusLine() {
        return active == null ? null : active.status();
    }

    public static String lastError() {
        return active == null ? "нет активного рейда" : active.lastResult;
    }

    public static void onCaseOpened(ServerPlayer player, ItemStack stack) {
        ConvoyEventDirector current = active;
        if (current == null || current.convoy == null || player == null
                || !current.owner.equals(player.getUUID())) return;
        if (current.convoy.caseId != null && matchesConvoyCase(stack, current.convoy.caseId.toString())) {
            current.convoy.caseTaken = true;
            current.clearMarker();
        }
    }

    private long now() {
        return level.getServer().overworld().getGameTime();
    }

    private ServerPlayer ownerPlayer() {
        return level.getServer() == null ? null : level.getServer().getPlayerList().getPlayer(owner);
    }

    private void update(ServerPlayer player) {
        if (!AgropromRaid.isActive(player) || player.serverLevel() != level || !player.isAlive()) {
            finish();
            return;
        }
        long currentTick = now();
        if (currentTick % 20 != 0) return;

        if (convoy == null) {
            schedule.check(currentTick, RaidEventSavedData.get(level).nextAllowed(RaidEventRules.Channel.CONVOY),
                    CombatAwareness.holding(), () -> level.random.nextInt(10_000))
                    .ifPresent(ignored -> spawn(player));
            return;
        }

        ConvoyState state = convoy;
        if (state.caseTaken) {
            if (!anyEntityNearPlayer(state, 64.0D)) {
                cleanup();
            }
            return;
        }

        if (state.carrierDead) {
            if (carriesConvoyCase(player, state.caseId)) {
                state.caseTaken = true;
                clearMarker();
            }
            return;
        }

        if (!state.materialized) {
            state.march.advance(20, CombatAwareness.holding());
            if (state.march.arrived()) {
                radio(player, ConvoyEventRules.lostRadioComponent(state.route.to()).getString());
                cleanup();
                return;
            }
            if (currentTick - state.lastMarkerTick >= ConvoyEventRules.MARKER_REFRESH_TICKS) {
                publishMarker(state.march.x(), state.march.z(), "");
            }
            if (!CombatAwareness.holding()
                    && currentTick >= state.nextMaterializeAttempt
                    && nearestPlayerHorizontalDistance(state.march.x(), state.march.z())
                    <= ConvoyEventRules.MATERIALIZE_DISTANCE) {
                state.nextMaterializeAttempt = currentTick + ConvoyEventRules.MATERIALIZE_RETRY_TICKS;
                materialize(state);
            }
            return;
        }

        // Physical phase: keep members out of safe zones, track carrier, steer squad, handle stuck & dematerialization.
        keepOutOfSafeZones(state);
        Member carrierMember = state.carrier();
        AutoGunOperator carrierEntity = carrierMember == null ? null : livingOperator(carrierMember.entityId);
        if (carrierEntity == null) {
            // Carrier vanished unexpectedly without death event: keep virtual position safe or resolve.
            if (carrierMember != null && !carrierMember.alive) {
                state.carrierDead = true;
                return;
            }
            dematerialize(state);
            return;
        }

        state.march.follow(carrierEntity.getX(), carrierEntity.getZ(), 20);
        if (state.march.arrived()) {
            radio(player, ConvoyEventRules.lostRadioComponent(state.route.to()).getString());
            cleanup();
            return;
        }

        if (currentTick - state.lastMarkerTick >= ConvoyEventRules.MARKER_REFRESH_TICKS) {
            publishMarker(carrierEntity.getX(), carrierEntity.getZ(), "");
        }

        if (!CombatAwareness.holding()) {
            steerSquad(state, carrierEntity, currentTick);
        }

        double playerDist = nearestPlayerHorizontalDistance(carrierEntity.getX(), carrierEntity.getZ());
        boolean inCombat = anyMemberInCombat(state)
                || (state.lastHurtTick >= 0 && currentTick - state.lastHurtTick < ConvoyEventRules.CALM_AFTER_HURT_TICKS);
        if (playerDist > ConvoyEventRules.DEMATERIALIZE_DISTANCE && !inCombat) {
            if (state.calmSinceTick < 0) {
                state.calmSinceTick = currentTick;
            } else if (currentTick - state.calmSinceTick >= ConvoyEventRules.CALM_TICKS) {
                dematerialize(state);
            }
        } else {
            state.calmSinceTick = -1L;
        }
    }

    private boolean spawn(ServerPlayer player) {
        if (convoy != null || schedule.used() || CombatAwareness.holding()) {
            return false;
        }
        var location = AgropromRaid.location(player);
        ZoneRegion boundary = ZoneRegionStore.get(level).find(location.boundaryId()).orElse(null);
        if (boundary == null) {
            lastResult = Component.translatable("g4.event.result_convoy_no_place").getString();
            return false;
        }
        ConvoyEventRules.Box box = new ConvoyEventRules.Box(
                boundary.min().getX(), boundary.max().getX(),
                boundary.min().getZ(), boundary.max().getZ());
        List<ConvoyEventRules.Spot> players = level.players().stream()
                .filter(p -> !p.isSpectator())
                .map(p -> new ConvoyEventRules.Spot(p.getX(), p.getZ()))
                .toList();
        String dimension = level.dimension().location().toString();
        List<ZoneRegion> protectedZones = protectedZones(level, dimension);
        ConvoyEventRules.Route route = ConvoyEventRules.route(box, new Random(level.random.nextLong()), players,
                point -> isProtectedRoutePoint(protectedZones, dimension, point));
        if (route == null) {
            lastResult = Component.translatable("g4.event.result_convoy_no_place").getString();
            return false;
        }

        int locationLevel = QuestLocation.fromId(location.id()).level();
        RaidTier raidTier = AnomalousEventRules.unstableRaidTier(location);
        ItemStack sealedCase = AnomalousContainerItem.sealedConvoy(level, raidTier);
        if (sealedCase.isEmpty()) {
            lastResult = Component.translatable("g4.event.result_convoy_error", "empty_case").getString();
            return false;
        }
        UUID caseId = UUID.randomUUID();
        sealedCase.getOrCreateTag().putString(CASE_ID_KEY, caseId.toString());

        List<Member> members = new ArrayList<>(ConvoyEventRules.SQUAD_SIZE);
        members.add(new Member(ConvoyEventRules.carrierRank(), true, "Наёмник-носитель"));
        for (SquadRank rank : ConvoyEventRules.escortRanks(locationLevel)) {
            members.add(new Member(rank, false, Faction.MERCENARY.memberTitle()));
        }

        convoy = new ConvoyState(now(), route, members, caseId, sealedCase);
        schedule.spawned();
        RaidEventSavedData.get(level).started(RaidEventRules.Channel.CONVOY, now());

        String text = ConvoyEventRules.startRadioComponent(route.from(), route.to()).getString();
        radio(player, text);
        publishMarker(route.start().x(), route.start().z(), text);
        lastResult = "CONVOY " + route.from() + "->" + route.to();
        LogUtils.getLogger().info("[Rare event] CONVOY {} -> {} session={}", route.from(), route.to(), session);
        return true;
    }

    private void materialize(ConvoyState state) {
        int cx = (int) Math.floor(state.march.x());
        int cz = (int) Math.floor(state.march.z());
        if (!level.hasChunk(cx >> 4, cz >> 4)) return;

        Vec3 anchor = findSurface(state.march.x(), state.march.z());
        if (anchor == null) return;

        double[][] offsets = {{0, 0}, {-3.5, -3.0}, {3.5, -3.0}, {-3.5, 3.5}, {3.5, 3.5}};
        List<AutoGunOperator> spawned = new ArrayList<>();
        List<Member> spawnedMembers = new ArrayList<>();
        try {
            int slotIndex = 0;
            for (Member member : state.members) {
                if (!member.alive) continue;
                double[] off = offsets[Math.min(slotIndex++, offsets.length - 1)];
                Vec3 spot = findSurface(anchor.x + off[0], anchor.z + off[1]);
                if (spot == null) spot = anchor;

                AutoGunOperator npc = AutoGunOperator.create(level,
                        NpcFactions.template(member.rank.templateId(), Faction.MERCENARY));
                if (npc.getTemplate() == null) {
                    throw new IllegalStateException("Missing convoy loadout " + member.rank);
                }
                npc.moveTo(spot.x, spot.y, spot.z, level.random.nextFloat() * 360.0F, 0.0F);
                TaczSimulationAdapter.applyRaidHealth(npc);
                if (member.health > 0.0F) {
                    npc.setHealth(Math.min(npc.getMaxHealth(), member.health));
                }
                FactionMembership.assign(npc, Faction.MERCENARY);
                RankedNpcEquipment.equip(npc, member.rank, Faction.MERCENARY, level);
                npc.getPersistentData().putString(NpcNames.RANK_KEY, member.rank.name());
                npc.getPersistentData().putString("project_y_squad_id", session + "_convoy");
                npc.setPersistenceRequired();
                npc.setCanPickUpLoot(false);
                for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0.0F);
                npc.setCustomName(Component.literal(member.name));
                npc.setCustomNameVisible(false);

                if (member.supplies == null) {
                    SimpleContainer loot = new SimpleContainer(NpcSupplies.SLOTS);
                    NpcLootTable.fill(loot, npc, member.rank, Faction.MERCENARY, level);
                    if (member.carrier) {
                        placeInFirstEmpty(loot, state.sealedCase.copy());
                    }
                    member.supplies = NpcSupplies.prepare(npc, member.rank.templateId(), Faction.MERCENARY, loot);
                }
                npc.getPersistentData().put(NpcSupplies.KEY, member.supplies.copy());
                npc.addTag(TAG);
                npc.getPersistentData().putUUID(SESSION, session);
                member.entityId = npc.getUUID();

                if (!level.addFreshEntity(npc)) {
                    member.entityId = null;
                    npc.discard();
                    throw new IllegalStateException("Failed to add convoy member");
                }
                spawned.add(npc);
                spawnedMembers.add(member);
            }
            state.materialized = true;
            state.calmSinceTick = -1L;
            state.stuckCheckX = anchor.x;
            state.stuckCheckZ = anchor.z;
            state.stuckCheckTick = now();
        } catch (RuntimeException error) {
            for (int i = 0; i < spawned.size(); i++) {
                adapter.remove(spawned.get(i).getUUID());
                spawnedMembers.get(i).entityId = null;
            }
            LogUtils.getLogger().warn("[Convoy] Materialization rolled back session={}", session, error);
        }
    }

    private void dematerialize(ConvoyState state) {
        for (Member member : state.members) {
            if (member.entityId == null) continue;
            AutoGunOperator npc = livingOperator(member.entityId);
            if (npc != null) {
                member.health = npc.getHealth();
                if (npc.getPersistentData().contains(NpcSupplies.KEY)) {
                    member.supplies = npc.getPersistentData().getCompound(NpcSupplies.KEY).copy();
                }
            }
            adapter.remove(member.entityId);
            member.entityId = null;
        }
        state.materialized = false;
        state.calmSinceTick = -1L;
    }

    private void steerSquad(ConvoyState state, AutoGunOperator carrier, long currentTick) {
        if (state.march.resting()) {
            state.stuckCheckX = carrier.getX();
            state.stuckCheckZ = carrier.getZ();
            state.stuckCheckTick = currentTick;
            return;
        }
        if (carrier.getTarget() == null) {
            double moved = Math.hypot(carrier.getX() - state.stuckCheckX, carrier.getZ() - state.stuckCheckZ);
            if (moved >= ConvoyEventRules.STUCK_DISTANCE) {
                state.stuckCheckX = carrier.getX();
                state.stuckCheckZ = carrier.getZ();
                state.stuckCheckTick = currentTick;
            } else if (currentTick - state.stuckCheckTick >= ConvoyEventRules.STUCK_TICKS) {
                state.march.skip();
                state.stuckCheckX = carrier.getX();
                state.stuckCheckZ = carrier.getZ();
                state.stuckCheckTick = currentTick;
            }
            ConvoyEventRules.Point goal = state.march.targetPoint();
            double goalY = surfaceY(goal.x(), goal.z(), carrier.getY());
            adapter.move(carrier.getUUID(), new Position(goal.x(), goalY, goal.z()));
        } else {
            state.stuckCheckX = carrier.getX();
            state.stuckCheckZ = carrier.getZ();
            state.stuckCheckTick = currentTick;
        }

        double[][] escortOffsets = {{-3.5, -3.0}, {3.5, -3.0}, {-3.5, 3.5}, {3.5, 3.5}};
        int idx = 0;
        for (Member member : state.members) {
            if (member.carrier || !member.alive || member.entityId == null) continue;
            AutoGunOperator escort = livingOperator(member.entityId);
            if (escort == null || escort.getTarget() != null) continue;
            double[] off = escortOffsets[Math.min(idx++, escortOffsets.length - 1)];
            double tx = carrier.getX() + off[0];
            double tz = carrier.getZ() + off[1];
            double ty = surfaceY(tx, tz, carrier.getY());
            adapter.move(escort.getUUID(), new Position(tx, ty, tz));
        }
    }

    private Vec3 findSurface(double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        var found = StandingSurface.find(level, x, y, z, 0.8D, 3).position();
        if (found == null) return null;
        BlockPos pos = BlockPos.containing(found.x(), found.y(), found.z());
        if (!placement.allowed(pos, false)) return null;
        return new Vec3(found.x(), found.y(), found.z());
    }

    private static List<ZoneRegion> protectedZones(ServerLevel level, String dimension) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if ((region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction"))
                    && region.dimensionId().equals(dimension)) {
                result.add(region);
            }
        }
        return result;
    }

    private static boolean isProtectedRoutePoint(List<ZoneRegion> zones, String dimension, ConvoyEventRules.Point point) {
        for (ZoneRegion zone : zones) {
            double margin = zone.type().equalsIgnoreCase("safe")
                    ? ConvoyEventRules.SAFE_ZONE_MARGIN
                    : ConvoyEventRules.EXTRACTION_MARGIN;
            if (zone.horizontalDistanceWithin(dimension, point.x(), point.z(), margin) <= margin) {
                return true;
            }
        }
        return false;
    }

    private ZoneRegion containingSafeZone(String dimension, BlockPos pos) {
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equalsIgnoreCase("safe") && region.containsHorizontal(dimension, pos)) {
                return region;
            }
        }
        return null;
    }

    private void keepOutOfSafeZones(ConvoyState state) {
        String dimension = level.dimension().location().toString();
        for (Member member : state.members) {
            if (!member.alive || member.entityId == null) continue;
            AutoGunOperator npc = livingOperator(member.entityId);
            if (npc == null) continue;
            BlockPos feet = npc.blockPosition();
            ZoneRegion safe = containingSafeZone(dimension, feet);
            if (safe == null) continue;
            BlockPos outside = RaidSafeZoneGuard.nearestOutside(safe, dimension, feet);
            int pushX = Integer.compare(outside.getX(), feet.getX());
            int pushZ = Integer.compare(outside.getZ(), feet.getZ());
            BlockPos cleared = outside.offset(pushX * 2, 0, pushZ * 2);
            if (containingSafeZone(dimension, cleared) != null) {
                cleared = outside;
            }
            double tx = cleared.getX() + 0.5D;
            double tz = cleared.getZ() + 0.5D;
            double ty = surfaceY(tx, tz, npc.getY());
            var surface = StandingSurface.find(level, tx, ty, tz, npc.getBbWidth(), npc.getBbHeight()).position();
            double finalX = surface != null ? surface.x() : tx;
            double finalY = surface != null ? surface.y() : ty;
            double finalZ = surface != null ? surface.z() : tz;
            npc.getNavigation().stop();
            if (npc.getTarget() != null && containingSafeZone(dimension, npc.getTarget().blockPosition()) != null) {
                npc.setTarget(null);
            }
            npc.teleportTo(finalX, finalY, finalZ);
        }
    }

    private double surfaceY(double x, double z, double fallback) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return fallback;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
    }

    private AutoGunOperator livingOperator(UUID id) {
        if (id == null) return null;
        Entity entity = level.getEntity(id);
        return entity instanceof AutoGunOperator npc && npc.isAlive() ? npc : null;
    }

    private boolean anyMemberInCombat(ConvoyState state) {
        for (Member member : state.members) {
            AutoGunOperator npc = livingOperator(member.entityId);
            if (npc != null && npc.getTarget() != null) return true;
        }
        return false;
    }

    private boolean anyEntityNearPlayer(ConvoyState state, double radius) {
        double radiusSqr = radius * radius;
        for (Member member : state.members) {
            AutoGunOperator npc = livingOperator(member.entityId);
            if (npc == null) continue;
            for (ServerPlayer player : level.players()) {
                if (!player.isSpectator() && player.distanceToSqr(npc) < radiusSqr) return true;
            }
        }
        return false;
    }

    private double nearestPlayerHorizontalDistance(double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            double dist = Math.hypot(player.getX() - x, player.getZ() - z);
            if (dist < best) best = dist;
        }
        return best;
    }

    private static void placeInFirstEmpty(SimpleContainer container, ItemStack stack) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (container.getItem(i).isEmpty()) {
                container.setItem(i, stack);
                return;
            }
        }
        container.setItem(0, stack);
    }

    private static boolean carriesConvoyCase(ServerPlayer player, UUID caseId) {
        if (caseId == null) return false;
        String target = caseId.toString();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (matchesConvoyCase(player.getInventory().getItem(i), target)) return true;
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (matchesConvoyCase(backpack.getItem(i), target)) return true;
        }
        var loadout = ProjectYWeaponLoadout.loadFor(player);
        for (int i = 0; i < loadout.getContainerSize(); i++) {
            if (matchesConvoyCase(loadout.getItem(i), target)) return true;
        }
        return false;
    }

    private static boolean matchesConvoyCase(ItemStack stack, String targetId) {
        return !stack.isEmpty() && stack.hasTag()
                && targetId.equals(stack.getTag().getString(CASE_ID_KEY));
    }

    private void publishMarker(double x, double z, String radioText) {
        ServerPlayer player = ownerPlayer();
        if (player == null || convoy == null) return;
        convoy.markerLive = true;
        convoy.lastMarkerTick = now();
        String label = Component.translatableWithFallback("g4.event.marker_convoy", "Отряд наёмников").getString();
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                "rare_event_convoy_" + convoy.started, "convoy", label,
                bx, 0, bz, 0,
                radioText.isEmpty() ? "" : UNKNOWN_STALKER, radioText);
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(MARKER_SOURCE,
                level.dimension().location().toString(), List.of(marker)));
    }

    private void clearMarker() {
        if (convoy == null || !convoy.markerLive) return;
        convoy.markerLive = false;
        ServerPlayer player = ownerPlayer();
        if (player != null) {
            ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(MARKER_SOURCE,
                    level.dimension().location().toString(), List.of()));
        }
    }

    private void radio(ServerPlayer player, String text) {
        if (player != null && !text.isBlank()) {
            ProjectYNotifications.radio(player, UNKNOWN_STALKER, text);
        }
    }

    private void cleanup() {
        chunks.close();
        if (convoy != null) {
            clearMarker();
            for (Member member : convoy.members) {
                if (member.entityId != null) {
                    adapter.remove(member.entityId);
                    member.entityId = null;
                }
            }
            convoy = null;
            if (schedule.used()) {
                schedule.completed(now(), () -> level.random.nextInt(10_000));
                RaidEventSavedData.get(level).completed(RaidEventRules.Channel.CONVOY, schedule.nextCheck());
            }
        }
    }

    private String status() {
        return "CONVOY: " + lastResult
                + " active=" + (convoy == null ? "none" : convoy.carrierDead ? "carrier_dead" : convoy.materialized ? "physical" : "virtual")
                + " used=" + schedule.used()
                + " next=" + Math.max(0, (Math.max(schedule.nextCheck(),
                        RaidEventSavedData.get(level).nextAllowed(RaidEventRules.Channel.CONVOY)) - now()) / 20) + "s";
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
        ConvoyEventDirector current = active;
        if (current == null || current.convoy == null || current.level != event.getLevel()
                || !entity.getPersistentData().hasUUID(SESSION)
                || !current.session.equals(entity.getPersistentData().getUUID(SESSION))
                || !current.convoy.ownsEntity(entity.getUUID())) {
            event.setCanceled(true);
            entity.discard();
            return;
        }
        if (entity instanceof Mob mob) {
            TaczSimulationAdapter.configureMovement(mob);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onHurt(LivingHurtEvent event) {
        ConvoyEventDirector current = active;
        if (current == null || current.convoy == null || event.getEntity().level().isClientSide) return;
        if (current.convoy.ownsEntity(event.getEntity().getUUID())) {
            current.convoy.lastHurtTick = current.now();
            current.convoy.calmSinceTick = -1L;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDeath(LivingDeathEvent event) {
        ConvoyEventDirector current = active;
        if (current == null || current.convoy == null || event.getEntity().level().isClientSide) return;
        LivingEntity entity = event.getEntity();
        Member member = current.convoy.byEntity(entity.getUUID());
        if (member == null) return;
        member.alive = false;
        member.entityId = null;
        if (member.carrier) {
            current.convoy.carrierDead = true;
            current.convoy.carrierDeathPos = entity.position();
            current.chunks.retain(entity.blockPosition());
            current.publishMarker(entity.getX(), entity.getZ(), "");
        }
    }
}
