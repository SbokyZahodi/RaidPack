package com.example.examplemod.ai.events;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One rare encounter per raid. The simulation composition root owns its entire lifetime. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidEventDirector {
    public static final String TAG = "project_y_rare_event";
    private static final String SESSION = "project_y_event_session";
    private static RaidEventDirector current;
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
        final long expires;
        final Set<UUID> entities = new HashSet<>(), allies = new HashSet<>(), enemies = new HashSet<>(), dead = new HashSet<>();
        final Map<UUID, Vec3> holds = new LinkedHashMap<>();
        final Map<String, Stock> stock = new LinkedHashMap<>();
        final RaidEventRules.Assistance assistance = new RaidEventRules.Assistance();
        List<ItemStack> reward = List.of();
        UUID trader, crate;
        String traderId = "";
        long nextWander, tradingUntil;
        boolean landed, victoryNotified, expiredNotified;
        Encounter(RaidEventRules.Kind kind, Vec3 anchor, long now) {
            this.kind = kind; this.anchor = anchor;
            expires = now + (kind == RaidEventRules.Kind.LUCKY ? 6 : kind == RaidEventRules.Kind.AIRDROP ? 10 : 8) * RaidEventRules.MINUTE;
            nextWander = now + 2 * RaidEventRules.MINUTE;
        }
        boolean enemiesDead() { return !enemies.isEmpty() && dead.containsAll(enemies); }
        boolean survivor() { return allies.stream().anyMatch(id -> !dead.contains(id)); }
    }

    private RaidEventDirector(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter) {
        level = player.serverLevel(); owner = player.getUUID(); session = simulation.session();
        this.simulation = simulation; this.adapter = adapter;
        placement = new RaidEventPlacement(level, adapter);
        schedule = new RaidEventRules.Schedule(level.getServer().overworld().getGameTime());
    }
    public static void begin(ServerPlayer player, SimulationRuntime simulation, TaczSimulationAdapter adapter) {
        finish();
        current = new RaidEventDirector(player, simulation, adapter);
        FieldTrade.install(RaidEventDirector::buy);
    }
    public static void finish() {
        if (current != null) current.cleanup();
        current = null;
        FieldTrade.clear();
    }
    private void cleanup() {
        simulation.clearAttraction();
        if (encounter != null) {
            for (UUID id : encounter.entities) adapter.remove(id);
            encounter = null;
        }
    }
    public static void tick(ServerPlayer player) {
        if (current == null || !current.owner.equals(player.getUUID())) return;
        current.update(player);
    }
    private long now() { return level.getServer().overworld().getGameTime(); }
    private void update(ServerPlayer player) {
        if (!AgropromRaid.isActive(player) || player.serverLevel() != level || !player.isAlive()) { finish(); return; }
        if (now() % 20 != 0) return;
        if (encounter == null) {
            schedule.check(now(), RaidEventSavedData.get(level).nextAllowed(), CombatAwareness.holding(),
                    () -> level.random.nextInt(10_000)).ifPresent(kind -> spawn(player, kind));
            return;
        }
        Encounter event = encounter;
        if (now() >= event.expires) {
            if (!event.expiredNotified) {
                event.expiredNotified = true;
                if (event.trader != null && living(event.trader) != null) radio(player,
                        event.kind == RaidEventRules.Kind.LUCKY ? "Везунчик" : "Караванщик", "Время вышло. Сворачиваюсь, дальше без меня.");
            }
            // Never make a contact or the container disappear in front of the player.
            if (event.entities.stream().map(level::getEntity).filter(e -> e != null && e.isAlive())
                    .noneMatch(e -> level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(e) < 64 * 64))) cleanup();
            return;
        }
        if (event.kind == RaidEventRules.Kind.AIRDROP) { tickDrop(event); return; }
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
                    "Выручил, брат! Подойди к любому из наших — заберёшь два артефакта. " + coordinates(event.anchor));
        }
        if (event.kind == RaidEventRules.Kind.LUCKY && event.dead.contains(event.trader)) cleanup();
    }
    private boolean spawn(ServerPlayer player, RaidEventRules.Kind kind) {
        if (encounter != null || schedule.used() || CombatAwareness.holding()) return false;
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
                };
                if (!success) { cleanup(); continue; }
                schedule.spawned();
                RaidEventSavedData.get(level).started(now());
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
        AutoGunOperator stalker = fighter(event, event.anchor, Faction.STALKER, SquadRank.SKILLED, "Сталкер-везунчик");
        if (stalker == null) return false;
        event.traderId = FieldTrade.LUCKY + shortId();
        stalker.getPersistentData().putString(TraderTrade.KEY_TRADER_ID, event.traderId);
        FieldContactWaitGoal.install(stalker);
        event.trader = stalker.getUUID();
        offers.forEach(offer -> event.stock.put(offer.id(), new Stock(offer)));
        return true;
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
        String coords = coordinates(event.anchor);
        switch (event.kind) {
            case AIRDROP -> radio(player, "Общий канал", "Слышен сброс военного груза. " + coords + ". Дым укажет место. Шум наверняка привлечёт отряды.");
            case ROAMER -> radio(player, "Караванщик", "Встал с охраной на восемь минут. Есть обвесы и медицина. " + coords + ". Подходи, остановлюсь для торговли.");
            case LUCKY -> {
                var offer = event.stock.values().iterator().next().offer;
                String category = switch (offer.category()) {
                    case WEAPONS -> "оружие";
                    case ARMOR -> "броню";
                    default -> offer.sub() == com.example.examplemod.trade.ProjectYTradeCatalog.Sub.ARTEFACTS ? "артефакт" : "устройство";
                };
                radio(player, "Везунчик", "Нашёл " + category + ", отдам за " + offer.price()
                        + " ₽ — скидка 65%. Только одна вещь. " + coords + ". Жду шесть минут!");
            }
            case ASSIST -> radio(player, "Сталкерский отряд", "Нас прижали! " + coords
                    + ". Помоги отбиться — поделимся двумя артефактами. Только по своим не бей.");
        }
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
        RaidEventDirector director = current;
        if (director == null || !director.validTrade(player, contact)) return;
        if (contact instanceof Mob mob) mob.getNavigation().stop();
        director.encounter.tradingUntil = director.now() + 600;
        director.syncTrade(player);
    }
    public static boolean canLoot(LootBackpackEntity crate, ServerPlayer player) {
        RaidEventDirector director = current;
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
                    com.example.examplemod.pda.RaidRatingRewards.AIRDROP, "Захват аирдропа");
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
        RaidEventDirector director = current;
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
        ProjectYNotifications.purchase(player, stock.offer.stack(), stock.offer.price());
        event.tradingUntil = director.now() + 600;
        director.syncTrade(player);
        if (event.kind == RaidEventRules.Kind.LUCKY) radio(player, "Везунчик", "Договорились. Удачно донести находку!");
    }
    private static void give(ServerPlayer player, ItemStack stack) {
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) player.drop(remainder, false);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) return;
        Entity entity = event.getEntity();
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
                        com.example.examplemod.pda.RaidRatingRewards.ASSISTANCE, "Помощь отряду");
                for (ItemStack stack : active.reward) give(player, stack);
                radio(player, "Сталкерский отряд", "Держи два артефакта, как обещали. Спасибо за помощь!");
            } else if (!active.enemiesDead()) ProjectYNotifications.notify(player, "Сначала помоги отбить нападение.");
            else if (active.assistance.betrayed()) ProjectYNotifications.notify(player, "После огня по своим награды не будет.");
            else if (!active.assistance.claimed()) ProjectYNotifications.notify(player, "Мы сами справились. Награда — за помощь в бою.");
        }
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("projecty").requires(source -> source.hasPermission(2))
                .then(Commands.literal("events")
                        .then(Commands.literal("status").executes(context -> {
                            context.getSource().sendSuccess(() -> Component.literal(current == null ? "События: рейд не активен."
                                    : "События: " + current.lastResult + " active=" + (current.encounter == null ? "none" : current.encounter.kind)
                                    + " used=" + current.schedule.used() + " cooldown="
                                    + Math.max(0, (RaidEventSavedData.get(current.level).nextAllowed() - current.now()) / 20) + "s"), false);
                            return 1;
                        }))
                        .then(Commands.literal("spawn").then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        List.of("airdrop", "roamer", "lucky", "assist"), builder))
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    try {
                                        var kind = RaidEventRules.Kind.valueOf(StringArgumentType.getString(context, "kind").toUpperCase(Locale.ROOT));
                                        if (current != null && current.owner.equals(player.getUUID()) && AgropromRaid.isActive(player)
                                                && current.spawn(player, kind)) return 1;
                                        context.getSource().sendFailure(Component.literal("Событие не создано: "
                                                + (current == null ? "нет активного рейда" : current.lastResult)
                                                + ". Лимит одного события и безопасное появление действуют и для команды."));
                                    } catch (IllegalArgumentException error) {
                                        context.getSource().sendFailure(Component.literal("Виды: airdrop, roamer, lucky, assist."));
                                    }
                                    return 0;
                                })))));
    }
    private static String shortId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 16); }
    private static Position position(Vec3 vector) { return new Position(vector.x, vector.y, vector.z); }
    private static String coordinates(Vec3 vector) { return ProjectYQuestDirector.formatTarget(BlockPos.containing(vector)); }
    private static void radio(ServerPlayer player, String sender, String text) { ProjectYNotifications.radio(player, sender, text); }
}
