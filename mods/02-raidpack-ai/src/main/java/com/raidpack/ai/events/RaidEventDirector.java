package com.raidpack.ai.events;

import com.raidpack.ExampleMod;
import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.EventAnomalyFields;
import com.raidpack.region.ZoneRegion;
import com.raidpack.ai.NpcLootTable;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.RankedNpcEquipment;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.ai.corpse.CorpseSpawnEvents;
import com.raidpack.ai.trade.TraderEntity;
import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.content.discovery.RaidIntelData;
import com.raidpack.decor.CrateCapacity;
import com.raidpack.decor.DecorCrateStorage;
import com.raidpack.decor.RaidCrateLoot;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ItemPickupCatalog;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.discovery.RaidIntelRules;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenFieldTradePacket;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.SyncMapMarkersPacket;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.pda.QuestLocation;
import com.raidpack.pda.RaidRatingRewards;
import com.raidpack.world.RaidTier;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.Position;
import com.raidpack.simulation.runtime.SimulationRuntime;
import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.TraderTrade;
import com.raidpack.world.RaidSpawnSafety;
import com.raidpack.world.StandingSurface;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Independent combat and rare-contact encounters, owned by the raid simulation. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidEventDirector {
    public static final String TAG = "project_y_rare_event";
    private static final String SESSION = "project_y_event_session";
    private static final String ASSISTANCE_EVIDENCE = "project_y_assistance_evidence";
    private static final String UNKNOWN_STALKER = "Неизвестный сталкер";
    private static final String RUNNER_CASE = "project_y_runner_case";
    private static final String RUNNER_STASH_SESSION = "project_y_runner_stash";
    private static final int SEARCH_GRID = 32;
    private static final int SQUAD_SEARCH_RADIUS = 36;
    private static final Map<RaidEventRules.Channel, RaidEventDirector> CHANNELS = new EnumMap<>(RaidEventRules.Channel.class);
    private final RaidEventRules.Channel channel;
    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final SimulationRuntime simulation;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private RaidEventRules.Schedule schedule;
    private final com.raidpack.world.RaidEncounterChunks chunks;
    private Encounter encounter;
    private String lastResult = "Событий ещё не было.";

    private static final class Stock {
        final FieldTrade.Entry offer;
        int left;
        Stock(FieldTrade.Entry offer) { this.offer = offer; left = offer.stock(); }
        FieldTrade.Entry snapshot() { return new FieldTrade.Entry(offer.id(), offer.stack(), offer.price(), left, offer.category(), offer.sub()); }
    }
    private static final class Encounter {
        final RaidEventRules.Kind kind;
        final Vec3 anchor;
        final long started;
        long expires;
        final Set<UUID> entities = new HashSet<>(), enemies = new HashSet<>(), dead = new HashSet<>();
        final Map<UUID, Vec3> holds = new LinkedHashMap<>();
        final Map<String, Stock> stock = new LinkedHashMap<>();
        final RaidEventRules.Assistance assistance;
        final AnomalousEventRules.Rift rift = new AnomalousEventRules.Rift();
        final Set<UUID> wave = new HashSet<>();
        ItemStack sealedReward = ItemStack.EMPTY;
        long nextWaveAttempt;
        boolean claimed, riftAbandonWarned;
        UUID trader, crate;
        HotZones.Site hotZone;
        String traderId = "";
        long nextWander, tradingUntil;
        boolean landed, expiredNotified, markerLive;
        BlockPos runnerStashPos;
        int runnerAreaX, runnerAreaZ;
        UUID runnerCaseId;
        int runnerReward;
        boolean runnerFound, runnerPaid;
        /** Garrison sweep & internal stash discovery state for a hot zone. */
        final HotZones.Progress hotZoneProgress = new HotZones.Progress();
        Encounter(RaidEventRules.Kind kind, Vec3 anchor, long now) {
            this.kind = kind; this.anchor = anchor;
            started = now;
            expires = now + (kind == RaidEventRules.Kind.RUNNER ? 12 : kind == RaidEventRules.Kind.LUCKY ? 6 : kind == RaidEventRules.Kind.AIRDROP ? 10 : 8) * RaidEventRules.MINUTE;
            if (RaidEventRules.prepopulated(kind.channel)) expires = Long.MAX_VALUE;
            assistance = kind == RaidEventRules.Kind.ASSIST
                    ? new RaidEventRules.Assistance(UUID.randomUUID(), expires) : null;
            nextWander = now + 2 * RaidEventRules.MINUTE;
        }
        boolean enemiesDead() { return !enemies.isEmpty() && dead.containsAll(enemies); }
    }

    private RaidEventDirector(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter,
                              RaidEventRules.Channel channel) {
        this.channel = channel;
        level = player.serverLevel(); owner = player.getUUID(); session = simulation.session();
        this.simulation = simulation; this.adapter = adapter;
        placement = new RaidEventPlacement(level, adapter, RaidEventRules.prepopulated(channel));
        chunks = new com.raidpack.world.RaidEncounterChunks(level);
        schedule = new RaidEventRules.Schedule(channel, now(), () -> level.random.nextInt(10_000));
    }
    public static void begin(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter) {
        finish();
        for (var channel : RaidEventRules.Channel.values()) {
            if (channel == RaidEventRules.Channel.CONVOY || channel == RaidEventRules.Channel.SCIENTISTS
                    || channel == RaidEventRules.Channel.AMBUSH || channel == RaidEventRules.Channel.HIT) continue;
            CHANNELS.put(channel, new RaidEventDirector(player, simulation, adapter, channel));
        }
        ConvoyEventDirector.begin(player, simulation.session(), adapter);
        ScientistScanDirector.begin(player, simulation.session(), adapter);
        BanditAmbushDirector.begin(player, simulation.session(), adapter);
        HitSquadDirector.begin(player, simulation.session(), adapter);
        FieldTrade.install(RaidEventDirector::buy);
    }
    /** Populate while the entry transition still covers the field. No later static rerolls. */
    public static void onRaidStarted(ServerPlayer player) {
        ConvoyEventDirector.onRaidStarted(player);
        ScientistScanDirector.onRaidStarted(player);
        BanditAmbushDirector.onRaidStarted(player);
        HitSquadDirector.onRaidStarted(player);
        for (var director : CHANNELS.values()) {
            if (!director.owner.equals(player.getUUID())) continue;
            director.schedule = new RaidEventRules.Schedule(director.channel, director.now(),
                    () -> director.level.random.nextInt(10_000));
            if (director.channel == RaidEventRules.Channel.HOTZONE) {
                director.spawn(player, RaidEventRules.Kind.HOTZONE);
            } else if (RaidEventRules.prepopulated(director.channel))
                RaidEventRules.roll(director.channel, director.level.random.nextInt(10_000),
                                com.raidpack.world.ActiveRaidState.current().airdropEventChanceBps(),
                                com.raidpack.world.ActiveRaidState.current().unstableEventChanceBps())
                        .ifPresent(kind -> director.spawn(player, kind));
        }
    }
    public static void finish() {
        ConvoyEventDirector.finish();
        ScientistScanDirector.finish();
        BanditAmbushDirector.finish();
        HitSquadDirector.finish();
        for (var director : CHANNELS.values()) director.cleanup();
        CHANNELS.clear();
        FieldTrade.clear();
    }
    private void cleanup() {
        chunks.close();
        if (encounter != null) {
            if (encounter.kind == RaidEventRules.Kind.AIRDROP && encounter.crate != null) {
                EventFlyoverPacket stop = new EventFlyoverPacket(encounter.crate, level.dimension().location().toString(),
                        0, 0, 0, 0, true);
                for (ServerPlayer listener : level.players()) ModNetworking.sendToPlayer(listener, stop);
            }
            EventAnomalyFields.remove(level, fieldOwner(encounter));
            if (encounter.kind == RaidEventRules.Kind.AIRDROP) simulation.clearAttraction();
            if (encounter.hotZone != null) removeHotZoneBonus(level, encounter.hotZone);
            if (encounter.kind == RaidEventRules.Kind.RUNNER && encounter.runnerStashPos != null)
                DiscoveryStashLoot.removeRemaining(DecorCrateStorage.get(level).getIfExists(encounter.runnerStashPos), RUNNER_STASH_SESSION);
            clearMarker();
            for (UUID id : encounter.entities) adapter.remove(id);
            encounter = null;
            if (schedule.used()) {
                schedule.completed(now(), () -> level.random.nextInt(10_000));
                RaidEventSavedData.get(level).completed(channel, schedule.nextCheck());
            }
        }
    }
    public static void tick(ServerPlayer player) {
        ConvoyEventDirector.tick(player);
        ScientistScanDirector.tick(player);
        BanditAmbushDirector.tick(player);
        HitSquadDirector.tick(player);
        for (var director : List.copyOf(CHANNELS.values()))
            if (director.owner.equals(player.getUUID())) director.update(player);
    }

    /** Shifts active surface-encounter expiration & schedule clocks after a Granit dungeon pause. */
    public static void shiftTimersAfterPause(ServerPlayer player, long deltaTicks) {
        if (player == null || deltaTicks <= 0L) return;
        UUID playerId = player.getUUID();
        for (var director : CHANNELS.values()) {
            if (!director.owner.equals(playerId)) continue;
            if (director.schedule != null) {
                director.schedule.shift(deltaTicks);
            }
            Encounter active = director.encounter;
            if (active != null) {
                if (active.expires < Long.MAX_VALUE / 2) {
                    active.expires += deltaTicks;
                }
                if (active.nextWander > 0L && active.nextWander < Long.MAX_VALUE / 2) {
                    active.nextWander += deltaTicks;
                }
                if (active.assistance != null) {
                    active.assistance.shift(deltaTicks);
                }
            }
        }
    }
    private static RaidEventDirector forEntity(Entity entity) {
        if (entity == null) return null;
        return CHANNELS.values().stream().filter(director -> director.level == entity.level()
                && director.encounter != null && director.encounter.entities.contains(entity.getUUID()))
                .findFirst().orElse(null);
    }
    private String markerSource() { return "rare_event_" + channel.name().toLowerCase(Locale.ROOT); }
    private long now() { return level.getServer().overworld().getGameTime(); }
    private void update(ServerPlayer player) {
        if (!AgropromRaid.isActive(player) || player.serverLevel() != level || !player.isAlive()) { finish(); return; }
        if (now() % 20 != 0) return;
        if (encounter == null) {
            schedule.check(now(), RaidEventSavedData.get(level).nextAllowed(channel), CombatAwareness.holding(),
                    () -> level.random.nextInt(10_000), com.raidpack.world.ActiveRaidState.current().airdropEventChanceBps(), com.raidpack.world.ActiveRaidState.current().unstableEventChanceBps()).ifPresent(kind -> spawn(player, kind));
            return;
        }
        Encounter event = encounter;
        if (event.claimed) {
            // The unstable field outlives its case and is removed with the raid.
            if (event.kind == RaidEventRules.Kind.UNSTABLE) return;
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> player.distanceToSqr(e) < 64 * 64)) cleanup();
            return;
        }
        if (now() >= event.expires) {
            EventAnomalyFields.remove(level, fieldOwner(event));
            if (event.crate != null && level.getEntity(event.crate) instanceof AnomalousDeviceEntity device && device.progress() < 100 && !device.destroyed()) {
                device.progress(100);
            }
            clearMarker();
            if (!event.expiredNotified) {
                event.expiredNotified = true;
                if (event.trader != null && living(event.trader) != null) radio(player,
                        event.kind == RaidEventRules.Kind.LUCKY || event.kind == RaidEventRules.Kind.RUNNER ? UNKNOWN_STALKER : "Караванщик",
                        event.kind == RaidEventRules.Kind.RUNNER
                                ? Component.translatable("g4.event.expired_runner").getString()
                                : "Сворачиваюсь. Дальше без меня.");
            }
            // Never make a contact or the container disappear in front of the player.
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(e) < 64 * 64))) cleanup();
            return;
        }
        if (event.kind == RaidEventRules.Kind.AIRDROP) { tickDrop(event); return; }
        if (event.kind == RaidEventRules.Kind.RIFT) { tickRift(player, event); return; }
        if (event.kind == RaidEventRules.Kind.UNSTABLE) return;
        if (event.kind == RaidEventRules.Kind.HOTZONE) { tickHotZone(player, event); return; }
        if (CombatAwareness.holding()) return;
        if (event.kind == RaidEventRules.Kind.ROAMER) tickRoamer(event);
        if (event.kind == RaidEventRules.Kind.RUNNER) tickRunner(player, event);
        for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator npc && npc.getTarget() == null) {
                Vec3 target = hold.getValue();
                adapter.move(npc.getUUID(), position(target));
            }
        }
        if (event.kind == RaidEventRules.Kind.LUCKY && event.dead.contains(event.trader)) cleanup();
        if (event.kind == RaidEventRules.Kind.RUNNER && event.dead.contains(event.trader)) cleanup();
    }
    private boolean spawn(ServerPlayer player, RaidEventRules.Kind kind) {
        if (kind.channel != channel || encounter != null || schedule.used() || !RaidEventRules.prepopulated(channel) && CombatAwareness.holding()) return false;
        if (kind == RaidEventRules.Kind.HOTZONE) return spawnHotZone(player);
        boolean outsidePoi = kind == RaidEventRules.Kind.ROAMER;
        Map<String, Integer> dropFailures = new LinkedHashMap<>();
        // The preferred airdrop band sits 176–240 blocks out. When the loaded
        // ring is too thin for it, a fallback pass accepts the closest loaded
        // ground nearer than the minimum instead of skipping the drop entirely.
        boolean[] passes = kind == RaidEventRules.Kind.AIRDROP ? new boolean[]{false, true} : new boolean[]{false};
        for (boolean fallback : passes) {
            double minDistance = fallback ? RaidEventRules.AIRDROP_FALLBACK_MIN : RaidEventRules.AIRDROP_MIN_DISTANCE;
            for (int attempt = 0; attempt < (RaidEventRules.prepopulated(channel) ? 12 : 40); attempt++) {
                if (RaidEventRules.prepopulated(channel)) chunks.close();
                double angle = level.random.nextDouble() * Math.PI * 2;
                double distance = kind == RaidEventRules.Kind.AIRDROP
                        ? (fallback ? RaidEventRules.AIRDROP_FALLBACK_MIN + level.random.nextDouble()
                                * (RaidEventRules.AIRDROP_MIN_DISTANCE - RaidEventRules.AIRDROP_FALLBACK_MIN)
                                : RaidEventRules.AIRDROP_MIN_DISTANCE + level.random.nextDouble()
                                * (RaidEventRules.AIRDROP_MAX_DISTANCE - RaidEventRules.AIRDROP_MIN_DISTANCE))
                        : 96 + level.random.nextDouble() * 64;
                if (RaidEventRules.prepopulated(channel)) chunks.load(
                        (int) Math.floor(player.getX() + Math.cos(angle) * distance),
                        (int) Math.floor(player.getZ() + Math.sin(angle) * distance), 24);
                Vec3 anchor = placement.ground(player.getX() + Math.cos(angle) * distance,
                        player.getZ() + Math.sin(angle) * distance, outsidePoi);
                if (anchor == null || !placement.canAppear(anchor, outsidePoi)) {
                    if (kind == RaidEventRules.Kind.AIRDROP) countDropFailure(dropFailures, "anchor_ground_or_placement");
                    continue;
                }
                if (CHANNELS.values().stream().anyMatch(other -> other != this && other.encounter != null
                        && other.encounter.anchor.distanceToSqr(anchor) < 48 * 48)) {
                    if (kind == RaidEventRules.Kind.AIRDROP) countDropFailure(dropFailures, "near_event");
                    continue;
                }
                if (kind == RaidEventRules.Kind.AIRDROP && level.players().stream().filter(p -> !p.isSpectator())
                        .anyMatch(p -> !RaidEventRules.airdropDistance(Math.pow(p.getX() - anchor.x, 2)
                                + Math.pow(p.getZ() - anchor.z, 2), minDistance))) {
                    countDropFailure(dropFailures, "player_distance");
                    continue;
                }
                if (kind == RaidEventRules.Kind.AIRDROP && !level.canSeeSky(BlockPos.containing(anchor))) {
                    countDropFailure(dropFailures, "sky_cover");
                    continue;
                }
                Encounter staged = new Encounter(kind, anchor, now());
                encounter = staged; // Join validation must already recognize the transaction.
                try {
                    boolean success = switch (kind) {
                        case AIRDROP -> createDrop(player, staged, dropFailures);
                        case ROAMER -> createRoamer(staged);
                        case LUCKY -> createLucky(staged);
                        case ASSIST -> createAssistance(player, staged);
                        case RIFT -> createRift(player, staged);
                        case UNSTABLE -> createUnstable(player, staged);
                        case RUNNER -> createRunner(player, staged);
                        case CONVOY -> throw new IllegalStateException("Convoy handled by its own director");
                        case SCIENTISTS -> throw new IllegalStateException("Scientists handled by their own director");
                        case AMBUSH -> throw new IllegalStateException("Ambush handled by its own director");
                        case HIT -> throw new IllegalStateException("Hit squad handled by its own director");
                        case HOTZONE -> throw new IllegalStateException("Hot zones require an authored site");
                    };
                    if (!success) { cleanup(); continue; }
                    schedule.spawned();
                    RaidEventSavedData.get(level).started(channel, now());
                    announce(player, staged);
                    lastResult = kind + " " + coordinates(anchor);
                    LogUtils.getLogger().info("[Rare event] {} at {} session={}", kind, anchor, session);
                    return true;
                } catch (RuntimeException error) {
                    cleanup();
                    lastResult = "Не удалось создать " + kind + ": " + error.getMessage();
                    LogUtils.getLogger().warn("[Rare event] Spawn rolled back: {} airdropFailures={}", kind, dropFailures, error);
                    return false;
                }
            }
        }
        chunks.close();
        if (kind == RaidEventRules.Kind.AIRDROP)
            LogUtils.getLogger().warn("[Airdrop] Search failed session={} rejections={}", session, dropFailures);
        lastResult = "Для " + kind + " не найдено безопасное загруженное место.";
        return false;
    }

    private boolean spawnHotZone(ServerPlayer player) {
        QuestLocation destination = QuestLocation.fromId(AgropromRaid.location(player).id());
        List<HotZones.Site> sites = new ArrayList<>(HotZones.sites(destination));
        if (sites.isEmpty()) {
            lastResult = "В этой локации нет охраняемых зон.";
            return false;
        }
        Collections.shuffle(sites, new Random(level.random.nextLong()));
        Faction faction = HotZones.faction(level.random::nextInt);
        int count = HotZones.guards(level.random::nextInt);
        for (HotZones.Site site : sites) {
            Encounter staged = new Encounter(RaidEventRules.Kind.HOTZONE, Vec3.atBottomCenterOf(site.center()), now());
            staged.hotZone = site;
            encounter = staged;
            try {
                if (!createHotZone(staged, faction, count, destination)) {
                    cleanup();
                    continue;
                }
                publishMarker(staged, staged.anchor, "", "");
                schedule.spawned();
                lastResult = site.title() + " — " + faction.title() + ", " + count;
                LogUtils.getLogger().info("[Hot zone] {} at {} faction={} guards={} stash={} session={}",
                        site.title(), site.center(), faction.id(), count, site.stash(), session);
                return true;
            } catch (RuntimeException error) {
                cleanup();
                LogUtils.getLogger().warn("[Hot zone] Rolled back {} for raid {}", site.title(), session, error);
            }
        }
        lastResult = "Для охраняемой зоны не найдено места с тайником и " + count + " постами.";
        LogUtils.getLogger().warn("[Hot zone] {} location={} session={}", lastResult, destination.id(), session);
        return false;
    }

    private boolean createHotZone(Encounter event, Faction faction, int count, QuestLocation destination) {
        HotZones.Site site = event.hotZone;
        BlockPos stash = site.stash();
        if (!placement.canAppear(Vec3.atCenterOf(stash), false)) return false;
        loadHotZoneChunk(stash);
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        var block = level.getBlockState(stash).getBlock();
        if (!RaidCrateLoot.isLootCrate(block)
                || storage.isPlayerPlaced(stash) || !RaidCrateLoot.isRaidLootPos(level, stash)) return false;
        RaidCrateLoot.fillIfNeeded(level, stash);
        var contents = storage.getOrCreate(stash, CrateCapacity.forBlock(block));
        if (!DiscoveryStashLoot.add(contents, level.random, HotZones.STASH_BONUS, destination)) return false;
        // The vault case is the fixed extra of every hot zone cache: it rides
        // the same session tag, so an interrupted raid sweeps it away too.
        ItemStack vaultCase = new ItemStack(ExampleMod.METAL_CASE.get());
        com.raidpack.pda.ContractLoot.markFound(vaultCase);
        if (!DiscoveryStashLoot.putBonus(contents, vaultCase, HotZones.STASH_BONUS)) {
            LogUtils.getLogger().warn("[Hot zone] No free slot for the vault case at {}", stash);
        }

        List<BlockPos> posts = new ArrayList<>(site.posts());
        Collections.shuffle(posts, new Random(level.random.nextLong()));
        for (BlockPos post : posts) {
            loadHotZoneChunk(post);
            var ground = StandingSurface.find(level, post.getX() + .5, post.getY(), post.getZ() + .5, .8, 2).position();
            if (ground == null || Math.abs(ground.y() - post.getY()) > 1) continue;
            Vec3 point = new Vec3(ground.x(), ground.y(), ground.z());
            if (!placement.canAppear(point, false)) continue;
            AutoGunOperator guard = fighter(event, point, faction, SquadRank.VETERAN, faction.memberTitle());
            if (guard == null) continue;
            // Hot-zone guards must not confuse the player with unrelated random stash leads;
            // the last guard carries the dedicated lead to this site's own internal stash.
            stripOrdinaryPda(guard);
            guard.getPersistentData().putString("project_y_squad_id", session + "_hotzone");
            event.enemies.add(guard.getUUID());
            if (event.holds.size() == count) return true;
        }
        return false;
    }

    private void loadHotZoneChunk(BlockPos position) {
        chunks.retain(position);
        level.getChunk(position.getX() >> 4, position.getZ() >> 4);
    }

    private static void removeHotZoneBonus(ServerLevel level, HotZones.Site site) {
        DiscoveryStashLoot.removeRemaining(DecorCrateStorage.get(level).getIfExists(site.stash()), HotZones.STASH_BONUS);
    }

    @SubscribeEvent public static void clearInterruptedHotZone(ServerStartedEvent event) {
        ServerLevel level = event.getServer().overworld();
        for (HotZones.Site site : HotZones.sites(QuestLocation.SVALKA)) removeHotZoneBonus(level, site);
    }

    public static boolean isHotZoneStash(ServerLevel level, BlockPos pos) {
        RaidEventDirector director = CHANNELS.get(RaidEventRules.Channel.HOTZONE);
        return director != null && director.level == level && director.encounter != null
                && director.encounter.hotZone.stash().equals(pos);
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
    private AutoGunOperator fighter(Encounter event, Vec3 point, Faction faction, SquadRank rank, String name) {
        AutoGunOperator npc = prepareFighter(point, faction, rank, name);
        npc.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.prepare(npc, rank.templateId(), faction, level));
        if (!level.noCollision(npc) || !add(npc, event)) return null;
        event.holds.put(npc.getUUID(), point);
        return npc;
    }
    private AutoGunOperator prepareFighter(Vec3 point, Faction faction, SquadRank rank, String name) {
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(rank.templateId(), faction));
        if (npc.getTemplate() == null) throw new IllegalStateException("Missing event loadout " + rank);
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360, 0);
        TaczSimulationAdapter.applyRaidHealth(npc);
        FactionMembership.assign(npc, faction);
        RankedNpcEquipment.equip(npc, rank, faction, level);
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString("project_y_squad_id", session + "_event_" + faction.id());
        npc.setPersistenceRequired(); npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0);
        npc.setCustomName(Component.literal(name)); npc.setCustomNameVisible(false);
        return npc;
    }
    private Vec3 slot(Encounter event, double dx, double dz, boolean outsidePoi) {
        Vec3 point = placement.ground(event.anchor.x + dx, event.anchor.z + dz, outsidePoi);
        if (point == null || Math.abs(point.y - event.anchor.y) > 4 || !placement.canAppear(point, outsidePoi)) return null;
        return point;
    }
    private static boolean countDropFailure(Map<String, Integer> failures, String reason) {
        failures.merge(reason, 1, Integer::sum);
        return false;
    }
    private boolean createDrop(ServerPlayer player, Encounter event, Map<String, Integer> failures) {
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        var loot = RaidEventLoot.airdrop(level, locationLevel);
        if (loot.isEmpty()) return countDropFailure(failures, "loot_empty");
        LootBackpackEntity crate = AnomalousEventContent.CARGO.get().create(level);
        if (crate == null || loot.size() > crate.getContainerSize()) return countDropFailure(failures, "crate_capacity");
        double height = Math.min(event.anchor.y + 48, level.getMaxBuildHeight() - 6);
        if (height - event.anchor.y < 20) return countDropFailure(failures, "height");
        // Validate the full authored load and canopy corridor before creating guards or playing the flyover.
        if (!level.hasChunksAt(BlockPos.containing(event.anchor.x - 3, event.anchor.y, event.anchor.z - 3),
                BlockPos.containing(event.anchor.x + 3, height + 5, event.anchor.z + 3))) return countDropFailure(failures, "unloaded_corridor");
        if (!level.noCollision(new net.minecraft.world.phys.AABB(event.anchor.x - .80, event.anchor.y + .05,
                event.anchor.z - .58, event.anchor.x + .80, height + 1.1, event.anchor.z + .58))
                || !level.noCollision(new net.minecraft.world.phys.AABB(event.anchor.x - 2.5, event.anchor.y + 2.25,
                event.anchor.z - 2.5, event.anchor.x + 2.5, height + 5, event.anchor.z + 2.5))) return countDropFailure(failures, "blocked_corridor");
        // The guard squad exists before the drop is announced; ambient traffic is only reinforcement.
        double facing = level.random.nextDouble() * Math.PI * 2;
        RaidEventBalance.Squad guardRanks = RaidEventBalance.airdropGuards(locationLevel);
        List<Vec3> guards = new ArrayList<>();
        int squadCount = RaidEventBalance.airdropSquads(locationLevel);
        for (int squad = 0; squad < squadCount; squad++) {
            double angle = facing + squad * Math.PI;
            for (int member = 0; member < RaidEventRules.AIRDROP_SQUAD_SIZE; member++) {
                double spread = (member - 1) * 4;
                Vec3 point = slot(event, Math.cos(angle) * 18 - Math.sin(angle) * spread,
                        Math.sin(angle) * 18 + Math.cos(angle) * spread, false);
                if (point == null) return countDropFailure(failures, "guard_ground_or_placement");
                if (guards.stream().anyMatch(other -> other.distanceToSqr(point) < 4)) return countDropFailure(failures, "guard_overlap");
                guards.add(point);
            }
        }
        for (int i = 0; i < guards.size(); i++) {
            boolean leader = i % RaidEventRules.AIRDROP_SQUAD_SIZE == 0;
            var guard = fighter(event, guards.get(i), Faction.MILITARY,
                    leader ? guardRanks.leader() : guardRanks.member(),
                    "Охрана военного груза");
            if (guard == null) return countDropFailure(failures, "guard_collision_or_add");
            // slot() has already verified a standing surface; a freshly added mob has not had its first physics tick.
            boolean wasOnGround = guard.onGround();
            net.minecraft.world.level.pathfinder.Path path;
            try {
                guard.setOnGround(true);
                path = guard.getNavigation().createPath(BlockPos.containing(event.anchor), 2);
            } finally {
                guard.setOnGround(wasOnGround);
            }
            if (path == null || !path.canReach()) return countDropFailure(failures, "guard_path");
            guard.getPersistentData().putString("project_y_squad_id", session + "_airdrop_"
                    + i / RaidEventRules.AIRDROP_SQUAD_SIZE);
            event.enemies.add(guard.getUUID());
        }
        crate.setLootOwner(owner); crate.setRaidId(AgropromRaid.location(player).raidType());
        crate.setCustomName(Component.literal("Военный груз"));
        crate.moveTo(event.anchor.x, height, event.anchor.z, level.random.nextFloat() * 360, 0);
        crate.setAirdrop();
        for (int i = 0; i < loot.size(); i++) crate.setItem(i, loot.get(i));
        if (!add(crate, event)) return countDropFailure(failures, "crate_add");
        event.crate = crate.getUUID();
        // The audible moving source is independent of the crate's shorter entity-tracking radius.
        EventFlyoverPacket cue = new EventFlyoverPacket(crate.getUUID(), level.dimension().location().toString(),
                event.anchor.x, height, event.anchor.z, level.getGameTime(), false);
        for (ServerPlayer listener : level.players()) if (listener.distanceToSqr(crate) <= 512 * 512)
            ModNetworking.sendToPlayer(listener, cue);
        return true;
    }
    private boolean createRoamer(Encounter event) {
        var offers = RaidEventLoot.roamer(level);
        if (offers.isEmpty()) return false;
        List<Vec3> guards = new ArrayList<>();
        for (double[] offset : new double[][]{{-5, -4}, {5, -4}, {0, 6}}) {
            Vec3 point = slot(event, offset[0], offset[1], true);
            if (point == null) return false;
            guards.add(point);
        }
        TraderEntity trader = ExampleMod.TRADER.get().create(level);
        if (trader == null) return false;
        event.traderId = FieldTrade.ROAMER + shortId();
        trader.setTraderId(event.traderId); trader.setInvulnerable(false); trader.setPersistenceRequired();
        trader.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(.22);
        trader.getAttribute(Attributes.MAX_HEALTH).setBaseValue(50); trader.setHealth(50);
        FactionMembership.assign(trader, Faction.STALKER);
        trader.applyTraderName(Component.literal("Караванщик"));
        trader.moveTo(event.anchor.x, event.anchor.y, event.anchor.z, 0, 0);
        if (!add(trader, event)) return false;
        event.trader = trader.getUUID();
        for (int i = 0; i < guards.size(); i++) {
            if (fighter(event, guards.get(i), Faction.STALKER, i == 2 ? SquadRank.MASTER : SquadRank.VETERAN,
                    "Охрана караванщика") == null) return false;
        }
        offers.forEach(offer -> event.stock.put(offer.id(), new Stock(offer)));
        return true;
    }
    private boolean createLucky(Encounter event) {
        var offers = RaidEventLoot.lucky(level);
        if (offers.isEmpty()) return false;
        AutoGunOperator stalker = fighter(event, event.anchor, Faction.STALKER, SquadRank.SKILLED, "Неизвестный сталкер");
        if (stalker == null) return false;
        event.traderId = FieldTrade.LUCKY + shortId();
        stalker.getPersistentData().putString(TraderTrade.KEY_TRADER_ID, event.traderId);
        FieldContactWaitGoal.install(stalker);
        event.trader = stalker.getUUID();
        offers.forEach(offer -> event.stock.put(offer.id(), new Stock(offer)));
        return true;
    }
    private boolean createRunner(ServerPlayer player, Encounter event) {
        event.runnerCaseId = UUID.randomUUID();
        event.runnerReward = RaidEventRules.runnerReward(level.random.nextInt(RaidEventRules.RUNNER_REWARD_STEPS + 1));
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        String dimension = level.dimension().location().toString();
        List<BlockPos> nearCandidates = new ArrayList<>();
        List<BlockPos> farCandidates = new ArrayList<>();
        long minDist2 = (long) RaidEventRules.RUNNER_MIN_DISTANCE * RaidEventRules.RUNNER_MIN_DISTANCE;
        long maxDist2 = (long) RaidEventRules.RUNNER_MAX_DISTANCE * RaidEventRules.RUNNER_MAX_DISTANCE;
        long fallbackMaxDist2 = 280L * 280L;
        for (BlockPos pos : storage.storedPositions()) {
            long dx = (long) pos.getX() - (long) player.getX();
            long dz = (long) pos.getZ() - (long) player.getZ();
            long dist2 = dx * dx + dz * dz;
            double ax = pos.getX() - event.anchor.x;
            double az = pos.getZ() - event.anchor.z;
            if (dist2 < minDist2 || dist2 > fallbackMaxDist2
                    || ax * ax + az * az < 48.0D * 48.0D
                    || isHotZoneStash(level, pos)
                    || com.raidpack.content.structures.VaultRoomBounds.contains(pos)
                    || storage.isPlayerPlaced(pos) || storage.hasHistory(pos)
                    || !RaidCrateLoot.isRaidLootPos(level, pos)) continue;
            boolean protectedArea = ZoneRegionStore.get(level).all().stream().anyMatch(region ->
                    (region.type().equals("extraction") || region.type().startsWith("anomaly"))
                            && region.containsHorizontal(dimension, pos));
            if (!protectedArea) {
                if (dist2 <= maxDist2) nearCandidates.add(pos);
                else farCandidates.add(pos);
            }
        }
        Collections.shuffle(nearCandidates, new Random(level.random.nextLong()));
        Collections.shuffle(farCandidates, new Random(level.random.nextLong()));
        List<BlockPos> candidates = new ArrayList<>(nearCandidates.size() + farCandidates.size());
        candidates.addAll(nearCandidates);
        candidates.addAll(farCandidates);
        QuestLocation location = QuestLocation.fromId(AgropromRaid.location(player).id());
        int chunkLoads = 0;
        List<BlockPos> checked = candidates.subList(0, Math.min(32, candidates.size()));
        BlockPos fallbackCrate = null;
        for (BlockPos pos : checked) {
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                if (chunkLoads >= 2) continue;
                chunkLoads++;
                level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            }
            var block = level.getBlockState(pos).getBlock();
            if (!RaidCrateLoot.isLootCrate(block) || RaidCrateLoot.isVaultSafe(block)) continue;
            RaidCrateLoot.fillIfNeeded(level, pos);
            var contents = storage.getOrCreate(pos, CrateCapacity.forBlock(block));
            if (fallbackCrate == null) fallbackCrate = pos;
            if (!DiscoveryStashLoot.add(contents, level.random, RUNNER_STASH_SESSION, location)) continue;
            ItemStack cargo = new ItemStack(ExampleMod.METAL_CASE.get());
            cargo.getOrCreateTag().putString(RUNNER_CASE, event.runnerCaseId.toString());
            cargo.getOrCreateTag().putString("project_y_quest_item", "runner");
            if (!DiscoveryStashLoot.putBonus(contents, cargo, RUNNER_STASH_SESSION)) {
                DiscoveryStashLoot.removeRemaining(contents, RUNNER_STASH_SESSION);
                continue;
            }
            event.runnerStashPos = pos;
            break;
        }
        if (event.runnerStashPos == null && fallbackCrate != null) {
            var block = level.getBlockState(fallbackCrate).getBlock();
            if (RaidCrateLoot.isLootCrate(block)) {
                var contents = storage.getOrCreate(fallbackCrate, CrateCapacity.forBlock(block));
                ItemStack cargo = new ItemStack(ExampleMod.METAL_CASE.get());
                cargo.getOrCreateTag().putString(RUNNER_CASE, event.runnerCaseId.toString());
                cargo.getOrCreateTag().putString("project_y_quest_item", "runner");
                if (DiscoveryStashLoot.putBonus(contents, cargo, RUNNER_STASH_SESSION)) {
                    event.runnerStashPos = fallbackCrate;
                }
            }
        }
        if (event.runnerStashPos == null) return false;
        chunks.retain(event.runnerStashPos);
        RaidIntelRules.SearchArea area = RaidIntelRules.searchArea(event.runnerStashPos.getX(), event.runnerStashPos.getZ(),
                level.random.nextDouble() * Math.PI * 2, 16 + level.random.nextInt(15));
        event.runnerAreaX = area.x();
        event.runnerAreaZ = area.z();
        AutoGunOperator stalker = fighter(event, event.anchor, Faction.STALKER, SquadRank.SKILLED, UNKNOWN_STALKER);
        if (stalker == null) return false;
        event.traderId = FieldTrade.RUNNER + shortId();
        stalker.getPersistentData().putString(TraderTrade.KEY_TRADER_ID, event.traderId);
        FieldContactWaitGoal.install(stalker);
        event.trader = stalker.getUUID();
        return true;
    }

    private void tickRunner(ServerPlayer player, Encounter event) {
        if (event.runnerPaid) return;
        if (!event.runnerFound) {
            if (!carriesRunnerCase(player, event)) return;
            event.runnerFound = true;
            publishMarker(event, event.anchor, UNKNOWN_STALKER,
                    Component.translatable("g4.event.runner_found_marker").getString());
            radio(player, UNKNOWN_STALKER, Component.translatable("g4.event.runner_found_radio").getString());
        }
        var stalker = living(event.trader);
        if (stalker != null && player.distanceToSqr(stalker) < 16.0D && carriesRunnerCase(player, event))
            deliverRunner(player, event);
    }

    private static UUID runnerCaseOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return null;
        String id = stack.getTag().getString(RUNNER_CASE);
        if (id == null || id.isBlank()) return null;
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean carriesRunnerCase(ServerPlayer player, Encounter event) {
        if (event.runnerCaseId == null) return false;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (event.runnerCaseId.equals(runnerCaseOf(player.getInventory().getItem(slot)))) return true;
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < backpack.getContainerSize(); slot++) {
            if (event.runnerCaseId.equals(runnerCaseOf(backpack.getItem(slot)))) return true;
        }
        var loadout = com.raidpack.inventory.ProjectYWeaponLoadout.loadFor(player);
        for (int slot = 0; slot < loadout.getContainerSize(); slot++) {
            if (event.runnerCaseId.equals(runnerCaseOf(loadout.getItem(slot)))) return true;
        }
        return false;
    }

    private void deliverRunner(ServerPlayer player, Encounter event) {
        if (event.runnerPaid || event.runnerCaseId == null) return;
        boolean removed = false;
        for (int slot = 0; slot < player.getInventory().getContainerSize() && !removed; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (event.runnerCaseId.equals(runnerCaseOf(stack))) {
                stack.shrink(1);
                if (stack.isEmpty()) player.getInventory().setItem(slot, ItemStack.EMPTY);
                removed = true;
            }
        }
        if (!removed) {
            var backpack = ProjectYBackpackInventory.of(player);
            for (int slot = 0; slot < backpack.getContainerSize() && !removed; slot++) {
                ItemStack stack = backpack.getItem(slot);
                if (event.runnerCaseId.equals(runnerCaseOf(stack))) {
                    stack.shrink(1);
                    if (stack.isEmpty()) backpack.setItem(slot, ItemStack.EMPTY);
                    backpack.setChanged();
                    removed = true;
                }
            }
        }
        if (!removed) {
            var loadout = com.raidpack.inventory.ProjectYWeaponLoadout.loadFor(player);
            for (int slot = 0; slot < loadout.getContainerSize() && !removed; slot++) {
                ItemStack stack = loadout.getItem(slot);
                if (event.runnerCaseId.equals(runnerCaseOf(stack))) {
                    stack.shrink(1);
                    if (stack.isEmpty()) loadout.setItem(slot, ItemStack.EMPTY);
                    loadout.setChanged();
                    com.raidpack.inventory.WeaponLoadoutSync.syncPlayer(player);
                    removed = true;
                }
            }
        }
        if (!removed) return;
        event.runnerPaid = true;
        event.claimed = true;
        ProjectYCurrency.addRoubles(player, event.runnerReward);
        radio(player, UNKNOWN_STALKER,
                Component.translatable("g4.event.runner_paid").getString());
    }

    private String fieldOwner(Encounter event) { return session + "_" + event.kind; }
    private AnomalousDeviceEntity device(Encounter event, int mode) {
        return device(event, mode, RaidTier.SOUTH);
    }
    private AnomalousDeviceEntity device(Encounter event, int mode, RaidTier raidTier) {
        var device = AnomalousEventContent.DEVICE.get().create(level);
        if (device == null) return null;
        device.moveTo(event.anchor.x, event.anchor.y, event.anchor.z, level.random.nextFloat() * 360, 0);
        device.configure(mode);
        device.setRaidTier(raidTier);
        if (!level.noCollision(device) || !add(device, event)) return null;
        event.crate = device.getUUID();
        return device;
    }
    private boolean createRift(ServerPlayer player, Encounter event) {
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        int guardCount = RaidEventBalance.riftGuards();
        SquadRank guardRank = RaidEventBalance.riftGuardRank(locationLevel);
        AnomalyType riftType = AnomalyType.values()[level.random.nextInt(AnomalyType.values().length)];
        AnomalyInstance anomaly = null;
        List<Vec3> guards = null;
        for (AnomalyInstance candidate : riftAnomalies(event, riftType)) {
            List<Vec3> placedGuards = riftGuards(event, candidate, guardCount);
            if (placedGuards != null) {
                anomaly = candidate;
                guards = placedGuards;
                break;
            }
        }
        if (anomaly == null || guards == null) return false;
        event.sealedReward = AnomalousContainerItem.sealedRift(level, locationLevel, riftType);
        if (device(event, AnomalousDeviceEntity.INSTALLATION) == null) return false;
        for (int i = 0; i < guards.size(); i++) {
            var guard = fighter(event, guards.get(i), Faction.MERCENARY, guardRank,
                    "Охрана установки");
            if (guard == null) return false;
            event.enemies.add(guard.getUUID());
        }
        EventAnomalyFields.put(level, fieldOwner(event), List.of(anomaly));
        return true;
    }
    /**
     * Candidate placements for the twelve-wide rift field of the rolled anomaly
     * type: keep the installation outside contact and never open a field under a
     * player.
     */
    private List<AnomalyInstance> riftAnomalies(Encounter event, AnomalyType type) {
        List<AnomalyInstance> candidates = new ArrayList<>();
        for (double[] offset : new double[][]{{0, -10}, {-10, 0}, {10, 0}, {0, 10},
                {-7, -7}, {7, -7}, {-7, 7}, {7, 7}}) {
            Vec3 point = fieldGround(event, offset[0], offset[1]);
            if (point == null || Math.abs(point.y - event.anchor.y) > 2) continue;
            AnomalyInstance field = AnomalousEventRules.riftAnomaly(fieldOwner(event),
                    level.dimension().location().toString(), point, type);
            Vec3 center = field.center();
            if (Math.hypot(event.anchor.x - center.x, event.anchor.z - center.z) < 8.0) continue;
            if (level.players().stream().filter(player -> !player.isSpectator())
                    .anyMatch(player -> AnomalyGround.touches(field, level, player.getBoundingBox()))) continue;
            candidates.add(field);
        }
        return candidates;
    }
    /**
     * Places the installation guard perimeter oriented away from the twelve-wide
     * anomaly so every mercenary stands comfortably outside its hazard edge.
     */
    private List<Vec3> riftGuards(Encounter event, AnomalyInstance anomaly, int guardCount) {
        Vec3 center = anomaly.center();
        double dx = center.x - event.anchor.x;
        double dz = center.z - event.anchor.z;
        double len = Math.hypot(dx, dz);
        double ux = len > 0.001 ? dx / len : 0.0;
        double uz = len > 0.001 ? dz / len : -1.0;
        double vx = -uz;
        double vz = ux;
        double[][] localOffsets = {
                {3, -8}, {3, 8}, {-8, 0}, {-4, -8}, {-4, 8},
                {-7, -5}, {-7, 5}, {0, -9}, {0, 9}, {-6, 0}
        };
        List<Vec3> guards = new ArrayList<>(guardCount);
        for (double[] local : localOffsets) {
            double ox = ux * local[0] + vx * local[1];
            double oz = uz * local[0] + vz * local[1];
            Vec3 point = slot(event, ox, oz, false);
            if (point == null) continue;
            if (Math.hypot(point.x - center.x, point.z - center.z) < 8.0) continue;
            if (guards.stream().anyMatch(other -> other.distanceToSqr(point) < 4.0)) continue;
            guards.add(point);
            if (guards.size() == guardCount) return guards;
        }
        return null;
    }
    private boolean createUnstable(ServerPlayer player, Encounter event) {
        List<AnomalyInstance> hazards = new ArrayList<>();
        List<Vec3> placed = new ArrayList<>();
        double separation = AnomalousEventRules.ANOMALY_MIN_SEPARATION
                * AnomalousEventRules.ANOMALY_MIN_SEPARATION;
        for (AnomalousEventRules.AnomalySpot spot
                : AnomalousEventRules.anomalyField(level.random.nextLong())) {
            Vec3 point = fieldGround(event, spot.x(), spot.z());
            if (point == null) continue;
            // The layout is already spaced, but heights and the ground snap can
            // tighten the real distance; keep the dense cluster readable.
            if (placed.stream().anyMatch(other -> other.distanceToSqr(point) < separation)) continue;
            placed.add(point);
            BlockPos min = BlockPos.containing(point).offset(-1, 0, -1);
            ZoneRegion region = new ZoneRegion("event_" + fieldOwner(event) + "_" + placed.size(),
                    "anomaly_" + spot.type().id(), level.dimension().location().toString(),
                    min, min.offset(2, 1, 2));
            hazards.add(new AnomalyInstance(region, spot.type()));
        }
        if (placed.size() < AnomalousEventRules.ANOMALY_MIN_PLACED) return false;
        var raidTier = AnomalousEventRules.unstableRaidTier(AgropromRaid.location(player));
        event.sealedReward = AnomalousContainerItem.sealedUnstable(level, raidTier);
        if (device(event, AnomalousDeviceEntity.UNSTABLE, raidTier) == null) return false;
        EventAnomalyFields.put(level, fieldOwner(event), hazards);
        return true;
    }
    /**
     * Anomaly fields are world hazards rather than spawns: they follow the
     * terrain, do not need a clear line of sight from the player and may sit a
     * little higher than an NPC slot. The anchor and its case stay validated.
     */
    private Vec3 fieldGround(Encounter event, double dx, double dz) {
        Vec3 point = placement.ground(event.anchor.x + dx, event.anchor.z + dz, false);
        if (point == null || Math.abs(point.y - event.anchor.y)
                > AnomalousEventRules.ANOMALY_MAX_HEIGHT_DELTA) return null;
        // Do not open a hazard under a second player or on a raid entry point,
        // even though the event anchor itself is far from the triggering player.
        if (RaidSpawnSafety.protectedSpawn(level, BlockPos.containing(point))) return null;
        return point;
    }
    /** The anomaly and source-attached machinery follow the same authoritative run. */
    private void tickRift(ServerPlayer player, Encounter event) {
        if (!(level.getEntity(event.crate) instanceof AnomalousDeviceEntity device)) return;
        if (event.rift.destroyed()) return;
        if (!CombatAwareness.holding()) for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator guard && guard.getTarget() == null)
                adapter.move(guard.getUUID(), position(hold.getValue()));
        }
        double defendRadius = AnomalousEventRules.RIFT_DEFEND_RADIUS;
        boolean playerNear = player.distanceToSqr(event.anchor) <= defendRadius * defendRadius;
        if (CombatAwareness.holding()) {
            event.rift.abandonTick(now(), true);
            event.riftAbandonWarned = false;
        } else if (event.rift.abandonTick(now(), playerNear)) {
            destroyRift(player, event, device);
            return;
        } else if (event.rift.abandoned()) {
            if (!event.riftAbandonWarned) {
                event.riftAbandonWarned = true;
                player.displayClientMessage(Component.literal("Вы покинули зону защиты — мутанты уничтожат установку."), true);
            }
        } else {
            event.riftAbandonWarned = false;
        }
        boolean finished = event.rift.complete(now());
        device.progress(event.rift.progress(now()));
        if (finished) {
            EventAnomalyFields.remove(level, fieldOwner(event));
            event.expires = Math.max(event.expires, now() + 5 * RaidEventRules.MINUTE);
            level.playSound(null, device.blockPosition(), RaidEventSounds.RIFT_FINISH.get(), SoundSource.AMBIENT, .5F, 1);
        }
        if (CombatAwareness.holding() || !playerNear) return;
        boolean cleared = event.dead.containsAll(event.wave);
        if (event.rift.waveDue(now(), cleared) && now() >= event.nextWaveAttempt) {
            event.nextWaveAttempt = now() + 100;
            if (spawnWave(player, event)) event.rift.waveSpawned();
        }
    }
    private void destroyRift(ServerPlayer player, Encounter event, AnomalousDeviceEntity device) {
        event.sealedReward = ItemStack.EMPTY;
        event.riftAbandonWarned = false;
        event.expiredNotified = true;
        event.expires = now();
        device.markDestroyed();
        EventAnomalyFields.remove(level, fieldOwner(event));
        clearMarker();
        level.playSound(null, device.blockPosition(), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE,
                SoundSource.AMBIENT, 0.7F, 0.9F);
        LogUtils.getLogger().info("[Rare event] RIFT destroyed (abandoned) at {} session={}", event.anchor, session);
        player.displayClientMessage(Component.literal("Мутанты уничтожили установку. Награда потеряна."), true);
    }
    /**
     * Hidden mutant spawn around the installation. A candidate only needs
     * occluded ground: a path to the player is preferred but a mutant that
     * remembers its threat keeps pursuing even over rough terrain, so a failed
     * path no longer cancels the whole wave.
     */
    private boolean spawnWave(ServerPlayer player, Encounter event) {
        List<MutantEntity> staged = new ArrayList<>();
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        List<String> waveMutants = RaidEventBalance.riftWaveMutants(locationLevel, event.rift.waves());
        for (int i = 0; i < waveMutants.size(); i++) {
            String kindId = waveMutants.get(i);
            var type = MutantContent.find("mutant_" + kindId).type().get();
            MutantEntity mutant = null;
            // First pass keeps the navigable ground preference, the fallback accepts occluded spots without a path.
            for (boolean requirePath : new boolean[]{true, false}) {
                for (int attempt = 0; attempt < 48 && mutant == null; attempt++) {
                    double angle = level.random.nextDouble() * Math.PI * 2;
                    double distance = 24 + level.random.nextDouble() * (attempt < 24 ? 16 : 36);
                    Vec3 point = placement.ground(event.anchor.x + Math.cos(angle) * distance,
                            event.anchor.z + Math.sin(angle) * distance, false);
                    if (point == null || !placement.canSpawnRiftMutant(point, type.getHeight())) continue;
                    var candidate = type.create(level);
                    if (candidate == null) return false;
                    candidate.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360, 0);
                    if (!level.noCollision(candidate) || staged.stream().anyMatch(other -> other.getBoundingBox().intersects(candidate.getBoundingBox()))) continue;
                    var path = candidate.getNavigation().createPath(player.blockPosition(), 2);
                    if (requirePath && (path == null || !path.canReach())) continue;
                    candidate.setPersistenceRequired();
                    TaczSimulationAdapter.configureMovement(candidate);
                    candidate.rememberThreat(player);
                    if (path != null) candidate.getNavigation().moveTo(path, 1.2);
                    mutant = candidate;
                    break;
                }
                if (mutant != null) break;
            }
            if (mutant == null) return false; // No staged entities have been added yet.
            staged.add(mutant);
        }
        List<UUID> added = new ArrayList<>();
        for (var mutant : staged) {
            if (!add(mutant, event)) {
                for (UUID id : added) { adapter.remove(id); event.entities.remove(id); }
                return false;
            }
            added.add(mutant.getUUID());
        }
        event.wave.clear();
        event.wave.addAll(added);
        LogUtils.getLogger().info("[Rare event] RIFT wave {} spawned {} mutants at {} session={}",
                event.rift.waves() + 1, added.size(), event.anchor, session);
        level.playSound(null, event.anchor.x, event.anchor.y + 1, event.anchor.z, RaidEventSounds.RIFT_WAVE.get(),
                SoundSource.AMBIENT, .35F, 1);
        CombatAwareness.investigateNoise(level, event.anchor, 160);
        return true;
    }
    public static void interactDevice(ServerPlayer player, AnomalousDeviceEntity device) {
        RaidEventDirector director = forEntity(device);
        if (director == null || director.encounter == null || !director.owner.equals(player.getUUID())
                || !player.isAlive() || player.isSpectator() || !AgropromRaid.isActive(player)
                || player.distanceToSqr(device) > 25 || !player.hasLineOfSight(device)) return;
        Encounter event = director.encounter;
        if (event.claimed || director.now() >= event.expires) return;
        if (event.kind == RaidEventRules.Kind.UNSTABLE) {
            event.claimed = true; // Consume the world reward before issuing the item.
            ItemStack reward = event.sealedReward;
            if (give(player, reward)) {
                playCasePickupSound(player, device, reward);
            }
            event.sealedReward = ItemStack.EMPTY;
            director.adapter.remove(device.getUUID());
            event.entities.remove(device.getUUID());
            event.crate = null;
            director.clearMarker();
        } else if (event.kind == RaidEventRules.Kind.RIFT) {
            if (event.rift.destroyed()) {
                player.displayClientMessage(Component.literal("Установка уничтожена мутантами."), true);
                return;
            }
            if (event.rift.claim()) {
                event.claimed = true;
                ItemStack reward = event.sealedReward;
                if (give(player, reward)) {
                    playCasePickupSound(player, device, reward);
                }
                com.raidpack.achievement.ProjectYAchievements.onRiftClaimed(player);
                director.clearMarker();
            } else if (event.rift.ready()) return;
            else if (CombatAwareness.holding()) player.displayClientMessage(Component.literal("Стабилизация недоступна во время выброса."), true);
            else if (!event.enemiesDead()) player.displayClientMessage(Component.literal("Сначала устраните охрану установки."), true);
            else if (event.rift.start(director.now(), true)) {
                event.expires = Math.max(event.expires, director.now() + 10 * RaidEventRules.MINUTE);
                device.startPresentation();
                director.level.playSound(null, device.blockPosition(), RaidEventSounds.RIFT_START.get(), SoundSource.AMBIENT, .5F, 1);
            }
        }
    }
    private boolean createAssistance(ServerPlayer player, Encounter event) {
        List<Vec3> points = new ArrayList<>();
        double angle = level.random.nextDouble() * Math.PI * 2;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        // The map pin sits at the bodies. The patrol holds the approaches to them.
        for (double[] offset : new double[][]{{0, 0}, {-3, 2}, {2, -3}, {8, -3}, {6, 6}, {-8, 2}}) {
            Vec3 point = slot(event, offset[0] * cos - offset[1] * sin,
                    offset[0] * sin + offset[1] * cos, false);
            if (point == null) return false;
            points.add(point);
        }
        if (!placement.battleLine(points.get(0), points.get(3))) return false;

        Faction enemy = level.random.nextBoolean() ? Faction.BANDIT : Faction.MILITARY;
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        RaidEventBalance.Squad enemies = RaidEventBalance.assistEnemies(locationLevel);
        for (int i = 3; i < points.size(); i++) {
            if (fighter(event, points.get(i), enemy, i == 3 ? enemies.leader() : enemies.member(),
                    enemy.memberTitle()) == null) return false;
        }

        RaidEventBalance.Squad stalkers = RaidEventBalance.missingStalkers();
        List<ItemStack> artifacts = RaidEventLoot.assistanceArtifacts(level, locationLevel);
        int evidenceBody = level.random.nextInt(3);
        ItemStack evidence = new ItemStack(ExampleMod.LOOT_PDA.get());
        evidence.getOrCreateTag().putUUID(ASSISTANCE_EVIDENCE, event.assistance.evidenceId());
        int artifact = 0;
        for (int i = 0; i < 3; i++) {
            Vec3 point = points.get(i);
            SquadRank rank = i == 0 ? stalkers.leader() : stalkers.member();
            AutoGunOperator appearance = prepareFighter(point, Faction.STALKER, rank, Faction.STALKER.memberTitle());
            appearance.yBodyRot = appearance.getYRot();

            SimpleContainer loot = new SimpleContainer(NpcSupplies.SLOTS);
            NpcLootTable.fill(loot, appearance, rank, Faction.STALKER, level);
            // The scene has a single evidence PDA instead of ordinary cache clues.
            for (int slot = 0; slot < loot.getContainerSize(); slot++) {
                if (loot.getItem(slot).is(ExampleMod.LOOT_PDA.get())) loot.removeItemNoUpdate(slot);
            }
            appearance.getPersistentData().put(NpcSupplies.KEY,
                    NpcSupplies.prepare(appearance, rank.templateId(), Faction.STALKER, loot));
            var corpse = CorpseSpawnEvents.createNpcCorpse(appearance, level);
            if (corpse == null) return false;
            corpse.reserveLoot();
            if (!corpse.addLoot(i == evidenceBody ? evidence : artifacts.get(artifact++)).isEmpty()) return false;
            if (i == evidenceBody) corpse.whenLootTaken(RaidEventDirector::onAssistanceEvidenceTaken);
            corpse.settleBeforeSpawn();
            if (corpse.position().distanceToSqr(point) > 9 || !add(corpse, event)) return false;
        }
        chunks.retain(BlockPos.containing(event.anchor));
        CorpseSpawnEvents.enforceCap(level);
        return true;
    }
    private void announce(ServerPlayer player, Encounter event) {
        String speaker = switch (event.kind) {
            case ROAMER -> "Общий канал";
            case LUCKY, ASSIST, RUNNER -> UNKNOWN_STALKER;
            default -> "";
        };
        String message = switch (event.kind) {
            case ROAMER ->
                    "Если есть кто рядом - подваливайте. Могу продать всякое навесное для ваших стволов. Мои координаты - "
                            + coordinates(event.anchor);
            case LUCKY ->
                    "Обшмонал тут одного доходягу. Всё не унесу, так что могу поделиться со скидкой. Сейчас нахожусь на "
                            + coordinates(event.anchor);
            case ASSIST -> "Сталкер, мой отряд замолчал где-то рядом с тобой. Проверь, что там, — с деньгами не обману.";
            case RUNNER -> Component.translatable("g4.event.announce_runner").getString();
            default -> "";
        };
        if (!message.isEmpty()) radio(player, speaker, message);
        // The flyover is the only cue until the crate has touched ground.
        if (event.kind == RaidEventRules.Kind.RUNNER) publishMarker(event, new Vec3(event.runnerAreaX, 0, event.runnerAreaZ), speaker, message);
        else if (event.kind != RaidEventRules.Kind.AIRDROP) publishMarker(event, event.anchor, speaker, message);
    }
    private void publishMarker(Encounter event, Vec3 position, String speaker, String message) {
        ServerPlayer player = ownerPlayer();
        if (player == null) return;
        event.markerLive = true;
        BlockPos point = BlockPos.containing(position);
        String label = markerLabel(event.kind);
        int radius = switch (event.kind) {
            case ASSIST -> SQUAD_SEARCH_RADIUS;
            case UNSTABLE -> AnomalousEventRules.BACKGROUND_RADIUS;
            case RUNNER -> event.runnerFound ? 0 : RaidIntelRules.SEARCH_RADIUS;
            default -> 0;
        };
        if (radius > 0 && event.kind != RaidEventRules.Kind.RUNNER) {
            // Both the PDA and the companion map receive only the reported area.
            point = new BlockPos(searchCenter(point.getX()), 0, searchCenter(point.getZ()));
        }
        if (event.hotZone != null) {
            label += " — " + event.hotZone.title();
            radius = event.hotZone.radius();
        }
        String kind = event.kind.name().toLowerCase(Locale.ROOT);
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                "rare_event_" + kind + "_" + event.started, kind, label,
                point.getX(), point.getY(), point.getZ(), radius, speaker, message);
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(markerSource(),
                level.dimension().location().toString(), List.of(marker)));
    }

    private static int searchCenter(int coordinate) {
        return Math.floorDiv(coordinate, SEARCH_GRID) * SEARCH_GRID + SEARCH_GRID / 2;
    }
    private void clearMarker() {
        Encounter event = encounter;
        if (event == null || !event.markerLive) return;
        event.markerLive = false;
        ServerPlayer player = ownerPlayer();
        if (player != null) ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(markerSource(),
                level.dimension().location().toString(), List.of()));
    }
    private ServerPlayer ownerPlayer() {
        return level.getServer() == null ? null : level.getServer().getPlayerList().getPlayer(owner);
    }
    private static String markerLabel(RaidEventRules.Kind kind) {
        return switch (kind) {
            case AIRDROP -> "Военный груз";
            case ROAMER -> "Караванщик";
            case LUCKY -> UNKNOWN_STALKER;
            case RUNNER -> UNKNOWN_STALKER;
            case CONVOY -> UNKNOWN_STALKER;
            case ASSIST -> "Последняя позиция отряда";
            case RIFT -> "Аномальный разлом";
            case UNSTABLE -> "Нестабильный контейнер";
            case HOTZONE -> "Охраняемая зона";
            case SCIENTISTS -> "Отряд учёных";
            case AMBUSH -> "Засада бандитов";
            case HIT -> "Облава";
        };
    }
    private void tickDrop(Encounter event) {
        if (!(level.getEntity(event.crate) instanceof LootBackpackEntity crate)) return;
        if (!CombatAwareness.holding()) for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator guard && guard.getTarget() == null)
                adapter.move(guard.getUUID(), position(hold.getValue()));
        }
        if (crate.onGround() && !event.landed) {
            event.landed = true;
            if (!crate.isEmpty() && !event.claimed) publishMarker(event, crate.position(), "", "");
            simulation.attract(position(crate.position()), 320, 6 * RaidEventRules.MINUTE, 3);
            // Only immediate impact witnesses investigate as raw noise; distant squads converge via simulation.attract.
            CombatAwareness.investigateNoise(level, crate.position(), 64);
        }
        if (event.landed && crate.isEmpty()) {
            event.claimed = true;
            clearMarker();
            simulation.clearAttraction();
            return;
        }
    }
    private void tickRoamer(Encounter event) {
        if (!(living(event.trader) instanceof TraderEntity trader)) return;
        var nearby = level.getNearestPlayer(trader, 14);
        if (nearby != null || now() < event.tradingUntil) {
            trader.getNavigation().stop();
            if (nearby != null) trader.getLookControl().setLookAt(nearby, 20, 20);
            return;
        }
        if (now() < event.nextWander) return;
        event.nextWander = now() + 2 * RaidEventRules.MINUTE;
        double angle = level.random.nextDouble() * Math.PI * 2;
        Vec3 point = placement.ground(event.anchor.x + Math.cos(angle) * 6, event.anchor.z + Math.sin(angle) * 6, true);
        if (point != null && Math.abs(point.y - trader.getY()) < 3) trader.getNavigation().moveTo(point.x, point.y, point.z, .65);
    }
    private net.minecraft.world.entity.LivingEntity living(UUID id) {
        return id != null && level.getEntity(id) instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive() ? living : null;
    }
    public static void openTrade(ServerPlayer player, Entity contact) {
        RaidEventDirector director = forEntity(contact);
        if (director == null || !director.validTrade(player, contact)) return;
        if (director.encounter.kind == RaidEventRules.Kind.RUNNER) {
            if (director.carriesRunnerCase(player, director.encounter)) director.deliverRunner(player, director.encounter);
            return;
        }
        if (contact instanceof Mob mob) mob.getNavigation().stop();
        director.encounter.tradingUntil = director.now() + 600;
        director.syncTrade(player);
    }
    public static boolean canLoot(LootBackpackEntity crate, ServerPlayer player) {
        RaidEventDirector director = forEntity(crate);
        return director != null && director.encounter != null && director.encounter.kind == RaidEventRules.Kind.AIRDROP
                && crate.getUUID().equals(director.encounter.crate) && director.level == player.serverLevel()
                && director.owner.equals(player.getUUID()) && player.isAlive() && AgropromRaid.isActive(player);
    }

    public static void captureAirdrop(LootBackpackEntity crate, ServerPlayer player) {
        RaidEventDirector director = forEntity(crate);
        if (director == null || !canLoot(crate, player) || !crate.onGround() || !crate.stillValid(player)) return;
        Encounter event = director.encounter;
        if (!event.claimed) {
            event.claimed = true;
            director.clearMarker();
            director.simulation.clearAttraction();
        }
        if (com.raidpack.pda.RaidRatingRewards.eligible(player)) {
            if (com.raidpack.pda.RaidRatingRewards.claim(crate.getPersistentData())) {
                com.raidpack.pda.RaidRatingRewards.award(player, com.raidpack.pda.RaidRatingRewards.AIRDROP);
            }
            com.raidpack.achievement.ProjectYAchievements.onAirdropCaptured(player);
        }
    }
    private boolean validTrade(ServerPlayer player, Entity contact) {
        Encounter event = encounter;
        if (event == null || contact == null || !contact.isAlive() || !contact.getUUID().equals(event.trader)
                || !owner.equals(player.getUUID()) || player.serverLevel() != level || !player.isAlive()
                || !AgropromRaid.isActive(player) || now() >= event.expires
                || player.distanceToSqr(contact) > TraderTrade.INTERACT_RANGE * TraderTrade.INTERACT_RANGE
                || !player.hasLineOfSight(contact)) return false;
        if (contact instanceof Mob mob && (mob.getTarget() != null
                || mob.getLastHurtByMob() != null && mob.tickCount - mob.getLastHurtByMobTimestamp() < 200)) {
            if (event.kind != RaidEventRules.Kind.RUNNER) {
                ProjectYNotifications.notify(player, "Сначала разберёмся с противником, потом поторгуем.");
            }
            return false;
        }
        return true;
    }
    private void syncTrade(ServerPlayer player) {
        ModNetworking.sendToPlayer(player, new OpenFieldTradePacket(encounter.traderId, ProjectYCurrency.getRoubles(player),
                encounter.stock.values().stream().filter(stock -> stock.left > 0).map(Stock::snapshot).toList()));
    }
    private static void buy(ServerPlayer player, FieldTrade.Request request) {
        RaidEventDirector director = CHANNELS.get(RaidEventRules.Channel.CONTACT);
        if (director == null || director.encounter == null) return;
        Encounter event = director.encounter;
        if (!event.traderId.equals(request.traderId()) || !director.validTrade(player, director.level.getEntity(event.trader))) return;
        Stock stock = event.stock.get(request.offerId());
        if (stock == null || stock.left <= 0) { director.syncTrade(player); return; }
        if (ProjectYCurrency.getRoubles(player) < stock.offer.price()) {
            ProjectYNotifications.notify(player, "Не хватает рублей: нужно " + stock.offer.price() + " ₽.");
            director.syncTrade(player); return;
        }
        // All checks and the decrement run on the server thread before handing over anything.
        stock.left--;
        ProjectYCurrency.addRoubles(player, -stock.offer.price());
        give(player, stock.offer.stack());
        com.raidpack.achievement.ProjectYAchievements.onFieldTradeCompleted(player);
        event.tradingUntil = director.now() + 600;
        director.syncTrade(player);
        if (event.kind == RaidEventRules.Kind.LUCKY) radio(player, UNKNOWN_STALKER, "По рукам. И не светись по дороге.");
    }
    private static boolean give(ServerPlayer player, ItemStack stack) {
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
            return false;
        }
        return true;
    }

    private static void playCasePickupSound(ServerPlayer player, AnomalousDeviceEntity device, ItemStack reward) {
        if (reward.isEmpty()) return;
        player.serverLevel().playSound(null, device.getX(), device.getY() + 0.4D, device.getZ(),
                ItemPickupCatalog.sound(reward), SoundSource.PLAYERS, 0.70F, 1.0F);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
        RaidEventDirector current = forEntity(entity);
        if (current == null || current.encounter == null || current.level != event.getLevel()
                || !entity.getPersistentData().hasUUID(SESSION)
                || !current.session.equals(entity.getPersistentData().getUUID(SESSION))
                || !current.encounter.entities.contains(entity.getUUID())) {
            event.setCanceled(true); entity.discard(); return;
        }
        if (entity instanceof Mob mob && !(entity instanceof CorpseEntity)) {
            TaczSimulationAdapter.configureMovement(mob);
            FieldContactWaitGoal.install(mob);
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void died(LivingDeathEvent event) {
        RaidEventDirector current = forEntity(event.getEntity());
        if (current != null) {
            current.encounter.dead.add(event.getEntity().getUUID());
            if (current.encounter.kind == RaidEventRules.Kind.HOTZONE
                    && current.encounter.enemiesDead()) {
                current.completeHotZoneSweep(current.ownerPlayer(), current.encounter, event.getEntity());
            }
        }
    }

    private void tickHotZone(ServerPlayer player, Encounter event) {
        if (event.hotZone == null) return;
        if (!event.hotZoneProgress.cleared()) {
            for (UUID id : event.enemies) {
                if (event.dead.contains(id)) continue;
                Entity entity = level.getEntity(id);
                if (entity != null && !entity.isAlive()) {
                    event.dead.add(id);
                }
            }
            if (event.enemiesDead()) {
                completeHotZoneSweep(player, event, null);
            } else if (!CombatAwareness.holding()) {
                double maxLeashSqr = Math.pow(event.hotZone.radius() + 20, 2);
                for (var hold : event.holds.entrySet()) {
                    if (living(hold.getKey()) instanceof AutoGunOperator npc) {
                        boolean strayedFar = npc.position().distanceToSqr(event.anchor) > maxLeashSqr
                                && !(npc.getTarget() instanceof net.minecraft.world.entity.player.Player);
                        if (strayedFar) {
                            npc.setTarget(null);
                        }
                        if (npc.getTarget() == null) {
                            adapter.move(npc.getUUID(), position(hold.getValue()));
                        }
                    }
                }
            }
        }
        refreshHotZoneStashState(player, event);
    }

    /** Clears the red perimeter when the last guard falls and places a PDA pointing at this site's stash. */
    private void completeHotZoneSweep(ServerPlayer player, Encounter event, Entity lastVictim) {
        if (event == null || event.kind != RaidEventRules.Kind.HOTZONE
                || event.hotZone == null || !event.hotZoneProgress.markCleared()) {
            return;
        }
        refreshHotZoneStashState(player, event);
        if (event.hotZoneProgress.marker() == HotZones.MarkerMode.NONE) {
            clearMarker();
        }
        ItemStack navodka = createHotZonePda(player, event);
        if (navodka.isEmpty()) return;
        // Put the lead inside the last guard's corpse inventory (before CorpseSpawnEvents runs at LOWEST);
        // fall back to a world drop only if the entity does not spawn a lootable corpse or is full.
        if (!placeHotZonePdaInCorpseSupplies(lastVictim, navodka)) {
            Vec3 position = lastVictim != null ? lastVictim.position() : event.anchor;
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(
                    level, position.x, position.y + 0.4D, position.z, navodka));
        }
    }

    private ItemStack createHotZonePda(ServerPlayer player, Encounter event) {
        String raidSession = player != null ? com.raidpack.extraction.RaidDiscovery.activeSession(player) : "";
        ItemStack navodka = new ItemStack(ExampleMod.LOOT_PDA.get());
        if (!raidSession.isBlank()) {
            RaidIntelData.bindHotZone(navodka, raidSession, event.hotZone.title());
            if (event.hotZoneProgress.stashFound()) {
                RaidIntelData.markFound(navodka);
            }
        }
        return navodka;
    }

    private static void stripOrdinaryPda(Mob mob) {
        CompoundTag state = mob.getPersistentData().getCompound(NpcSupplies.KEY);
        if (state.isEmpty()) return;
        SimpleContainer loot = NpcSupplies.readLoot(state);
        boolean changed = false;
        for (int i = 0; i < loot.getContainerSize(); i++) {
            if (loot.getItem(i).is(ExampleMod.LOOT_PDA.get())) {
                loot.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        if (changed) {
            NpcSupplies.writeLoot(state, loot);
            mob.getPersistentData().put(NpcSupplies.KEY, state);
        }
    }

    private static boolean placeHotZonePdaInCorpseSupplies(Entity victim, ItemStack navodka) {
        if (!(victim instanceof Mob mob) || !RaidSquadDirector.usesCorpseLoot(mob)) return false;
        CompoundTag state = mob.getPersistentData().getCompound(NpcSupplies.KEY);
        if (state.isEmpty()) return false;
        SimpleContainer loot = NpcSupplies.readLoot(state);
        for (int i = 0; i < loot.getContainerSize(); i++) {
            if (loot.getItem(i).is(ExampleMod.LOOT_PDA.get())) {
                loot.setItem(i, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < loot.getContainerSize(); i++) {
            if (loot.getItem(i).isEmpty()) {
                loot.setItem(i, navodka);
                NpcSupplies.writeLoot(state, loot);
                mob.getPersistentData().put(NpcSupplies.KEY, state);
                return true;
            }
        }
        return false;
    }

    private void refreshHotZoneStashState(ServerPlayer player, Encounter event) {
        if (event == null || event.hotZone == null || event.hotZoneProgress.stashFound()) return;
        BlockPos stash = event.hotZone.stash();
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        boolean destroyed = level.hasChunk(stash.getX() >> 4, stash.getZ() >> 4)
                && !RaidCrateLoot.isLootCrate(level.getBlockState(stash).getBlock());
        if (!storage.hasHistory(stash) && !destroyed && !storage.isEmptyAt(stash)) return;
        boolean wasRevealed = event.hotZoneProgress.stashRevealed();
        if (!event.hotZoneProgress.markStashFound()) return;
        if (event.hotZoneProgress.marker() == HotZones.MarkerMode.NONE) {
            clearMarker();
        }
        if (player != null) {
            markOwnedHotZonePdasFound(player);
            if (wasRevealed && !destroyed) {
                com.raidpack.achievement.ProjectYAchievements.onTipStashOpened(player);
            } else if (wasRevealed && destroyed) {
                ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH,
                        Component.translatable("raid.raidpack.stash_gone"));
            }
        }
    }

    private void publishHotZoneStashMarker(Encounter event) {
        ServerPlayer player = ownerPlayer();
        if (player == null || event.hotZone == null) return;
        event.markerLive = true;
        BlockPos stash = event.hotZone.stash();
        String label = "Тайник — " + event.hotZone.title();
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                "rare_event_hotzone_stash_" + event.started, "hotzone_stash", label,
                stash.getX(), stash.getY(), stash.getZ(), 0, "", "");
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(markerSource(),
                level.dimension().location().toString(), List.of(marker)));
    }

    /** Handles reading the dedicated hot-zone stash PDA (from hand or inventory context menu). */
    public static void readHotZoneIntel(ServerPlayer player, ItemStack stack) {
        if (player == null || !RaidIntelData.isHotZone(stack)) return;
        RaidEventDirector director = CHANNELS.get(RaidEventRules.Channel.HOTZONE);
        String activeSession = com.raidpack.extraction.RaidDiscovery.activeSession(player);
        if (director == null || director.encounter == null
                || director.encounter.kind != RaidEventRules.Kind.HOTZONE
                || director.encounter.hotZone == null
                || !director.owner.equals(player.getUUID())
                || director.level != player.serverLevel()
                || !AgropromRaid.isActive(player)
                || activeSession.isBlank()
                || !activeSession.equals(RaidIntelData.session(stack))) {
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.MAP,
                    Component.translatable("raid.raidpack.intel_expired"));
            return;
        }
        Encounter event = director.encounter;
        director.refreshHotZoneStashState(player, event);
        if (event.hotZoneProgress.stashFound()) {
            RaidIntelData.markRead(stack);
            RaidIntelData.markFound(stack);
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH,
                    Component.translatable("raid.raidpack.stash_already_looted"));
            return;
        }
        boolean newlyRevealed = event.hotZoneProgress.revealStash();
        RaidIntelData.markRead(stack);
        if (event.hotZoneProgress.marker() == HotZones.MarkerMode.STASH) {
            director.publishHotZoneStashMarker(event);
        }
        if (newlyRevealed) {
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH,
                    Component.translatable("raid.raidpack.hotzone_intel_received"));
        }
    }

    /** Refreshes hot-zone stash completion immediately when the player opens a loot container. */
    public static void onLootContainerOpened(ServerPlayer player) {
        if (player == null) return;
        RaidEventDirector director = CHANNELS.get(RaidEventRules.Channel.HOTZONE);
        if (director == null || director.encounter == null
                || director.encounter.kind != RaidEventRules.Kind.HOTZONE
                || !director.owner.equals(player.getUUID())
                || director.level != player.serverLevel()) return;
        director.refreshHotZoneStashState(player, director.encounter);
    }

    /** Keeps hot-zone PDAs inside opened corpses/containers synced with the stash's found state. */
    public static void syncHotZonePdaState(ServerPlayer player, ItemStack stack) {
        if (player == null || !RaidIntelData.isHotZone(stack) || RaidIntelData.isFound(stack)) return;
        RaidEventDirector director = CHANNELS.get(RaidEventRules.Channel.HOTZONE);
        String activeSession = com.raidpack.extraction.RaidDiscovery.activeSession(player);
        if (director == null || director.encounter == null
                || director.encounter.kind != RaidEventRules.Kind.HOTZONE
                || !director.owner.equals(player.getUUID())
                || director.level != player.serverLevel()
                || activeSession.isBlank()
                || !activeSession.equals(RaidIntelData.session(stack))) return;
        if (director.encounter.hotZoneProgress.stashFound()) {
            RaidIntelData.markFound(stack);
        }
    }

    private static void markOwnedHotZonePdasFound(ServerPlayer player) {
        String activeSession = com.raidpack.extraction.RaidDiscovery.activeSession(player);
        if (activeSession.isBlank()) return;
        boolean changed = false;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (RaidIntelData.isHotZone(stack) && activeSession.equals(RaidIntelData.session(stack))
                    && !RaidIntelData.isFound(stack)) {
                RaidIntelData.markFound(stack);
                changed = true;
            }
        }
        var backpack = ProjectYBackpackInventory.of(player);
        boolean backpackChanged = false;
        for (int slot = 0; slot < backpack.getContainerSize(); slot++) {
            ItemStack stack = backpack.getItem(slot);
            if (RaidIntelData.isHotZone(stack) && activeSession.equals(RaidIntelData.session(stack))
                    && !RaidIntelData.isFound(stack)) {
                RaidIntelData.markFound(stack);
                backpackChanged = true;
                changed = true;
            }
        }
        if (backpackChanged) backpack.setChanged();
        if (changed) {
            player.getInventory().setChanged();
            player.containerMenu.broadcastChanges();
        }
    }
    @SubscribeEvent
    public static void pickedUp(PlayerEvent.ItemPickupEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) onAssistanceEvidenceTaken(player, event.getStack());
    }
    private static void onAssistanceEvidenceTaken(ServerPlayer player, ItemStack stack) {
        RaidEventDirector current = CHANNELS.get(RaidEventRules.Channel.COMBAT);
        if (current == null || current.encounter == null || current.encounter.assistance == null
                || !player.getUUID().equals(current.owner) || player.serverLevel() != current.level
                || !AgropromRaid.isActive(player) || !player.isAlive() || player.isSpectator()
                || !stack.is(ExampleMod.LOOT_PDA.get()) || stack.getTag() == null
                || !stack.getTag().hasUUID(ASSISTANCE_EVIDENCE)) return;
        UUID evidence = stack.getTag().getUUID(ASSISTANCE_EVIDENCE);
        if (!current.encounter.assistance.claim(evidence, current.now())) return;
        com.raidpack.pda.RaidRatingRewards.award(player, com.raidpack.pda.RaidRatingRewards.ASSISTANCE);
        current.clearMarker();
        com.raidpack.achievement.ProjectYAchievements.onSquadAssistCompleted(player);
        radio(player, UNKNOWN_STALKER,
                "Принял. Отбой. Спасибо, сталкер. Всё, что при них, — твоё.");
    }
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        RaidEventDirector current = forEntity(event.getTarget());
        if (event.getLevel().isClientSide || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player) || current == null || current.encounter == null) return;
        Encounter active = current.encounter;
        UUID id = event.getTarget().getUUID();
        if (!active.entities.contains(id) || !player.getUUID().equals(current.owner)) return;
        if (id.equals(active.trader)) {
            event.setCanceled(true); event.setCancellationResult(InteractionResult.CONSUME);
            openTrade(player, event.getTarget());
        }
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("raidpack").requires(source -> source.hasPermission(2))
                .then(Commands.literal("events")
                        .then(Commands.literal("status").executes(context -> {
                            String convoyStatus = ConvoyEventDirector.statusLine();
                            String sciStatus = ScientistScanDirector.statusLine();
                            String ambushStatus = BanditAmbushDirector.statusLine();
                            String hitStatus = HitSquadDirector.statusLine();
                            if (CHANNELS.isEmpty() && convoyStatus == null && sciStatus == null && ambushStatus == null && hitStatus == null) context.getSource().sendSuccess(
                                    () -> Component.literal("События: рейд не активен."), false);
                            else {
                                for (var director : CHANNELS.values()) context.getSource().sendSuccess(
                                        () -> Component.literal(director.status()), false);
                                if (convoyStatus != null) context.getSource().sendSuccess(
                                        () -> Component.literal(convoyStatus), false);
                                if (sciStatus != null) context.getSource().sendSuccess(
                                        () -> Component.literal(sciStatus), false);
                                if (ambushStatus != null) context.getSource().sendSuccess(
                                        () -> Component.literal(ambushStatus), false);
                                if (hitStatus != null) context.getSource().sendSuccess(
                                        () -> Component.literal(hitStatus), false);
                            }
                            return 1;
                        }))
                        .then(Commands.literal("spawn").then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        List.of("airdrop", "roamer", "lucky", "assist", "rift", "unstable", "hotzone", "convoy", "runner", "scientists", "ambush", "hit"), builder))
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    try {
                                        var kind = RaidEventRules.Kind.valueOf(StringArgumentType.getString(context, "kind").toUpperCase(Locale.ROOT));
                                        if (kind == RaidEventRules.Kind.CONVOY) {
                                            if (ConvoyEventDirector.spawnNow(player)) return 1;
                                            context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                    + ConvoyEventDirector.lastError()));
                                            return 0;
                                        }
                                        if (kind == RaidEventRules.Kind.SCIENTISTS) {
                                            if (ScientistScanDirector.spawnNow(player, null)) return 1;
                                            context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                    + ScientistScanDirector.lastError()));
                                            return 0;
                                        }
                                        if (kind == RaidEventRules.Kind.AMBUSH) {
                                            if (BanditAmbushDirector.spawnNow(player)) {
                                                context.getSource().sendSuccess(
                                                        () -> Component.translatable("g4.event.ambush.cmd_given",
                                                                BanditAmbushDirector.lastError()), false);
                                                return 1;
                                            }
                                            context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                    + BanditAmbushDirector.lastError()));
                                            return 0;
                                        }
                                        if (kind == RaidEventRules.Kind.HIT) {
                                            if (HitSquadDirector.spawnNow(player)) return 1;
                                            context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                    + HitSquadDirector.lastError()));
                                            return 0;
                                        }
                                        RaidEventDirector current = CHANNELS.get(kind.channel);
                                        if (current != null && current.owner.equals(player.getUUID()) && AgropromRaid.isActive(player)
                                                && current.spawn(player, kind)) return 1;
                                        context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                + (current == null ? "нет активного рейда" : current.lastResult)
                                                + ". Лимит выбранной категории и безопасное появление действуют и для команды."));
                                    } catch (IllegalArgumentException error) {
                                        context.getSource().sendFailure(Component.translatable("g4.event.cmd_kinds"));
                                    }
                                    return 0;
                                })
                                .then(Commands.argument("branch", StringArgumentType.word())
                                        .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                List.of("lost", "repair", "scan", "1", "2", "3"), builder))
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            String kindArg = StringArgumentType.getString(context, "kind");
                                            if (!"scientists".equalsIgnoreCase(kindArg)) {
                                                context.getSource().sendFailure(Component.literal("Уточнение ветки доступно только для scientists."));
                                                return 0;
                                            }
                                            var branch = ScientistScanRules.parseBranch(StringArgumentType.getString(context, "branch"));
                                            if (branch == null) {
                                                context.getSource().sendFailure(Component.literal("Ветки: lost (1), repair (2), scan (3)."));
                                                return 0;
                                            }
                                            if (ScientistScanDirector.spawnNow(player, branch)) return 1;
                                            context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                    + ScientistScanDirector.lastError()));
                                            return 0;
                                        }))))));
    }
    private String status() {
        String base = channel + ": " + lastResult + " active=" + (encounter == null ? "none" : encounter.kind)
                + " used=" + schedule.used() + " next="
                + Math.max(0, (Math.max(schedule.nextCheck(), RaidEventSavedData.get(level).nextAllowed(channel)) - now()) / 20) + "s";
        if (encounter != null && encounter.kind == RaidEventRules.Kind.HOTZONE) {
            int total = encounter.enemies.size();
            int alive = Math.max(0, total - encounter.dead.size());
            String stashState = encounter.hotZoneProgress.stashFound() ? "found"
                    : encounter.hotZoneProgress.stashRevealed() ? "marked" : "hidden";
            return base + " guards=" + alive + "/" + total + " stash=" + stashState;
        }
        return base;
    }
    private static String shortId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 16); }
    private static Position position(Vec3 vector) { return new Position(vector.x, vector.y, vector.z); }
    private static String coordinates(Vec3 vector) { return ProjectYQuestDirector.formatTarget(BlockPos.containing(vector)); }
    private static void radio(ServerPlayer player, String sender, String text) { ProjectYNotifications.radio(player, sender, text); }
}
