package com.example.examplemod.ai.events;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.EventAnomalyFields;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.ai.NpcLootTable;
import com.example.examplemod.ai.NpcSupplies;
import com.example.examplemod.ai.RankedNpcEquipment;
import com.example.examplemod.ai.SquadRank;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.compat.tacznpcs.NpcFactions;
import com.example.examplemod.ai.compat.tacznpcs.NpcNames;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.corpse.CorpseEntity;
import com.example.examplemod.ai.corpse.CorpseSpawnEvents;
import com.example.examplemod.ai.trade.TraderEntity;
import com.example.examplemod.content.discovery.DiscoveryStashLoot;
import com.example.examplemod.decor.CrateCapacity;
import com.example.examplemod.decor.DecorCrateStorage;
import com.example.examplemod.decor.RaidCrateLoot;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.inventory.ItemPickupCatalog;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenFieldTradePacket;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.SyncMapMarkersPacket;
import com.example.examplemod.pda.ProjectYQuestDirector;
import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.pda.RaidRatingRewards;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.FactionMembership;
import com.example.examplemod.simulation.api.SimulationTypes.Position;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import com.example.examplemod.trade.FieldTrade;
import com.example.examplemod.trade.TraderTrade;
import com.example.examplemod.world.RaidSpawnSafety;
import com.example.examplemod.world.StandingSurface;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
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
    private final com.example.examplemod.world.RaidEncounterChunks chunks;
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
        boolean claimed;
        UUID trader, crate;
        HotZones.Site hotZone;
        String traderId = "";
        long nextWander, tradingUntil;
        boolean landed, expiredNotified, markerLive;
        /** The vault-case tip PDA drops once, when the last hot zone guard falls. */
        boolean navodkaDropped;
        Encounter(RaidEventRules.Kind kind, Vec3 anchor, long now) {
            this.kind = kind; this.anchor = anchor;
            started = now;
            expires = now + (kind == RaidEventRules.Kind.LUCKY ? 6 : kind == RaidEventRules.Kind.AIRDROP ? 10 : 8) * RaidEventRules.MINUTE;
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
        chunks = new com.example.examplemod.world.RaidEncounterChunks(level);
        schedule = new RaidEventRules.Schedule(channel, now(), () -> level.random.nextInt(10_000));
    }
    public static void begin(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter) {
        finish();
        for (var channel : RaidEventRules.Channel.values())
            CHANNELS.put(channel, new RaidEventDirector(player, simulation, adapter, channel));
        FieldTrade.install(RaidEventDirector::buy);
    }
    /** Populate while the entry transition still covers the field. No later static rerolls. */
    public static void onRaidStarted(ServerPlayer player) {
        for (var director : CHANNELS.values()) {
            if (!director.owner.equals(player.getUUID())) continue;
            director.schedule = new RaidEventRules.Schedule(director.channel, director.now(),
                    () -> director.level.random.nextInt(10_000));
            if (director.channel == RaidEventRules.Channel.HOTZONE) {
                director.spawn(player, RaidEventRules.Kind.HOTZONE);
            } else if (RaidEventRules.prepopulated(director.channel))
                RaidEventRules.roll(director.channel, director.level.random.nextInt(10_000),
                                com.example.examplemod.world.ActiveRaidState.current().airdropEventChanceBps(),
                                com.example.examplemod.world.ActiveRaidState.current().unstableEventChanceBps())
                        .ifPresent(kind -> director.spawn(player, kind));
        }
    }
    public static void finish() {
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
        for (var director : List.copyOf(CHANNELS.values()))
            if (director.owner.equals(player.getUUID())) director.update(player);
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
                    () -> level.random.nextInt(10_000), com.example.examplemod.world.ActiveRaidState.current().airdropEventChanceBps(), com.example.examplemod.world.ActiveRaidState.current().unstableEventChanceBps()).ifPresent(kind -> spawn(player, kind));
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
            if (event.crate != null && level.getEntity(event.crate) instanceof AnomalousDeviceEntity device && device.progress() < 100) {
                device.progress(100);
            }
            clearMarker();
            if (!event.expiredNotified) {
                event.expiredNotified = true;
                if (event.trader != null && living(event.trader) != null) radio(player,
                        event.kind == RaidEventRules.Kind.LUCKY ? UNKNOWN_STALKER : "Караванщик",
                        "Сворачиваюсь. Дальше без меня.");
            }
            // Never make a contact or the container disappear in front of the player.
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(e) < 64 * 64))) cleanup();
            return;
        }
        if (event.kind == RaidEventRules.Kind.AIRDROP) { tickDrop(event); return; }
        if (event.kind == RaidEventRules.Kind.RIFT) { tickRift(player, event); return; }
        if (event.kind == RaidEventRules.Kind.UNSTABLE) return;
        if (CombatAwareness.holding()) return;
        if (event.kind == RaidEventRules.Kind.ROAMER) tickRoamer(event);
        for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator npc && npc.getTarget() == null) {
                Vec3 target = hold.getValue();
                adapter.move(npc.getUUID(), position(target));
            }
        }
        if (event.kind == RaidEventRules.Kind.LUCKY && event.dead.contains(event.trader)) cleanup();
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
        com.example.examplemod.pda.ContractLoot.markFound(vaultCase);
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
    private String fieldOwner(Encounter event) { return session + "_" + event.kind; }
    private AnomalousDeviceEntity device(Encounter event, int mode) {
        var device = AnomalousEventContent.DEVICE.get().create(level);
        if (device == null) return null;
        device.moveTo(event.anchor.x, event.anchor.y, event.anchor.z, level.random.nextFloat() * 360, 0);
        device.configure(mode);
        if (!level.noCollision(device) || !add(device, event)) return null;
        event.crate = device.getUUID();
        return device;
    }
    private boolean createRift(ServerPlayer player, Encounter event) {
        int locationLevel = QuestLocation.fromId(AgropromRaid.location(player).id()).level();
        int guardCount = RaidEventBalance.riftGuards();
        SquadRank guardRank = RaidEventBalance.riftGuardRank(locationLevel);
        double[][] offsets = {{-7, -5}, {7, -5}, {0, 8}, {-9, 3}, {9, 3}};
        List<Vec3> guards = new ArrayList<>();
        for (int i = 0; i < guardCount; i++) {
            Vec3 point = slot(event, offsets[i][0], offsets[i][1], false);
            if (point == null) return false;
            guards.add(point);
        }
        AnomalyType riftType = AnomalyType.values()[level.random.nextInt(AnomalyType.values().length)];
        AnomalyInstance anomaly = riftAnomaly(event, guards, riftType);
        if (anomaly == null) return false;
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
     * Places the doubled rift field of the rolled anomaly type: leave the
     * installation usable and do not create a field under a player or guard.
     * The guards must stand outside the six-wide field, not just its center.
     */
    private AnomalyInstance riftAnomaly(Encounter event, List<Vec3> guards, AnomalyType type) {
        for (double[] offset : new double[][]{{0, -6}, {-6, 0}, {6, 0}, {0, 6},
                {-4, -4}, {4, -4}, {-4, 4}, {4, 4}}) {
            Vec3 point = fieldGround(event, offset[0], offset[1]);
            if (point == null || Math.abs(point.y - event.anchor.y) > 2) continue;
            AnomalyInstance field = AnomalousEventRules.riftAnomaly(fieldOwner(event),
                    level.dimension().location().toString(), point, type);
            Vec3 center = field.center();
            if (guards.stream().anyMatch(guard -> Math.hypot(guard.x - center.x, guard.z - center.z) < 5.0)) continue;
            if (level.players().stream().filter(player -> !player.isSpectator())
                    .anyMatch(player -> AnomalyGround.touches(field, level, player.getBoundingBox()))) continue;
            return field;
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
        if (device(event, AnomalousDeviceEntity.UNSTABLE) == null) return false;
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
        if (!CombatAwareness.holding()) for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator guard && guard.getTarget() == null)
                adapter.move(guard.getUUID(), position(hold.getValue()));
        }
        boolean finished = event.rift.complete(now());
        device.progress(event.rift.progress(now()));
        if (finished) {
            EventAnomalyFields.remove(level, fieldOwner(event));
            event.expires = Math.max(event.expires, now() + 5 * RaidEventRules.MINUTE);
            level.playSound(null, device.blockPosition(), RaidEventSounds.RIFT_FINISH.get(), SoundSource.AMBIENT, .5F, 1);
        }
        if (CombatAwareness.holding() || player.distanceToSqr(event.anchor) > 48 * 48) return;
        boolean cleared = event.dead.containsAll(event.wave);
        if (event.rift.waveDue(now(), cleared) && now() >= event.nextWaveAttempt) {
            event.nextWaveAttempt = now() + 100;
            if (spawnWave(player, event)) event.rift.waveSpawned();
        }
    }
    /**
     * Hidden mutant spawn around the installation. A candidate only needs
     * occluded ground: a path to the player is preferred but a mutant that
     * remembers its threat keeps pursuing even over rough terrain, so a failed
     * path no longer cancels the whole wave.
     */
    private boolean spawnWave(ServerPlayer player, Encounter event) {
        List<MutantEntity> staged = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String kindId = event.rift.waves() == 0 ? "dog" : i == 3 ? "boar" : "pseudodog";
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
            if (event.rift.claim()) {
                event.claimed = true;
                ItemStack reward = event.sealedReward;
                if (give(player, reward)) {
                    playCasePickupSound(player, device, reward);
                }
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
        List<ItemStack> artifacts = RaidEventLoot.assistanceArtifacts(level);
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
            case LUCKY, ASSIST -> UNKNOWN_STALKER;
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
            default -> "";
        };
        if (!message.isEmpty()) radio(player, speaker, message);
        // The flyover is the only cue until the crate has touched ground.
        if (event.kind != RaidEventRules.Kind.AIRDROP) publishMarker(event, event.anchor, speaker, message);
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
            default -> 0;
        };
        if (radius > 0) {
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
            case ASSIST -> "Последняя позиция отряда";
            case RIFT -> "Аномальный разлом";
            case UNSTABLE -> "Нестабильный контейнер";
            case HOTZONE -> "Охраняемая зона";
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
            if (!crate.isEmpty()) publishMarker(event, crate.position(), "", "");
            simulation.attract(position(crate.position()), 320, 6 * RaidEventRules.MINUTE, 3);
            CombatAwareness.investigateNoise(level, crate.position(), 320);
        }
        if (event.landed && crate.isEmpty()) { cleanup(); return; }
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
        if (contact instanceof Mob mob) mob.getNavigation().stop();
        director.encounter.tradingUntil = director.now() + 600;
        director.syncTrade(player);
    }
    public static boolean canLoot(LootBackpackEntity crate, ServerPlayer player) {
        RaidEventDirector director = forEntity(crate);
        return director != null && director.encounter != null && director.encounter.kind == RaidEventRules.Kind.AIRDROP
                && crate.getUUID().equals(director.encounter.crate) && director.level == player.serverLevel()
                && director.owner.equals(player.getUUID()) && player.isAlive() && AgropromRaid.isActive(player)
                && director.now() < director.encounter.expires;
    }

    public static void captureAirdrop(LootBackpackEntity crate, ServerPlayer player) {
        if (!canLoot(crate, player) || !crate.onGround() || !crate.stillValid(player)
                || !com.example.examplemod.pda.RaidRatingRewards.eligible(player)) return;
        if (com.example.examplemod.pda.RaidRatingRewards.claim(crate.getPersistentData()))
            com.example.examplemod.pda.RaidRatingRewards.award(player,
                    com.example.examplemod.pda.RaidRatingRewards.AIRDROP);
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
            ProjectYNotifications.notify(player, "Сначала разберёмся с противником, потом поторгуем.");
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
            current.dropHotZoneNavodka(event.getEntity());
        }
    }

    /** The last fallen hot zone guard drops a PDA pointing at the site's stash. */
    private void dropHotZoneNavodka(Entity victim) {
        Encounter active = encounter;
        if (active == null || active.kind != RaidEventRules.Kind.HOTZONE
                || active.hotZone == null || active.navodkaDropped || !active.enemiesDead()) {
            return;
        }
        active.navodkaDropped = true;
        ItemStack navodka = new ItemStack(ExampleMod.LOOT_PDA.get());
        navodka.getOrCreateTag().putLong("project_y_hotzone_stash", active.hotZone.stash().asLong());
        Vec3 position = victim.position();
        // A guard's PDA, not a quest item: it sells to the fence like any loot PDA.
        level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(
                level, position.x, position.y + 0.4D, position.z, navodka));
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
        current.clearMarker();
        RaidRatingRewards.award(player, RaidRatingRewards.ASSISTANCE);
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
        event.getDispatcher().register(Commands.literal("projecty").requires(source -> source.hasPermission(2))
                .then(Commands.literal("events")
                        .then(Commands.literal("status").executes(context -> {
                            if (CHANNELS.isEmpty()) context.getSource().sendSuccess(
                                    () -> Component.literal("События: рейд не активен."), false);
                            else for (var director : CHANNELS.values()) context.getSource().sendSuccess(
                                    () -> Component.literal(director.status()), false);
                            return 1;
                        }))
                        .then(Commands.literal("spawn").then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        List.of("airdrop", "roamer", "lucky", "assist", "rift", "unstable", "hotzone"), builder))
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    try {
                                        var kind = RaidEventRules.Kind.valueOf(StringArgumentType.getString(context, "kind").toUpperCase(Locale.ROOT));
                                        RaidEventDirector current = CHANNELS.get(kind.channel);
                                        if (current != null && current.owner.equals(player.getUUID()) && AgropromRaid.isActive(player)
                                                && current.spawn(player, kind)) return 1;
                                        context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                + (current == null ? "нет активного рейда" : current.lastResult)
                                                + ". Лимит выбранной категории и безопасное появление действуют и для команды."));
                                    } catch (IllegalArgumentException error) {
                                        context.getSource().sendFailure(Component.literal("Виды: airdrop, roamer, lucky, assist, rift, unstable, hotzone."));
                                    }
                                    return 0;
                                })))));
    }
    private String status() {
        return channel + ": " + lastResult + " active=" + (encounter == null ? "none" : encounter.kind)
                + " used=" + schedule.used() + " next="
                + Math.max(0, (Math.max(schedule.nextCheck(), RaidEventSavedData.get(level).nextAllowed(channel)) - now()) / 20) + "s";
    }
    private static String shortId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 16); }
    private static Position position(Vec3 vector) { return new Position(vector.x, vector.y, vector.z); }
    private static String coordinates(Vec3 vector) { return ProjectYQuestDirector.formatTarget(BlockPos.containing(vector)); }
    private static void radio(ServerPlayer player, String sender, String text) { ProjectYNotifications.radio(player, sender, text); }
}
