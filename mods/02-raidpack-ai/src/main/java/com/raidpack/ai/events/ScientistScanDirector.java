package com.raidpack.ai.events;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.RankedNpcEquipment;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.ambient.NpcActivity;
import com.raidpack.ai.ambient.NpcAmbient;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.anomalies.AnomalyZoneSpawner;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.content.ModificationKitContent;
import com.raidpack.content.NvgContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ItemPickupCatalog;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.WeaponLoadoutSync;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenFieldDialoguePacket;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.SyncMapMarkersPacket;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.pda.QuestLocation;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.Position;
import com.raidpack.trade.FieldDialogue;
import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.TraderTrade;
import com.raidpack.world.RaidEncounterChunks;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidSpawnSafety;
import com.raidpack.world.StandingSurface;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Dynamic raid event: a scientific expedition squad asks for help by radio and
 * presents one of three field branches (abandoned scanner, broken equipment,
 * or live scan inside an arch-anomaly due to a wounded colleague).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ScientistScanDirector {
    public static final String TAG = "project_y_scientist_event";
    private static final String SESSION = "project_y_scientist_session";
    private static final String MARKER_SOURCE = "rare_event_scientists";
    private static final ResourceLocation ID_COPPER_WIRE = new ResourceLocation(ExampleMod.MODID, "copper_wire");
    private static final ResourceLocation ID_SCREWDRIVER = new ResourceLocation(ExampleMod.MODID, "precision_screwdriver_set");
    private static final ResourceLocation SUIT_YANTAR = new ResourceLocation(ExampleMod.MODID, "legacy_armor_sc2019_25054");
    private static final ResourceLocation SUIT_KIM99M = new ResourceLocation(ExampleMod.MODID, "legacy_armor_sc2019_25055");
    private static final ResourceLocation SUIT_SEVA = new ResourceLocation(ExampleMod.MODID, "legacy_armor_seva");

    private static ScientistScanDirector active;

    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private final RaidEncounterChunks chunks;
    private RaidEventRules.Schedule schedule;
    private Encounter encounter;
    private String lastResult = "Событий ещё не было.";

    private static final class Encounter {
        final ScientistScanRules.Branch branch;
        final UUID eventId = UUID.randomUUID();
        final String leaderName;
        final Vec3 anchor;
        final ZoneRegion archZone;
        final long started;
        long expires;
        final Set<UUID> entities = new HashSet<>();
        final Set<UUID> dead = new HashSet<>();
        final Map<UUID, Vec3> holds = new LinkedHashMap<>();
        UUID leader;
        UUID wounded;
        UUID worldScanner;
        Vec3 scannerPos;
        int searchAreaX;
        int searchAreaZ;
        boolean accepted;
        boolean scannerPickedUp;
        boolean fieldScannerIssued;
        boolean backupScannerIssued;
        int scanTicks;
        boolean scanCompleted;
        boolean fieldScanActive;
        int activePulseTicks;
        boolean claimed;
        boolean expiredNotified;
        boolean markerLive;

        Encounter(ScientistScanRules.Branch branch, String leaderName, Vec3 anchor, ZoneRegion archZone, long now) {
            this.branch = branch;
            this.leaderName = leaderName;
            this.anchor = anchor;
            this.archZone = archZone;
            this.started = now;
            this.expires = now + ScientistScanRules.INITIAL_LIFETIME_TICKS;
        }
    }

    private ScientistScanDirector(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        this.level = player.serverLevel();
        this.owner = player.getUUID();
        this.session = session;
        this.adapter = adapter;
        this.placement = new RaidEventPlacement(level, adapter, false);
        this.chunks = new RaidEncounterChunks(level);
        this.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.SCIENTISTS, now(),
                () -> level.random.nextInt(10_000));
    }

    public static void begin(ServerPlayer player, UUID session, TaczSimulationAdapter adapter) {
        finish();
        active = new ScientistScanDirector(player, session, adapter);
        FieldDialogue.install(ScientistScanDirector::handleDialogueChoice);
    }

    public static void onRaidStarted(ServerPlayer player) {
        if (active != null && active.owner.equals(player.getUUID())) {
            active.schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.SCIENTISTS, active.now(),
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
        FieldDialogue.clear();
    }

    public static boolean spawnNow(ServerPlayer player, ScientistScanRules.Branch forcedBranch) {
        if (active == null || !active.owner.equals(player.getUUID()) || !AgropromRaid.isActive(player)) {
            return false;
        }
        return active.spawn(player, forcedBranch);
    }

    public static String statusLine() {
        if (active == null) return null;
        Encounter e = active.encounter;
        String detail = e == null ? "none" : (e.branch.token() + (e.claimed ? ":done" : e.accepted ? ":accepted" : ":waiting"));
        long next = Math.max(0, (active.schedule.nextCheck() - active.now()) / 20);
        return "SCIENTISTS: " + active.lastResult + " active=" + detail + " used=" + active.schedule.used() + " next=" + next + "s";
    }

    public static String lastError() {
        return active == null ? "нет активного рейда" : active.lastResult;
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
        tickHeldFieldScanner(player);
        if (now() % 20 != 0) return;
        if (encounter == null) {
            schedule.check(now(), 0, CombatAwareness.holding(), () -> level.random.nextInt(10_000))
                    .ifPresent(kind -> spawn(player, null));
            return;
        }
        Encounter event = encounter;
        if (event.claimed) {
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> player.distanceToSqr(e) < 64 * 64)) {
                cleanup();
            }
            return;
        }
        if (event.dead.contains(event.leader)) {
            clearMarker();
            removeWorldScanner(event);
            purgeEventScanners(player, event);
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> player.distanceToSqr(e) < 64 * 64)) {
                cleanup();
            }
            return;
        }
        if (now() >= event.expires) {
            clearMarker();
            removeWorldScanner(event);
            purgeEventScanners(player, event);
            if (!event.expiredNotified) {
                event.expiredNotified = true;
                if (living(event.leader) != null) {
                    radio(player, event.leaderName, tr("g4.event.scientist.expired_radio"));
                }
            }
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(e) < 64 * 64))) {
                cleanup();
            }
            return;
        }
        if (CombatAwareness.holding()) return;
        for (var hold : event.holds.entrySet()) {
            UUID id = hold.getKey();
            if (id.equals(event.wounded)) {
                if (living(id) instanceof AutoGunOperator woundedNpc) {
                    woundedNpc.getNavigation().stop();
                    if (NpcAmbient.activity(woundedNpc) != NpcActivity.SIT) {
                        NpcAmbient.set(woundedNpc, NpcActivity.SIT);
                    }
                }
                continue;
            }
            if (living(id) instanceof AutoGunOperator npc && npc.getTarget() == null) {
                Vec3 target = hold.getValue();
                if (npc.position().distanceToSqr(target) > 4.0D) {
                    adapter.move(npc.getUUID(), new Position(target.x, target.y, target.z));
                }
            }
        }
    }

    private boolean spawn(ServerPlayer player, ScientistScanRules.Branch forcedBranch) {
        if (encounter != null || schedule.used() || CombatAwareness.holding()) {
            lastResult = encounter != null ? "событие уже активно" : schedule.used() ? "лимит события на рейд исчерпан" : "идёт выброс";
            return false;
        }
        List<ZoneRegion> archZones = findArchZones(player);
        if (archZones.isEmpty()) {
            lastResult = "На этой локации нет подходящих архианомалий.";
            return false;
        }
        Collections.shuffle(archZones, new Random(level.random.nextLong()));
        ScientistScanRules.Branch branch = forcedBranch != null
                ? forcedBranch
                : ScientistScanRules.rollBranch(level.random.nextInt(3));
        String leaderName = ScientistScanRules.LEADER_NAMES.get(
                level.random.nextInt(ScientistScanRules.LEADER_NAMES.size()));

        for (int attempt = 0; attempt < 40; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double distance = 96.0D + level.random.nextDouble() * 64.0D;
            Vec3 anchor = placement.ground(player.getX() + Math.cos(angle) * distance,
                    player.getZ() + Math.sin(angle) * distance, false);
            if (anchor == null || !placement.canAppear(anchor, false)) continue;
            ZoneRegion pickedArch = pickArchZoneForAnchor(archZones, anchor);
            if (pickedArch == null) continue;

            Encounter staged = new Encounter(branch, leaderName, anchor, pickedArch, now());
            encounter = staged;
            try {
                if (!createSquadAndScene(player, staged)) {
                    cleanup();
                    continue;
                }
                schedule.spawned();
                String radioMsg = tr("g4.event.scientist.announce_radio",
                        ProjectYQuestDirector.formatTarget(BlockPos.containing(staged.anchor)));
                radio(player, staged.leaderName, radioMsg);
                publishMarker(staged, staged.anchor, 0, tr("g4.event.scientist.marker_squad"),
                        staged.leaderName, radioMsg);
                lastResult = branch.token() + " " + ProjectYQuestDirector.formatTarget(BlockPos.containing(anchor));
                LogUtils.getLogger().info("[Scientist event] {} at {} arch={} session={}",
                        branch, anchor, pickedArch.id(), session);
                return true;
            } catch (RuntimeException error) {
                cleanup();
                lastResult = "Ошибка создания события учёных: " + error.getMessage();
                LogUtils.getLogger().warn("[Scientist event] Spawn rolled back", error);
                return false;
            }
        }
        lastResult = "Не найдено безопасное загруженное место для отряда учёных.";
        return false;
    }

    private List<ZoneRegion> findArchZones(ServerPlayer player) {
        RaidLocations.Location location = AgropromRaid.location(player);
        ZoneRegionStore store = ZoneRegionStore.get(level);
        ZoneRegion boundary = store.find(location.boundaryId()).orElse(null);
        String dim = level.dimension().location().toString();
        List<ZoneRegion> arches = new ArrayList<>();
        List<ZoneRegion> fallbackZones = new ArrayList<>();
        for (ZoneRegion zone : store.all()) {
            if (!zone.dimensionId().equals(dim)) continue;
            if (boundary != null && !overlapsBoundary(zone, boundary, dim)) continue;
            if (AnomalyZoneSpawner.isArchAnomalyZone(zone.type())) {
                arches.add(zone);
            } else if (!AnomalyZoneSpawner.zoneAnomalyTypes(zone.type()).isEmpty()) {
                fallbackZones.add(zone);
            }
        }
        return arches.isEmpty() ? fallbackZones : arches;
    }

    private ZoneRegion pickArchZoneForAnchor(List<ZoneRegion> zones, Vec3 anchor) {
        String dim = level.dimension().location().toString();
        BlockPos anchorPos = BlockPos.containing(anchor);
        ZoneRegion best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (ZoneRegion zone : zones) {
            if (zone.containsHorizontal(dim, anchorPos)) continue;
            double cx = (zone.min().getX() + zone.max().getX()) * 0.5D;
            double cz = (zone.min().getZ() + zone.max().getZ()) * 0.5D;
            double dist = Math.hypot(cx - anchor.x, cz - anchor.z);
            if (dist < 28.0D) continue;
            if (dist < bestDist) {
                bestDist = dist;
                best = zone;
            }
        }
        return best;
    }

    private boolean createSquadAndScene(ServerPlayer player, Encounter event) {
        Vec3 colleagueSlot = slot(event, 2.8, 1.8);
        Vec3 escortSlot = slot(event, -2.8, 2.2);
        if (colleagueSlot == null || escortSlot == null) return false;

        AutoGunOperator leader = spawnScientist(event, event.anchor, SUIT_YANTAR, SquadRank.SKILLED, event.leaderName);
        if (leader == null) return false;
        leader.getPersistentData().putString(TraderTrade.KEY_TRADER_ID, FieldTrade.SCIENTIST + event.eventId.toString().substring(0, 12));
        FieldContactWaitGoal.install(leader);
        event.leader = leader.getUUID();

        boolean woundedBranch = event.branch == ScientistScanRules.Branch.FIELD_SCAN;
        AutoGunOperator colleague = spawnScientist(event, colleagueSlot, SUIT_KIM99M, SquadRank.NOVICE,
                tr(woundedBranch ? "g4.event.scientist.member_wounded" : "g4.event.scientist.member_colleague"));
        if (colleague == null) return false;
        if (woundedBranch) {
            colleague.setHealth(Math.max(4.0F, colleague.getMaxHealth() * ScientistScanRules.WOUNDED_HEALTH_FRACTION));
            colleague.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            NpcAmbient.set(colleague, NpcActivity.SIT);
            event.wounded = colleague.getUUID();
        }

        AutoGunOperator escort = spawnScientist(event, escortSlot, SUIT_SEVA, SquadRank.VETERAN,
                tr("g4.event.scientist.member_escort"));
        if (escort == null) return false;

        chunks.retain(BlockPos.containing(event.anchor));

        if (event.branch == ScientistScanRules.Branch.LOST_SCANNER) {
            if (!placeAbandonedScannerAndMutants(player, event)) {
                return false;
            }
        }
        return true;
    }

    private boolean placeAbandonedScannerAndMutants(ServerPlayer player, Encounter event) {
        Vec3 scannerSpot = findScannerSpotNearArch(event.archZone);
        if (scannerSpot == null) return false;

        BlockPos scannerBlock = BlockPos.containing(scannerSpot);
        chunks.retain(scannerBlock);
        AnomalousDeviceEntity device = AnomalousEventContent.DEVICE.get().create(level);
        if (device == null) return false;
        device.moveTo(scannerSpot.x, scannerSpot.y, scannerSpot.z, level.random.nextFloat() * 360.0F, 0);
        device.configure(AnomalousDeviceEntity.SCANNER);
        if (!level.noCollision(device) || !add(device, event)) return false;

        event.worldScanner = device.getUUID();
        event.scannerPos = scannerSpot;
        double offsetAngle = level.random.nextDouble() * Math.PI * 2.0D;
        double offsetDist = 5.0D + level.random.nextDouble() * 5.0D;
        event.searchAreaX = (int) Math.round(scannerSpot.x + Math.cos(offsetAngle) * offsetDist);
        event.searchAreaZ = (int) Math.round(scannerSpot.z + Math.sin(offsetAngle) * offsetDist);

        // Spawn 3 mutants prowling near the abandoned scanner to match the scientists' story.
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        int spawnedMutants = 0;
        for (int i = 0; i < 3; i++) {
            String kindId = locationLevel >= 2 ? (i == 0 ? "pseudodog" : "dog") : "dog";
            var type = MutantContent.find("mutant_" + kindId).type().get();
            for (int attempt = 0; attempt < 20; attempt++) {
                double a = level.random.nextDouble() * Math.PI * 2.0D;
                double r = 10.0D + level.random.nextDouble() * 14.0D;
                double mx = scannerSpot.x + Math.cos(a) * r;
                double mz = scannerSpot.z + Math.sin(a) * r;
                Vec3 ground = safeGroundLoadingChunk(mx, mz);
                if (ground == null) continue;
                BlockPos mp = BlockPos.containing(ground);
                if (RaidSpawnSafety.protectedSpawn(level, mp) || AnomalyManager.insideHazard(level, mp)) continue;
                MutantEntity mutant = type.create(level);
                if (mutant == null) continue;
                mutant.moveTo(ground.x, ground.y, ground.z, level.random.nextFloat() * 360.0F, 0);
                if (!level.noCollision(mutant)) continue;
                mutant.setPersistenceRequired();
                TaczSimulationAdapter.configureMovement(mutant);
                if (add(mutant, event)) {
                    spawnedMutants++;
                    break;
                }
            }
        }
        LogUtils.getLogger().info("[Scientist event] Placed abandoned scanner at {} with {} nearby mutants",
                scannerSpot, spawnedMutants);
        return true;
    }

    private Vec3 findScannerSpotNearArch(ZoneRegion zone) {
        String dim = level.dimension().location().toString();
        int minX = zone.min().getX();
        int maxX = zone.max().getX();
        int minZ = zone.min().getZ();
        int maxZ = zone.max().getZ();
        for (int attempt = 0; attempt < 48; attempt++) {
            int side = level.random.nextInt(4);
            int margin = 4 + level.random.nextInt(10);
            double x;
            double z;
            switch (side) {
                case 0 -> { x = minX - margin; z = minZ + level.random.nextDouble() * Math.max(1, maxZ - minZ); }
                case 1 -> { x = maxX + margin; z = minZ + level.random.nextDouble() * Math.max(1, maxZ - minZ); }
                case 2 -> { x = minX + level.random.nextDouble() * Math.max(1, maxX - minX); z = minZ - margin; }
                default -> { x = minX + level.random.nextDouble() * Math.max(1, maxX - minX); z = maxZ + margin; }
            }
            Vec3 ground = safeGroundLoadingChunk(x, z);
            if (ground == null) continue;
            BlockPos pos = BlockPos.containing(ground);
            if (zone.containsHorizontal(dim, pos)) continue;
            if (!adapter.insideRaid(pos) || adapter.isRestricted(pos)
                    || RaidSpawnSafety.protectedSpawn(level, pos)
                    || AnomalyManager.insideHazard(level, pos)) continue;
            return ground;
        }
        return null;
    }

    private Vec3 safeGroundLoadingChunk(double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        level.getChunk(bx >> 4, bz >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        var found = StandingSurface.find(level, x, y, z, 0.8D, 2).position();
        if (found == null) return null;
        BlockPos pos = BlockPos.containing(found.x(), found.y(), found.z());
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return null;
        return new Vec3(found.x(), found.y(), found.z());
    }

    private AutoGunOperator spawnScientist(Encounter event, Vec3 point, ResourceLocation suitId,
                                           SquadRank rank, String name) {
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(rank.templateId(), Faction.STALKER));
        if (npc.getTemplate() == null) return null;
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360.0F, 0);
        TaczSimulationAdapter.applyRaidHealth(npc);
        FactionMembership.assign(npc, Faction.STALKER);
        RankedNpcEquipment.equip(npc, rank, Faction.STALKER, level);
        Item suit = ForgeRegistries.ITEMS.getValue(suitId);
        if (suit != null) {
            npc.setItemSlot(EquipmentSlot.CHEST, new ItemStack(suit));
        }
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString("project_y_squad_id", session + "_scientists");
        npc.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.prepare(npc, rank.templateId(), Faction.STALKER, level));
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0.0F);
        npc.setCustomName(Component.literal(name));
        npc.setCustomNameVisible(false);
        if (!level.noCollision(npc) || !add(npc, event)) return null;
        event.holds.put(npc.getUUID(), point);
        return npc;
    }

    private Vec3 slot(Encounter event, double dx, double dz) {
        Vec3 point = placement.ground(event.anchor.x + dx, event.anchor.z + dz, false);
        if (point == null || Math.abs(point.y - event.anchor.y) > 4.0D || !placement.canAppear(point, false)) return null;
        return point;
    }

    private boolean add(Entity entity, Encounter event) {
        entity.addTag(TAG);
        entity.getPersistentData().putUUID(SESSION, session);
        event.entities.add(entity.getUUID());
        if (level.addFreshEntity(entity)) return true;
        event.entities.remove(entity.getUUID());
        entity.discard();
        return false;
    }

    private void removeWorldScanner(Encounter event) {
        if (event.worldScanner != null) {
            adapter.remove(event.worldScanner);
            event.entities.remove(event.worldScanner);
            event.worldScanner = null;
        }
    }

    private void cleanup() {
        chunks.close();
        if (encounter != null) {
            clearMarker();
            ServerPlayer player = ownerPlayer();
            if (player != null) {
                purgeEventScanners(player, encounter);
            }
            for (UUID id : encounter.entities) {
                adapter.remove(id);
            }
            encounter = null;
        }
    }

    private static void purgeEventScanners(ServerPlayer player, Encounter event) {
        if (player == null || event == null) return;
        Predicate<ItemStack> matcher = stack -> isMatchingScanner(stack, event, null, false);
        int count = countItems(player, matcher);
        if (count > 0) {
            consumeItems(player, matcher, count);
        }
    }

    private LivingEntity living(UUID id) {
        return id != null && level.getEntity(id) instanceof LivingEntity living && living.isAlive() ? living : null;
    }

    // ==================== World interactions ====================

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (active == null || active.encounter == null || active.level != player.serverLevel()
                || !active.owner.equals(player.getUUID())) return;
        Encounter current = active.encounter;
        UUID targetId = event.getTarget().getUUID();
        if (!current.entities.contains(targetId)) return;

        if (targetId.equals(current.leader)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            active.openLeaderDialogue(player, event.getTarget(), "root", "", false);
        } else if (targetId.equals(current.wounded)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            player.displayClientMessage(Component.translatable("g4.event.scientist.wounded_interact"), true);
        } else if (event.getTarget() instanceof AutoGunOperator) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            player.displayClientMessage(Component.translatable("g4.event.scientist.escort_interact"), true);
        }
    }

    public static void interactScanner(ServerPlayer player, AnomalousDeviceEntity device) {
        if (active == null || active.encounter == null || active.level != player.serverLevel()
                || !active.owner.equals(player.getUUID()) || !player.isAlive() || player.isSpectator()
                || !AgropromRaid.isActive(player)) return;
        Encounter event = active.encounter;
        if (event.claimed || active.now() >= event.expires
                || event.worldScanner == null || !event.worldScanner.equals(device.getUUID())) return;
        if (player.distanceToSqr(device) > 25.0D || !player.hasLineOfSight(device)) return;

        ItemStack scanner = AnomalyScannerItem.createLost(event.eventId);
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), scanner);
        if (!remainder.isEmpty()) {
            player.displayClientMessage(Component.translatable("g4.event.scientist.backpack_full"), true);
            return;
        }
        event.scannerPickedUp = true;
        active.level.playSound(null, device.getX(), device.getY() + 0.4D, device.getZ(),
                ItemPickupCatalog.sound(scanner), SoundSource.PLAYERS, 0.70F, 1.0F);
        active.removeWorldScanner(event);
        if (event.accepted) {
            active.publishMarker(event, event.anchor, 0, tr("g4.event.scientist.marker_return"),
                    event.leaderName, tr("g4.event.scientist.marker_return_note"));
        }
    }

    private void tickHeldFieldScanner(ServerPlayer player) {
        Encounter event = encounter;
        if (event == null || event.branch != ScientistScanRules.Branch.FIELD_SCAN || !event.accepted
                || event.claimed || event.scanCompleted || now() >= event.expires) {
            return;
        }
        ItemStack stack = heldFieldScanner(player, event);
        if (stack.isEmpty()) {
            if (event.fieldScanActive) {
                event.fieldScanActive = false;
                event.activePulseTicks = 0;
                resetCarriedScannerState(player, event);
            }
            return;
        }
        if (AnomalyScannerItem.isDone(stack)) {
            event.fieldScanActive = false;
            return;
        }
        String dim = level.dimension().location().toString();
        BlockPos pos = player.blockPosition();
        if (!event.archZone.containsHorizontal(dim, pos)) {
            event.fieldScanActive = false;
            event.activePulseTicks = 0;
            AnomalyScannerItem.setState(stack, AnomalyScannerItem.STATE_IDLE);
            return;
        }
        if (CombatAwareness.holding()) {
            event.fieldScanActive = false;
            event.activePulseTicks = 0;
            AnomalyScannerItem.setState(stack, AnomalyScannerItem.STATE_INTERFERENCE);
            return;
        }

        if (!event.fieldScanActive) {
            event.fieldScanActive = true;
            event.activePulseTicks = 0;
            level.playSound(null, player.getX(), player.getY() + 1.2D, player.getZ(),
                    RaidEventSounds.SCANNER_LOCK.get(), SoundSource.PLAYERS, 0.38F, 1.0F);
        }

        event.scanTicks++;
        event.activePulseTicks++;
        int pct = ScientistScanRules.scanPercent(event.scanTicks);
        AnomalyScannerItem.setProgress(stack, pct);

        if (pct >= 100) {
            event.scanCompleted = true;
            event.fieldScanActive = false;
            AnomalyScannerItem.setProgress(stack, 100);
            level.playSound(null, player.getX(), player.getY() + 1.2D, player.getZ(),
                    RaidEventSounds.SCANNER_COMPLETE.get(), SoundSource.PLAYERS, 0.52F, 1.0F);
            publishMarker(event, event.anchor, 0, tr("g4.event.scientist.marker_return"),
                    event.leaderName, tr("g4.event.scientist.marker_return_note"));
            return;
        }

        AnomalyScannerItem.setState(stack, AnomalyScannerItem.STATE_SCANNING);

        if (event.activePulseTicks % 14 == 0) {
            float pitch = 0.97F + 0.08F * (pct / 100.0F);
            level.playSound(null, player.getX(), player.getY() + 1.2D, player.getZ(),
                    RaidEventSounds.SCANNER_PULSE.get(), SoundSource.PLAYERS, 0.34F, pitch);
        }
    }

    private static void resetCarriedScannerState(ServerPlayer player, Encounter event) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (isMatchingScanner(s, event, AnomalyScannerItem.MODE_FIELD_SCAN, false) && !AnomalyScannerItem.isDone(s)) {
                AnomalyScannerItem.setState(s, AnomalyScannerItem.STATE_IDLE);
            }
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack s = backpack.getItem(i);
            if (isMatchingScanner(s, event, AnomalyScannerItem.MODE_FIELD_SCAN, false) && !AnomalyScannerItem.isDone(s)) {
                AnomalyScannerItem.setState(s, AnomalyScannerItem.STATE_IDLE);
            }
        }
        var loadout = ProjectYWeaponLoadout.loadFor(player);
        for (int i = 0; i < loadout.getContainerSize(); i++) {
            ItemStack s = loadout.getItem(i);
            if (isMatchingScanner(s, event, AnomalyScannerItem.MODE_FIELD_SCAN, false) && !AnomalyScannerItem.isDone(s)) {
                AnomalyScannerItem.setState(s, AnomalyScannerItem.STATE_IDLE);
            }
        }
    }

    private static ItemStack heldFieldScanner(ServerPlayer player, Encounter event) {
        ItemStack main = player.getMainHandItem();
        if (isMatchingScanner(main, event, AnomalyScannerItem.MODE_FIELD_SCAN, false)) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        if (isMatchingScanner(off, event, AnomalyScannerItem.MODE_FIELD_SCAN, false)) {
            return off;
        }
        return ItemStack.EMPTY;
    }

    // ==================== Dialogue flow ====================

    private boolean validDialogueTarget(ServerPlayer player, Entity contact) {
        Encounter event = encounter;
        if (event == null || contact == null || !contact.isAlive() || !contact.getUUID().equals(event.leader)
                || !owner.equals(player.getUUID()) || player.serverLevel() != level || !player.isAlive()
                || !AgropromRaid.isActive(player)
                || player.distanceToSqr(contact) > TraderTrade.INTERACT_RANGE * TraderTrade.INTERACT_RANGE
                || !player.hasLineOfSight(contact)) {
            return false;
        }
        if (contact instanceof Mob mob && (mob.getTarget() != null
                || (mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200))) {
            player.displayClientMessage(Component.translatable("g4.event.scientist.in_combat"), true);
            return false;
        }
        return true;
    }

    private void openLeaderDialogue(ServerPlayer player, Entity contact, String page, String status, boolean statusDanger) {
        if (!validDialogueTarget(player, contact)) return;
        Encounter event = encounter;
        if (now() >= event.expires && !event.claimed) {
            player.displayClientMessage(Component.translatable("g4.event.scientist.too_late"), true);
            return;
        }
        if (contact instanceof Mob mob) {
            mob.getNavigation().stop();
        }
        String role = tr("g4.event.scientist.role");
        if (event.claimed) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.done_body"), "", false,
                    List.of(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_farewell"), true)));
            return;
        }

        switch (event.branch) {
            case LOST_SCANNER -> showLostScannerDialogue(player, contact, event, page, status, statusDanger);
            case BROKEN_EQUIPMENT -> showRepairDialogue(player, contact, event, page, status, statusDanger);
            case FIELD_SCAN -> showFieldScanDialogue(player, contact, event, page, status, statusDanger);
        }
    }

    private void showLostScannerDialogue(ServerPlayer player, Entity contact, Encounter event,
                                         String page, String status, boolean statusDanger) {
        String role = tr("g4.event.scientist.role");
        boolean hasScanner = carriesMatchingScanner(player, event, AnomalyScannerItem.MODE_LOST, false);

        if (hasScanner) {
            String body = event.accepted
                    ? tr("g4.event.scientist.lost.ready_body")
                    : tr("g4.event.scientist.lost.found_early_body");
            sendDialogue(player, contact, event.leaderName, role, body, status, statusDanger, List.of(
                    new FieldDialogue.Option("turnin_lost", tr("g4.event.scientist.lost.opt_turnin"), true),
                    new FieldDialogue.Option("close", tr("g4.event.scientist.opt_later"), true)
            ));
            return;
        }

        if ("details".equals(page)) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.lost.reward_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("accept", tr("g4.event.scientist.lost.opt_accept_after"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_think"), true)
                    ));
            return;
        }

        if (!event.accepted) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.lost.intro_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("accept", tr("g4.event.scientist.lost.opt_accept"), true),
                            new FieldDialogue.Option("details", tr("g4.event.scientist.lost.opt_ask_reward"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_decline"), true)
                    ));
            return;
        }

        sendDialogue(player, contact, event.leaderName, role,
                tr("g4.event.scientist.lost.reminder_body"), status, statusDanger, List.of(
                        new FieldDialogue.Option("close", tr("g4.event.scientist.opt_understood"), true)
                ));
    }

    private void showRepairDialogue(ServerPlayer player, Entity contact, Encounter event,
                                    String page, String status, boolean statusDanger) {
        String role = tr("g4.event.scientist.role");
        int wires = countItems(player, stack -> isItem(stack, ID_COPPER_WIRE));
        int screwdrivers = countItems(player, stack -> isItem(stack, ID_SCREWDRIVER));
        boolean ready = wires >= ScientistScanRules.REQUIRED_COPPER_WIRE
                && screwdrivers >= ScientistScanRules.REQUIRED_SCREWDRIVERS;
        String progressLine = status.isEmpty()
                ? tr("g4.event.scientist.repair.status_counts",
                        Math.min(wires, ScientistScanRules.REQUIRED_COPPER_WIRE), ScientistScanRules.REQUIRED_COPPER_WIRE,
                        Math.min(screwdrivers, ScientistScanRules.REQUIRED_SCREWDRIVERS), ScientistScanRules.REQUIRED_SCREWDRIVERS)
                : status;

        if ("details".equals(page)) {
            List<FieldDialogue.Option> opts = new ArrayList<>();
            if (ready) {
                opts.add(new FieldDialogue.Option("turnin_repair", tr("g4.event.scientist.repair.opt_turnin"), true));
            } else if (!event.accepted) {
                opts.add(new FieldDialogue.Option("accept", tr("g4.event.scientist.repair.opt_accept"), true));
            }
            opts.add(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_think"), true));
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.repair.reward_body"), progressLine, statusDanger, opts);
            return;
        }

        if (ready) {
            String body = event.accepted
                    ? tr("g4.event.scientist.repair.ready_body")
                    : tr("g4.event.scientist.repair.intro_body");
            List<FieldDialogue.Option> opts = new ArrayList<>();
            opts.add(new FieldDialogue.Option("turnin_repair", tr("g4.event.scientist.repair.opt_turnin"), true));
            if (!event.accepted) {
                opts.add(new FieldDialogue.Option("details", tr("g4.event.scientist.repair.opt_ask_reward"), true));
            }
            opts.add(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_later"), true));
            sendDialogue(player, contact, event.leaderName, role, body, progressLine, statusDanger, opts);
            return;
        }

        if (!event.accepted) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.repair.intro_body"), progressLine, statusDanger, List.of(
                            new FieldDialogue.Option("accept", tr("g4.event.scientist.repair.opt_accept"), true),
                            new FieldDialogue.Option("details", tr("g4.event.scientist.repair.opt_ask_reward"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_decline"), true)
                    ));
            return;
        }

        sendDialogue(player, contact, event.leaderName, role,
                tr("g4.event.scientist.repair.reminder_body"), progressLine, statusDanger, List.of(
                        new FieldDialogue.Option("close", tr("g4.event.scientist.opt_understood"), true)
                ));
    }

    private void showFieldScanDialogue(ServerPlayer player, Entity contact, Encounter event,
                                       String page, String status, boolean statusDanger) {
        String role = tr("g4.event.scientist.role");
        boolean hasDoneScanner = carriesMatchingScanner(player, event, AnomalyScannerItem.MODE_FIELD_SCAN, true);
        boolean hasAnyScanner = carriesMatchingScanner(player, event, AnomalyScannerItem.MODE_FIELD_SCAN, false);

        if (event.accepted && hasDoneScanner) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.scan.ready_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("turnin_scan", tr("g4.event.scientist.scan.opt_turnin"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_later"), true)
                    ));
            return;
        }

        if ("details".equals(page)) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.scan.how_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("accept", tr("g4.event.scientist.scan.opt_accept_after"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_think"), true)
                    ));
            return;
        }

        if (!event.accepted) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.scan.intro_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("accept", tr("g4.event.scientist.scan.opt_accept"), true),
                            new FieldDialogue.Option("details", tr("g4.event.scientist.scan.opt_ask_how"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.scan.opt_decline"), true)
                    ));
            return;
        }

        if (!hasAnyScanner && !event.backupScannerIssued) {
            sendDialogue(player, contact, event.leaderName, role,
                    tr("g4.event.scientist.scan.lost_device_body"), status, statusDanger, List.of(
                            new FieldDialogue.Option("reissue_scanner", tr("g4.event.scientist.scan.opt_reissue"), true),
                            new FieldDialogue.Option("close", tr("g4.event.scientist.opt_later"), true)
                    ));
            return;
        }

        String progressStatus = status.isEmpty()
                ? tr("g4.event.scientist.scan.status_progress", ScientistScanRules.scanPercent(event.scanTicks))
                : status;
        sendDialogue(player, contact, event.leaderName, role,
                tr("g4.event.scientist.scan.reminder_body"), progressStatus, statusDanger, List.of(
                        new FieldDialogue.Option("close", tr("g4.event.scientist.opt_understood"), true)
                ));
    }

    private static void handleDialogueChoice(ServerPlayer player, FieldDialogue.Choice choice) {
        if (active == null || active.encounter == null || !active.owner.equals(player.getUUID())) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(choice.entityId()));
            return;
        }
        Entity contact = active.level.getEntity(choice.entityId());
        if (!active.validDialogueTarget(player, contact)) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(choice.entityId()));
            return;
        }
        Encounter event = active.encounter;
        if (event.claimed || active.now() >= event.expires) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(choice.entityId()));
            return;
        }

        switch (choice.optionId()) {
            case "close" -> ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(choice.entityId()));
            case "details" -> active.openLeaderDialogue(player, contact, "details", "", false);
            case "accept" -> active.acceptTask(player, contact, event);
            case "reissue_scanner" -> active.reissueFieldScanner(player, contact, event);
            case "turnin_lost" -> active.completeLostScanner(player, contact, event);
            case "turnin_repair" -> active.completeRepair(player, contact, event);
            case "turnin_scan" -> active.completeFieldScan(player, contact, event);
            default -> ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(choice.entityId()));
        }
    }

    private void acceptTask(ServerPlayer player, Entity contact, Encounter event) {
        if (event.accepted) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
            return;
        }
        if (event.branch == ScientistScanRules.Branch.FIELD_SCAN) {
            ItemStack scanner = AnomalyScannerItem.createFieldScanner(event.eventId);
            if (event.scanTicks > 0) {
                AnomalyScannerItem.setProgress(scanner, ScientistScanRules.scanPercent(event.scanTicks));
            }
            ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), scanner);
            if (!remainder.isEmpty()) {
                openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.backpack_full"), true);
                return;
            }
            event.fieldScannerIssued = true;
            level.playSound(null, player.getX(), player.getY() + 1.0D, player.getZ(),
                    ItemPickupCatalog.sound(scanner), SoundSource.PLAYERS, 0.70F, 1.0F);
        }

        event.accepted = true;
        event.expires = Math.max(event.expires, now() + ScientistScanRules.ACCEPTED_EXTENSION_TICKS);

        switch (event.branch) {
            case LOST_SCANNER -> {
                if (event.scannerPickedUp) {
                    publishMarker(event, event.anchor, 0, tr("g4.event.scientist.marker_return"),
                            event.leaderName, tr("g4.event.scientist.marker_return_note"));
                } else {
                    publishMarker(event, new Vec3(event.searchAreaX, 0, event.searchAreaZ),
                            ScientistScanRules.LOST_SCANNER_SEARCH_RADIUS,
                            tr("g4.event.scientist.marker_lost_scanner"),
                            event.leaderName, tr("g4.event.scientist.lost.marker_note"));
                }
            }
            case BROKEN_EQUIPMENT -> publishMarker(event, event.anchor, 0,
                    tr("g4.event.scientist.marker_squad"),
                    event.leaderName, tr("g4.event.scientist.repair.marker_note"));
            case FIELD_SCAN -> {
                Vec3 archCenter = zoneCenter(event.archZone);
                int archRadius = zoneVisualRadius(event.archZone);
                publishMarker(event, archCenter, archRadius,
                        tr("g4.event.scientist.marker_arch_scan"),
                        event.leaderName, tr("g4.event.scientist.scan.marker_note"));
            }
        }
        ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
    }

    private void reissueFieldScanner(ServerPlayer player, Entity contact, Encounter event) {
        if (event.branch != ScientistScanRules.Branch.FIELD_SCAN || !event.accepted || event.backupScannerIssued) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
            return;
        }
        ItemStack scanner = AnomalyScannerItem.createFieldScanner(event.eventId);
        AnomalyScannerItem.setProgress(scanner, ScientistScanRules.scanPercent(event.scanTicks));
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), scanner);
        if (!remainder.isEmpty()) {
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.backpack_full"), true);
            return;
        }
        event.backupScannerIssued = true;
        level.playSound(null, player.getX(), player.getY() + 1.0D, player.getZ(),
                ItemPickupCatalog.sound(scanner), SoundSource.PLAYERS, 0.70F, 1.0F);
        ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
    }

    private void completeLostScanner(ServerPlayer player, Entity contact, Encounter event) {
        if (event.branch != ScientistScanRules.Branch.LOST_SCANNER || event.claimed) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
            return;
        }
        if (!consumeItems(player, stack -> isMatchingScanner(stack, event, AnomalyScannerItem.MODE_LOST, false), 1)) {
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.lost.missing_scanner"), true);
            return;
        }
        event.claimed = true;
        clearMarker();
        removeWorldScanner(event);
        give(player, new ItemStack(ModificationKitContent.KIT.get()));
        give(player, new ItemStack(NvgContent.MAKESHIFT_NVG.get()));
        sendDialogue(player, contact, event.leaderName, tr("g4.event.scientist.role"),
                tr("g4.event.scientist.lost.turnin_body"), "", false,
                List.of(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_farewell"), true)));
    }

    private void completeRepair(ServerPlayer player, Entity contact, Encounter event) {
        if (event.branch != ScientistScanRules.Branch.BROKEN_EQUIPMENT || event.claimed) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
            return;
        }
        int wires = countItems(player, stack -> isItem(stack, ID_COPPER_WIRE));
        int screwdrivers = countItems(player, stack -> isItem(stack, ID_SCREWDRIVER));
        if (wires < ScientistScanRules.REQUIRED_COPPER_WIRE
                || screwdrivers < ScientistScanRules.REQUIRED_SCREWDRIVERS) {
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.repair.missing_parts"), true);
            return;
        }
        if (!consumeItems(player, stack -> isItem(stack, ID_COPPER_WIRE), ScientistScanRules.REQUIRED_COPPER_WIRE)) {
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.repair.missing_parts"), true);
            return;
        }
        if (!consumeItems(player, stack -> isItem(stack, ID_SCREWDRIVER), ScientistScanRules.REQUIRED_SCREWDRIVERS)) {
            // Roll back wires if screwdriver vanished concurrently (defensive).
            give(player, new ItemStack(ForgeRegistries.ITEMS.getValue(ID_COPPER_WIRE), ScientistScanRules.REQUIRED_COPPER_WIRE));
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.repair.missing_parts"), true);
            return;
        }
        event.claimed = true;
        clearMarker();
        give(player, new ItemStack(ModificationKitContent.KIT.get()));
        boolean radar = ScientistScanRules.rollDetectorIsRadar(level.random.nextInt(100));
        ItemStack detector = new ItemStack(radar
                ? ArtefactDetectorContent.RADAR.get()
                : ArtefactDetectorContent.OTKLIK.get());
        give(player, detector);
        sendDialogue(player, contact, event.leaderName, tr("g4.event.scientist.role"),
                tr("g4.event.scientist.repair.turnin_body"), "", false,
                List.of(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_farewell"), true)));
    }

    private void completeFieldScan(ServerPlayer player, Entity contact, Encounter event) {
        if (event.branch != ScientistScanRules.Branch.FIELD_SCAN || event.claimed) {
            ModNetworking.sendToPlayer(player, OpenFieldDialoguePacket.close(contact.getId()));
            return;
        }
        if (!consumeItems(player, stack -> isMatchingScanner(stack, event, AnomalyScannerItem.MODE_FIELD_SCAN, true), 1)) {
            openLeaderDialogue(player, contact, "root", tr("g4.event.scientist.scan.missing_data"), true);
            return;
        }
        event.claimed = true;
        clearMarker();
        ItemStack artefact = rollHighBrightnessReward();
        if (!artefact.isEmpty()) {
            give(player, artefact);
        }
        sendDialogue(player, contact, event.leaderName, tr("g4.event.scientist.role"),
                tr("g4.event.scientist.scan.turnin_body"), "", false,
                List.of(new FieldDialogue.Option("close", tr("g4.event.scientist.opt_farewell"), true)));
    }

    private ItemStack rollHighBrightnessReward() {
        ArtefactCatalog.Entry entry = ScientistScanRules.pickRewardArtefact(
                level.random.nextInt(100), level.random.nextInt(1000));
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(ExampleMod.MODID, "artefact_" + entry.id()));
        if (!(item instanceof ArtefactItem)) {
            LogUtils.getLogger().warn("[Scientist event] Missing artefact item for {}", entry.id());
            return ItemStack.EMPTY;
        }
        int brightness = ScientistScanRules.rollHighBrightness(level.random.nextInt(100));
        return ArtefactItem.withBrightness(new ItemStack(item), brightness);
    }

    private void sendDialogue(ServerPlayer player, Entity contact, String speaker, String role,
                              String body, String status, boolean statusDanger, List<FieldDialogue.Option> options) {
        ModNetworking.sendToPlayer(player, new OpenFieldDialoguePacket(
                contact.getId(), speaker, role, body, status, statusDanger, options, false));
    }

    // ==================== Inventory helpers ====================

    private static boolean isItem(ItemStack stack, ResourceLocation id) {
        if (stack.isEmpty()) return false;
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id.equals(key);
    }

    private static boolean isMatchingScanner(ItemStack stack, Encounter event, String expectedMode, boolean requireDone) {
        if (stack.isEmpty() || !(stack.getItem() instanceof AnomalyScannerItem)) return false;
        if (!event.eventId.equals(AnomalyScannerItem.sessionOf(stack))) return false;
        if (expectedMode != null && !expectedMode.equals(AnomalyScannerItem.modeOf(stack))) return false;
        return !requireDone || AnomalyScannerItem.isDone(stack);
    }

    private static boolean carriesMatchingScanner(ServerPlayer player, Encounter event, String mode, boolean requireDone) {
        return countItems(player, stack -> isMatchingScanner(stack, event, mode, requireDone)) > 0;
    }

    private static int countItems(ServerPlayer player, Predicate<ItemStack> matcher) {
        int total = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (matcher.test(stack)) total += stack.getCount();
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (matcher.test(stack)) total += stack.getCount();
        }
        var loadout = ProjectYWeaponLoadout.loadFor(player);
        for (int i = 0; i < loadout.getContainerSize(); i++) {
            ItemStack stack = loadout.getItem(i);
            if (matcher.test(stack)) total += stack.getCount();
        }
        return total;
    }

    private static boolean consumeItems(ServerPlayer player, Predicate<ItemStack> matcher, int needed) {
        if (countItems(player, matcher) < needed) return false;
        int remaining = needed;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!matcher.test(stack)) continue;
            int take = Math.min(remaining, stack.getCount());
            stack.shrink(take);
            if (stack.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            remaining -= take;
        }
        if (remaining > 0) {
            var backpack = ProjectYBackpackInventory.of(player);
            boolean changed = false;
            for (int i = 0; i < backpack.getContainerSize() && remaining > 0; i++) {
                ItemStack stack = backpack.getItem(i);
                if (!matcher.test(stack)) continue;
                int take = Math.min(remaining, stack.getCount());
                stack.shrink(take);
                if (stack.isEmpty()) backpack.setItem(i, ItemStack.EMPTY);
                remaining -= take;
                changed = true;
            }
            if (changed) backpack.setChanged();
        }
        if (remaining > 0) {
            var loadout = ProjectYWeaponLoadout.loadFor(player);
            boolean changed = false;
            for (int i = 0; i < loadout.getContainerSize() && remaining > 0; i++) {
                ItemStack stack = loadout.getItem(i);
                if (!matcher.test(stack)) continue;
                int take = Math.min(remaining, stack.getCount());
                stack.shrink(take);
                if (stack.isEmpty()) loadout.setItem(i, ItemStack.EMPTY);
                remaining -= take;
                changed = true;
            }
            if (changed) {
                loadout.setChanged();
                WeaponLoadoutSync.syncPlayer(player);
            }
        }
        return remaining == 0;
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
        }
    }

    // ==================== Markers, lifecycle events & geometry ====================

    private void publishMarker(Encounter event, Vec3 pos, int radius, String label, String speaker, String radioText) {
        ServerPlayer player = ownerPlayer();
        if (player == null) return;
        event.markerLive = true;
        BlockPos point = BlockPos.containing(pos);
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                "rare_event_scientists_" + event.started, "scientists", label,
                point.getX(), point.getY(), point.getZ(), radius, speaker, radioText);
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(MARKER_SOURCE,
                level.dimension().location().toString(), List.of(marker)));
    }

    private void clearMarker() {
        Encounter event = encounter;
        if (event == null || !event.markerLive) return;
        event.markerLive = false;
        ServerPlayer player = ownerPlayer();
        if (player != null) {
            ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(MARKER_SOURCE,
                    level.dimension().location().toString(), List.of()));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
        if (active == null || active.encounter == null || active.level != event.getLevel()
                || !entity.getPersistentData().hasUUID(SESSION)
                || !active.session.equals(entity.getPersistentData().getUUID(SESSION))
                || !active.encounter.entities.contains(entity.getUUID())) {
            event.setCanceled(true);
            entity.discard();
            return;
        }
        if (entity instanceof Mob mob && !(entity instanceof CorpseEntity)) {
            TaczSimulationAdapter.configureMovement(mob);
            FieldContactWaitGoal.install(mob);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityDeath(LivingDeathEvent event) {
        if (active == null || active.encounter == null) return;
        UUID id = event.getEntity().getUUID();
        if (active.encounter.entities.contains(id)) {
            active.encounter.dead.add(id);
        }
    }

    private static boolean overlapsBoundary(ZoneRegion zone, ZoneRegion boundary, String dim) {
        BlockPos center = new BlockPos(
                (zone.min().getX() + zone.max().getX()) / 2,
                zone.min().getY(),
                (zone.min().getZ() + zone.max().getZ()) / 2);
        if (boundary.containsHorizontal(dim, center)) return true;
        return zone.min().getX() <= boundary.max().getX() && zone.max().getX() >= boundary.min().getX()
                && zone.min().getZ() <= boundary.max().getZ() && zone.max().getZ() >= boundary.min().getZ();
    }

    private static Vec3 zoneCenter(ZoneRegion zone) {
        return new Vec3(
                (zone.min().getX() + zone.max().getX()) * 0.5D,
                zone.min().getY(),
                (zone.min().getZ() + zone.max().getZ()) * 0.5D);
    }

    private static int zoneVisualRadius(ZoneRegion zone) {
        int halfX = Math.max(8, (zone.max().getX() - zone.min().getX()) / 2);
        int halfZ = Math.max(8, (zone.max().getZ() - zone.min().getZ()) / 2);
        return Math.min(72, Math.max(18, (halfX + halfZ) / 2));
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static void radio(ServerPlayer player, String sender, String text) {
        ProjectYNotifications.radio(player, sender, text);
    }
}
