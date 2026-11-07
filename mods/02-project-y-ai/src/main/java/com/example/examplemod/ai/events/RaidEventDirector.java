package com.example.examplemod.ai.events;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.EventAnomalyFields;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.ai.NpcSupplies;
import com.example.examplemod.ai.RankedNpcEquipment;
import com.example.examplemod.ai.SquadRank;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.compat.tacznpcs.NpcFactions;
import com.example.examplemod.ai.compat.tacznpcs.NpcNames;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.trade.TraderEntity;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenFieldTradePacket;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.SyncMapMarkersPacket;
import com.example.examplemod.pda.ProjectYQuestDirector;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.FactionMembership;
import com.example.examplemod.simulation.api.SimulationTypes.Position;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import com.example.examplemod.trade.FieldTrade;
import com.example.examplemod.trade.TraderTrade;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Independent combat and rare-contact encounters, owned by the raid simulation. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidEventDirector {
    public static final String TAG = "project_y_rare_event";
    private static final String SESSION = "project_y_event_session";
    private static final Map<RaidEventRules.Channel, RaidEventDirector> CHANNELS = new EnumMap<>(RaidEventRules.Channel.class);
    private final RaidEventRules.Channel channel;
    private final ServerLevel level;
    private final UUID owner;
    private final UUID session;
    private final SimulationRuntime simulation;
    private final TaczSimulationAdapter adapter;
    private final RaidEventPlacement placement;
    private final RaidEventRules.Schedule schedule;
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
        long expires;
        final Set<UUID> entities = new HashSet<>(), allies = new HashSet<>(), enemies = new HashSet<>(), dead = new HashSet<>();
        final Map<UUID, Vec3> holds = new LinkedHashMap<>();
        final Map<String, Stock> stock = new LinkedHashMap<>();
        final RaidEventRules.Assistance assistance = new RaidEventRules.Assistance();
        final AnomalousEventRules.Rift rift = new AnomalousEventRules.Rift();
        final Set<UUID> wave = new HashSet<>();
        ItemStack sealedReward = ItemStack.EMPTY;
        long nextWaveAttempt;
        boolean claimed;
        List<ItemStack> reward = List.of();
        UUID trader, crate;
        String traderId = "";
        long nextWander, tradingUntil;
        boolean landed, victoryNotified, expiredNotified, markerLive;
        Encounter(RaidEventRules.Kind kind, Vec3 anchor, long now) {
            this.kind = kind; this.anchor = anchor;
            expires = now + (kind == RaidEventRules.Kind.LUCKY ? 6 : kind == RaidEventRules.Kind.AIRDROP ? 10 : 8) * RaidEventRules.MINUTE;
            if (kind == RaidEventRules.Kind.RIFT || kind == RaidEventRules.Kind.UNSTABLE) expires = now + 15 * RaidEventRules.MINUTE;
            nextWander = now + 2 * RaidEventRules.MINUTE;
        }
        boolean enemiesDead() { return !enemies.isEmpty() && dead.containsAll(enemies); }
        boolean survivor() { return allies.stream().anyMatch(id -> !dead.contains(id)); }
    }

    private RaidEventDirector(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter,
                              RaidEventRules.Channel channel) {
        this.channel = channel;
        level = player.serverLevel(); owner = player.getUUID(); session = simulation.session();
        this.simulation = simulation; this.adapter = adapter;
        placement = new RaidEventPlacement(level, adapter);
        schedule = new RaidEventRules.Schedule(channel, now(), () -> level.random.nextInt(10_000));
    }
    public static void begin(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter) {
        finish();
        for (var channel : RaidEventRules.Channel.values())
            CHANNELS.put(channel, new RaidEventDirector(player, simulation, adapter, channel));
        FieldTrade.install(RaidEventDirector::buy);
    }
    public static void finish() {
        for (var director : CHANNELS.values()) director.cleanup();
        CHANNELS.clear();
        FieldTrade.clear();
    }
    private void cleanup() {
        if (encounter != null) {
            EventAnomalyFields.remove(level, fieldOwner(encounter));
            if (encounter.kind == RaidEventRules.Kind.AIRDROP) simulation.clearAttraction();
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
                    () -> level.random.nextInt(10_000)).ifPresent(kind -> spawn(player, kind));
            return;
        }
        Encounter event = encounter;
        if (event.claimed) {
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> player.distanceToSqr(e) < 64 * 64)) cleanup();
            return;
        }
        if (now() >= event.expires) {
            EventAnomalyFields.remove(level, fieldOwner(event));
            if (event.crate != null && level.getEntity(event.crate) instanceof AnomalousDeviceEntity device) device.progress(100);
            clearMarker();
            if (!event.expiredNotified) {
                event.expiredNotified = true;
                if (event.trader != null && living(event.trader) != null) radio(player,
                        event.kind == RaidEventRules.Kind.LUCKY ? "Неизвестный сталкер" : "Караванщик",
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
        if (event.kind == RaidEventRules.Kind.ASSIST && event.enemiesDead() && !event.victoryNotified) {
            event.victoryNotified = true;
            if (event.assistance.eligible(true, event.survivor())) radio(player, "Сталкерский отряд",
                    "Выручил, брат! Подойди к любому из наших — заберёшь два артефакта.");
        }
        if (event.kind == RaidEventRules.Kind.LUCKY && event.dead.contains(event.trader)) cleanup();
    }
    private boolean spawn(ServerPlayer player, RaidEventRules.Kind kind) {
        if (kind.channel != channel || encounter != null || schedule.used() || CombatAwareness.holding()) return false;
        boolean outsidePoi = kind == RaidEventRules.Kind.ROAMER;
        for (int attempt = 0; attempt < 40; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2;
            double distance = 96 + level.random.nextDouble() * 64;
            Vec3 anchor = placement.ground(player.getX() + Math.cos(angle) * distance,
                    player.getZ() + Math.sin(angle) * distance, outsidePoi);
            if (anchor == null || !placement.canAppear(anchor, outsidePoi)) continue;
            if (kind == RaidEventRules.Kind.AIRDROP && !level.canSeeSky(BlockPos.containing(anchor))) continue;
            Encounter staged = new Encounter(kind, anchor, now());
            encounter = staged; // Join validation must already recognize the transaction.
            try {
                boolean success = switch (kind) {
                    case AIRDROP -> createDrop(player, staged);
                    case ROAMER -> createRoamer(staged);
                    case LUCKY -> createLucky(staged);
                    case ASSIST -> createAssistance(staged);
                    case RIFT -> createRift(staged);
                    case UNSTABLE -> createUnstable(staged);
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
                LogUtils.getLogger().warn("[Rare event] Spawn rolled back: {}", kind, error);
                return false;
            }
        }
        lastResult = "Для " + kind + " не найдено безопасное загруженное место.";
        return false;
    }
    private boolean add(Entity entity, Encounter event) {
        entity.addTag(TAG);
        entity.getPersistentData().putUUID(SESSION, session);
        event.entities.add(entity.getUUID());
        if (!level.addFreshEntity(entity)) { entity.discard(); return false; }
        return true;
    }
    private AutoGunOperator fighter(Encounter event, Vec3 point, Faction faction, SquadRank rank, String name) {
        AutoGunOperator npc = AutoGunOperator.create(level, NpcFactions.template(rank.templateId(), faction));
        if (npc.getTemplate() == null) throw new IllegalStateException("Missing event loadout " + rank);
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360, 0);
        TaczSimulationAdapter.applyRaidHealth(npc);
        FactionMembership.assign(npc, faction);
        RankedNpcEquipment.equip(npc, rank, faction, level);
        npc.getPersistentData().put(NpcSupplies.KEY, NpcSupplies.prepare(npc, rank.templateId(), faction, level));
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString("project_y_squad_id", session + "_event_" + faction.id());
        npc.setPersistenceRequired(); npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0);
        npc.setCustomName(Component.literal(name)); npc.setCustomNameVisible(false);
        if (!add(npc, event)) return null;
        event.holds.put(npc.getUUID(), point);
        return npc;
    }
    private Vec3 slot(Encounter event, double dx, double dz, boolean outsidePoi) {
        Vec3 point = placement.ground(event.anchor.x + dx, event.anchor.z + dz, outsidePoi);
        if (point == null || Math.abs(point.y - event.anchor.y) > 4 || !placement.canAppear(point, outsidePoi)) return null;
        return point;
    }
    private boolean createDrop(ServerPlayer player, Encounter event) {
        var loot = RaidEventLoot.airdrop(level);
        if (loot.isEmpty()) return false;
        LootBackpackEntity crate = ExampleMod.LOOT_BACKPACK.get().create(level);
        if (crate == null || loot.size() > crate.getContainerSize()) return false;
        double height = Math.min(event.anchor.y + 48, level.getMaxBuildHeight() - 4);
        if (height - event.anchor.y < 20) return false;
        crate.setLootOwner(owner); crate.setRaidId(AgropromRaid.location(player).raidType());
        crate.setAirdrop();
        crate.setCustomName(Component.literal("Военный груз"));
        crate.moveTo(event.anchor.x, height, event.anchor.z, 0, 0);
        for (int i = 0; i < loot.size(); i++) crate.setItem(i, loot.get(i));
        if (!add(crate, event)) return false;
        event.crate = crate.getUUID();
        level.playSound(null, event.anchor.x, height, event.anchor.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.AMBIENT, 12, .5F);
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
    private boolean createRift(Encounter event) {
        List<Vec3> guards = new ArrayList<>();
        for (double[] offset : new double[][]{{-7, -5}, {7, -5}, {0, 8}}) {
            Vec3 point = slot(event, offset[0], offset[1], false);
            if (point == null) return false;
            guards.add(point);
        }
        BlockPos top = BlockPos.containing(event.anchor.add(0, 5, 0));
        if (!level.hasChunkAt(top) || !level.isEmptyBlock(top) || !level.canSeeSky(top)) return false;
        if (!level.noCollision(new net.minecraft.world.phys.AABB(event.anchor.x - 1, event.anchor.y + 1.5,
                event.anchor.z - 1, event.anchor.x + 1, event.anchor.y + 5, event.anchor.z + 1))) return false;
        event.sealedReward = AnomalousContainerItem.sealed(level, false);
        if (device(event, AnomalousDeviceEntity.INSTALLATION) == null) return false;
        for (int i = 0; i < guards.size(); i++) {
            var guard = fighter(event, guards.get(i), Faction.BANDIT, i == 0 ? SquadRank.VETERAN : SquadRank.SKILLED,
                    "Охрана установки");
            if (guard == null) return false;
            event.enemies.add(guard.getUUID());
        }
        return true;
    }
    private boolean createUnstable(Encounter event) {
        List<AnomalyInstance> hazards = new ArrayList<>();
        double start = level.random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < 4; i++) {
            double angle = start + i * Math.PI / 2;
            Vec3 point = slot(event, Math.cos(angle) * 6, Math.sin(angle) * 6, false);
            if (point == null) return false;
            BlockPos min = BlockPos.containing(point).offset(-1, 0, -1);
            AnomalyType type = i % 2 == 0 ? AnomalyType.ELECTRA : AnomalyType.TRAMPOLINE;
            ZoneRegion region = new ZoneRegion("event_" + fieldOwner(event) + "_" + i,
                    "anomaly_" + type.id(), level.dimension().location().toString(), min, min.offset(2, 1, 2));
            hazards.add(new AnomalyInstance(region, type));
        }
        event.sealedReward = AnomalousContainerItem.sealed(level, true);
        if (device(event, AnomalousDeviceEntity.UNSTABLE) == null) return false;
        EventAnomalyFields.put(level, fieldOwner(event), hazards);
        return true;
    }
    private void tickRift(ServerPlayer player, Encounter event) {
        if (!(level.getEntity(event.crate) instanceof AnomalousDeviceEntity device)) return;
        if (!CombatAwareness.holding()) for (var hold : event.holds.entrySet()) {
            if (living(hold.getKey()) instanceof AutoGunOperator guard && guard.getTarget() == null)
                adapter.move(guard.getUUID(), position(hold.getValue()));
        }
        if (!event.rift.ready()) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, event.anchor.x, event.anchor.y + 3.2, event.anchor.z,
                    event.rift.started() ? 14 : 5, .3, .9, .3, .05);
            level.sendParticles(ParticleTypes.PORTAL, event.anchor.x, event.anchor.y + 3, event.anchor.z, 5, .3, .6, .3, .5);
            if (now() % 100 == 0) level.playSound(null, device.blockPosition(), SoundEvents.BEACON_AMBIENT,
                    SoundSource.AMBIENT, 1.2F, event.rift.started() ? .7F : .45F);
        }
        if (CombatAwareness.holding() || player.distanceToSqr(event.anchor) > 64 * 64) return;
        boolean cleared = event.dead.containsAll(event.wave);
        event.rift.observeCleared(now(), cleared);
        if (event.rift.waveDue(now(), cleared) && now() >= event.nextWaveAttempt) {
            event.nextWaveAttempt = now() + 100;
            if (spawnWave(player, event)) event.rift.waveSpawned(now());
        }
        if (event.rift.complete(now(), cleared)) {
            event.expires = Math.max(event.expires, now() + 5 * RaidEventRules.MINUTE);
            level.playSound(null, device.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 2, .8F);
            level.sendParticles(ParticleTypes.END_ROD, event.anchor.x, event.anchor.y + 2, event.anchor.z, 35, .5, 1, .5, .05);
        }
        device.progress(event.rift.progress(cleared));
    }
    private boolean spawnWave(ServerPlayer player, Encounter event) {
        List<MutantEntity> staged = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String kindId = event.rift.waves() == 0 ? "dog" : i == 3 ? "boar" : "pseudodog";
            var kind = MutantContent.KINDS.stream().filter(candidate -> candidate.id().equals(kindId)).findFirst().orElseThrow();
            MutantEntity mutant = null;
            for (int attempt = 0; attempt < 48; attempt++) {
                double angle = level.random.nextDouble() * Math.PI * 2;
                double distance = 32 + level.random.nextDouble() * 28;
                Vec3 point = placement.ground(event.anchor.x + Math.cos(angle) * distance,
                        event.anchor.z + Math.sin(angle) * distance, false);
                if (point == null || player.distanceToSqr(point) < 24 * 24 || !placement.canAppear(point, false)) continue;
                var candidate = kind.type().get().create(level);
                if (candidate == null) return false;
                candidate.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360, 0);
                if (!level.noCollision(candidate) || staged.stream().anyMatch(other -> other.getBoundingBox().intersects(candidate.getBoundingBox()))) continue;
                var path = candidate.getNavigation().createPath(player.blockPosition(), 2);
                if (path == null || !path.canReach()) continue;
                candidate.setPersistenceRequired();
                TaczSimulationAdapter.configureMovement(candidate);
                candidate.rememberThreat(player);
                candidate.getNavigation().moveTo(path, 1.2);
                mutant = candidate;
                break;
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
        level.playSound(null, event.anchor.x, event.anchor.y, event.anchor.z, SoundEvents.BEACON_POWER_SELECT,
                SoundSource.BLOCKS, 2, .65F);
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
            EventAnomalyFields.remove(director.level, director.fieldOwner(event));
            give(player, event.sealedReward);
            director.cleanup();
        } else if (event.kind == RaidEventRules.Kind.RIFT) {
            if (event.rift.claim()) {
                event.claimed = true;
                give(player, event.sealedReward);
                director.clearMarker();
            } else if (event.rift.ready()) return;
            else if (CombatAwareness.holding()) player.displayClientMessage(Component.literal("Стабилизация недоступна во время выброса."), true);
            else if (!event.enemiesDead()) player.displayClientMessage(Component.literal("Сначала устраните охрану установки."), true);
            else if (event.rift.start(director.now(), true)) {
                event.expires = Math.max(event.expires, director.now() + 10 * RaidEventRules.MINUTE);
                device.progress(10);
                director.level.playSound(null, device.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2, .7F);
            } else player.displayClientMessage(Component.literal("Стабилизация: " + device.progress() + "%"), true);
        }
    }
    private boolean createAssistance(Encounter event) {
        List<Vec3> points = new ArrayList<>();
        for (double[] offset : new double[][]{{-9, -4}, {-12, 0}, {-9, 4}, {18, -5}, {21, 0}, {18, 5}}) {
            Vec3 point = slot(event, offset[0], offset[1], false);
            if (point == null) return false;
            points.add(point);
        }
        if (!placement.battleLine(points.get(1), points.get(4))) return false;
        event.reward = RaidEventLoot.reward(level);
        Faction enemy = level.random.nextBoolean() ? Faction.BANDIT : Faction.MILITARY;
        for (int i = 0; i < points.size(); i++) {
            boolean ally = i < 3;
            AutoGunOperator npc = fighter(event, points.get(i), ally ? Faction.STALKER : enemy,
                    i == 0 || i == 3 ? SquadRank.VETERAN : SquadRank.SKILLED,
                    ally ? "Сталкер из окружённого отряда" : enemy.memberTitle());
            if (npc == null) return false;
            (ally ? event.allies : event.enemies).add(npc.getUUID());
        }
        // Give both sides the opposing group, never force a friendly squad to target the player.
        for (UUID id : event.allies) ((Mob) level.getEntity(id)).setTarget(living(event.enemies.iterator().next()));
        for (UUID id : event.enemies) ((Mob) level.getEntity(id)).setTarget(living(event.allies.iterator().next()));
        return true;
    }
    private void announce(ServerPlayer player, Encounter event) {
        switch (event.kind) {
            case AIRDROP -> radio(player, "Общий канал",
                    "Слышен сброс военного груза. Дым укажет место. Шум наверняка привлечёт отряды.");
            case ROAMER -> radio(player, "Караванщик",
                    "Встал с охраной неподалёку. Есть обвесы и медицина. Метка на карте — подходи.");
            case LUCKY -> radio(player, "Неизвестный сталкер",
                    "Нашёл кое-что стоящее. Метка на карте — подходи.");
            case ASSIST -> radio(player, "Сталкерский отряд",
                    "Нас прижали! Метка на карте. Помоги отбиться — в долгу не останемся. Только по своим не бей.");
            case RIFT -> radio(player, "Общий канал",
                    "Замечен разлом. Рядом работает охраняемая установка. Координаты передаю.");
            case UNSTABLE -> radio(player, "Общий канал",
                    "Обнаружен нестабильный контейнер. Вокруг аномалии и сильный фон. Вскрывать только в убежище.");
        }
        publishMarker(event);
    }
    private void publishMarker(Encounter event) {
        ServerPlayer player = ownerPlayer();
        if (player == null) return;
        event.markerLive = true;
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                "rare_event_" + event.kind.name().toLowerCase(Locale.ROOT), "contact", markerLabel(event.kind),
                (int) Math.floor(event.anchor.x), (int) Math.floor(event.anchor.y), (int) Math.floor(event.anchor.z), 0);
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket(markerSource(),
                level.dimension().location().toString(), List.of(marker)));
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
            case LUCKY -> "Неизвестный сталкер";
            case ASSIST -> "Сталкерский отряд";
            case RIFT -> "Аномальный разлом";
            case UNSTABLE -> "Нестабильный контейнер";
        };
    }
    private void tickDrop(Encounter event) {
        if (!(level.getEntity(event.crate) instanceof LootBackpackEntity crate)) return;
        if (crate.onGround() && !event.landed) {
            event.landed = true;
            level.playSound(null, crate.blockPosition(), SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, 16, .6F);
            simulation.attract(position(crate.position()), 320, 6 * RaidEventRules.MINUTE, 3);
            CombatAwareness.investigateNoise(level, crate.position(), 320);
        }
        if (event.landed && crate.isEmpty()) { cleanup(); return; }
        level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, crate.getX(), crate.getY() + 1, crate.getZ(),
                event.landed ? 4 : 1, .35, .3, .35, .025);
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
        if (event.kind == RaidEventRules.Kind.LUCKY) radio(player, "Неизвестный сталкер", "Договорились. Удачно донести находку!");
    }
    private static void give(ServerPlayer player, ItemStack stack) {
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) player.drop(remainder, false);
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
        if (entity instanceof Mob mob) {
            TaczSimulationAdapter.configureMovement(mob);
            FieldContactWaitGoal.install(mob);
        }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damaged(LivingDamageEvent event) {
        RaidEventDirector current = forEntity(event.getEntity());
        if (current == null || current.encounter == null || event.getEntity().level() != current.level
                || !(event.getSource().getEntity() instanceof ServerPlayer player) || !player.getUUID().equals(current.owner)
                || event.getAmount() <= 0) return;
        Encounter active = current.encounter;
        UUID victim = event.getEntity().getUUID();
        if (active.enemies.contains(victim)) active.assistance.damage(Math.min(event.getAmount(), event.getEntity().getHealth()));
        if (active.allies.contains(victim) && !active.assistance.betrayed()) {
            active.assistance.betray();
            radio(player, "Сталкерский отряд", "Ты по своим стреляешь! На награду больше не рассчитывай.");
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void died(LivingDeathEvent event) {
        RaidEventDirector current = forEntity(event.getEntity());
        if (current == null || current.encounter == null || event.getEntity().level() != current.level) return;
        Encounter active = current.encounter;
        UUID id = event.getEntity().getUUID();
        if (!active.entities.contains(id)) return;
        active.dead.add(id);
        if (active.enemies.contains(id) && event.getSource().getEntity() instanceof ServerPlayer player
                && player.getUUID().equals(current.owner)) active.assistance.kill();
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
        } else if (active.kind == RaidEventRules.Kind.ASSIST && active.allies.contains(id)) {
            event.setCanceled(true); event.setCancellationResult(InteractionResult.CONSUME);
            if (current.now() >= active.expires || !event.getTarget().isAlive() || !AgropromRaid.isActive(player)
                    || player.distanceToSqr(event.getTarget()) > 25 || !player.hasLineOfSight(event.getTarget())) return;
            if (active.assistance.claim(active.enemiesDead(), active.survivor())) {
                com.example.examplemod.pda.RaidRatingRewards.award(player,
                        com.example.examplemod.pda.RaidRatingRewards.ASSISTANCE);
                for (ItemStack stack : active.reward) give(player, stack);
                radio(player, "Сталкерский отряд", "Держи два артефакта, как обещали. Спасибо за помощь!");
            }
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
                                        List.of("airdrop", "roamer", "lucky", "assist", "rift", "unstable"), builder))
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
                                        context.getSource().sendFailure(Component.literal("Виды: airdrop, roamer, lucky, assist, rift, unstable."));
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
