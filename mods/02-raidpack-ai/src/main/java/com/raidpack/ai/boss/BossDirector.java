package com.raidpack.ai.boss;

import com.raidpack.ExampleMod;
import com.raidpack.ai.NpcLootTable;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.SyncMapMarkersPacket;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.world.RaidLocations;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-owned raid boss encounter. A successful 30% roll pre-populates the squad
 * and publishes a PDA/JourneyMap marker; the physical squad is materialized
 * during the covered raid entry transition.
 *
 * <p>Every difference between bosses — location, chance, gear, valuables and
 * announcement — is read from {@link BossCatalog}. Adding a boss on another
 * location is a JSON entry plus, when a new skin is wanted, one TACZ: NPCs
 * loadout template.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BossDirector {
    private static final String RADIO_CHANNEL_KEY = "g4.boss.radio_channel";
    private static final String RADIO_CHANNEL_FALLBACK = "Слухи в эфире";
    public static final String TAG = "project_y_boss";
    public static final String LEADER_KEY = "project_y_boss_leader";
    private static final String SESSION = "project_y_boss_session";
    private static final String BOSS_ID = "project_y_boss_id";
    private static final String SQUAD_RANK_KEY = "project_y_squad_rank";
    private static BossDirector current;
    private final ServerLevel level;
    private final UUID owner;
    private final RaidLocations.Location location;
    private final BossDefinition definition;
    private final BossDefinition.Zone zone;
    private final UUID session = UUID.randomUUID();
    private final Set<UUID> entityIds = new HashSet<>();
    private UUID bossId;
    private boolean spawned, bossDead, markerLive;
    private int spawnFailures;
    private final com.raidpack.world.RaidEncounterChunks chunks;
    private String lastResult = res("g4.boss.result_none");

    private static String res(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private Component nameComponent() {
        return Component.translatableWithFallback("g4.boss." + definition.id() + ".name", definition.name());
    }

    private Component guardsComponent() {
        return Component.translatableWithFallback("g4.boss." + definition.id() + ".guards", definition.guards().name());
    }

    private Component announcementComponent() {
        return Component.translatableWithFallback("g4.boss." + definition.id() + ".announcement", definition.announcement());
    }

    private Component markerLabelComponent() {
        return Component.translatableWithFallback("g4.boss." + definition.id() + ".marker", definition.markerLabel());
    }

    private static Component channelComponent() {
        return Component.translatableWithFallback(RADIO_CHANNEL_KEY, RADIO_CHANNEL_FALLBACK);
    }

    private Component zoneLabelComponent(BossDefinition.Zone zone) {
        return Component.translatableWithFallback("g4.boss." + definition.id() + ".zone_" + zone.id(), zone.label());
    }

    private BossDirector(ServerPlayer player, RaidLocations.Location location,
                         BossDefinition definition, BossDefinition.Zone zone) {
        this.level = player.serverLevel();
        this.owner = player.getUUID();
        this.location = location;
        this.definition = definition;
        this.zone = zone;
        this.chunks = new com.raidpack.world.RaidEncounterChunks(level);
    }

    /** Called after the raid deploy, when the player is already in the field. */
    public static void onRaidStarted(ServerPlayer player) {
        finish();
        if (player == null || !AgropromRaid.isActive(player)) {
            return;
        }
        RaidLocations.Location location = AgropromRaid.location(player);
        List<BossDefinition> eligible = BossCatalog.forLocation(location.id());
        if (eligible.isEmpty() || com.raidpack.region.ZoneRegionStore.get(player.serverLevel())
                .find(location.boundaryId()).isEmpty()) {
            return;
        }
        BossDefinition definition = BossSpawnRules.roll(eligible,
                com.raidpack.world.ActiveRaidState.current().bossChanceScale(),
                bound -> player.serverLevel().random.nextInt(bound)).orElse(null);
        if (definition == null) {
            return;
        }
        BossDefinition.Zone zone = BossSpawnRules.chooseZone(definition,
                bound -> player.serverLevel().random.nextInt(bound));
        current = new BossDirector(player, location, definition, zone);
        current.chunks.load(zone.x(), zone.z(), zone.radius() + 12);
        if (current.trySpawn(player)) current.announce(player);
        else finish();
    }

    /** Manual operator command: skip the chance roll but keep all safety rules. */
    public static boolean forceSpawn(ServerPlayer player, BossDefinition definition) {
        if (player == null || definition == null || !AgropromRaid.isActive(player)
                || !definition.location().equals(AgropromRaid.location(player).id())) {
            return false;
        }
        if (current != null && current.owner.equals(player.getUUID())
                && current.definition.id().equals(definition.id()) && current.spawned) {
            return false;
        }
        finish();
        BossDefinition.Zone zone = BossSpawnRules.chooseZone(definition,
                bound -> player.serverLevel().random.nextInt(bound));
        current = new BossDirector(player, AgropromRaid.location(player), definition, zone);
        current.chunks.load(zone.x(), zone.z(), zone.radius() + 12);
        current.lastResult = res("g4.boss.result_force", definition.id());
        if (current.trySpawn(player)) { current.announce(player); return true; }
        finish();
        return false;
    }

    public static void finish() {
        BossDirector director = current;
        current = null;
        if (director != null) {
            director.cleanup();
            director.lastResult = res("g4.boss.result_raid_over");
        }
    }

    public static String status() {
        BossDirector director = current;
        if (director == null) {
            return res("g4.boss.status_none");
        }
        return res("g4.boss.status_line", director.definition.id(), director.nameComponent(),
                director.zoneLabelComponent(director.zone), director.spawned,
                director.bossAlive(), director.markerLive, director.lastResult);
    }

    private void announce(ServerPlayer player) {
        ProjectYNotifications.radio(player, channelComponent(), announcementComponent());
        markerLive = true;
        lastResult = res("g4.boss.result_spawned", definition.id(), zone.id());
        sendMarkers(player);
        LogUtils.getLogger().info("[Boss] {} rolled at {} ({}) session={}",
                definition.id(), zone.id(), zone.label(), session);
    }

    private void update(ServerPlayer player) {
        if (!spawned) return;
        if (!bossDead && bossId != null
                && level.getEntity(bossId) instanceof net.minecraft.world.entity.LivingEntity living
                && !living.isAlive()) {
            bossDead = true;
            markerLive = false;
            lastResult = res("g4.boss.result_killed", nameComponent());
            sendMarkers(player);
        }
    }

    private boolean trySpawn(ServerPlayer player) {
        BossSpawnPlacement.Squad placement = BossSpawnPlacement.find(level, location, zone,
                definition.guards().count(), level.random);
        if (placement == null) {
            spawnFailures++;
            lastResult = res("g4.boss.result_no_place", zone.id());
            return false;
        }
        List<AutoGunOperator> squad = new ArrayList<>();
        try {
            for (int index = 0; index < placement.points().size(); index++) {
                boolean leader = index == 0;
                AutoGunOperator npc = create(placement.points().get(index), leader);
                squad.add(npc);
                if (!add(npc)) {
                    throw new IllegalStateException("NPC insertion refused");
                }
            }
            AutoGunOperator boss = squad.get(0);
            bossId = boss.getUUID();
            spawned = true;
            spawnFailures = 0;
            markerLive = true;
            lastResult = res("g4.boss.result_squad", nameComponent(), zoneLabelComponent(zone));
            sendMarkers(player);
            LogUtils.getLogger().info("[Boss] {} squad spawned at {} with {} guards",
                    definition.id(), boss.blockPosition(), squad.size() - 1);
            return true;
        } catch (RuntimeException error) {
            for (AutoGunOperator npc : squad) {
                npc.discard();
            }
            entityIds.clear();
            bossId = null;
            spawned = false;
            markerLive = true;
            spawnFailures++;
            lastResult = res("g4.boss.result_squad_failed", error.getMessage());
            LogUtils.getLogger().warn("[Boss] {} spawn rolled back", definition.id(), error);
            return false;
        }
    }

    private AutoGunOperator create(Vec3 point, boolean leader) {
        AutoGunOperator npc = AutoGunOperator.create(level,
                NpcFactions.template(definition.template(), definition.faction()));
        if (npc == null || npc.getTemplate() == null) {
            throw new IllegalStateException("Unknown TACZ template " + definition.template());
        }
        npc.moveTo(point.x, point.y, point.z, level.random.nextFloat() * 360.0F, 0.0F);
        configure(npc, leader);
        return npc;
    }

    private void configure(AutoGunOperator npc, boolean leader) {
        BossDefinition.Gear gear = leader ? definition.boss() : definition.guards().gear();
        SquadRank rank = leader ? definition.rank() : definition.guards().rank();
        String uniqueId = leader ? definition.loot().uniqueWeapon() : "";
        if (!BossGear.equip(npc, gear, uniqueId)) {
            throw new IllegalStateException("Missing boss equipment " + gear.armor() + " / " + gear.weapon());
        }
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) {
            throw new IllegalStateException("NPC has no max-health attribute");
        }
        health.setBaseValue(gear.health());
        npc.setHealth(npc.getMaxHealth());
        var follow = npc.getAttribute(Attributes.FOLLOW_RANGE);
        if (follow != null) {
            follow.setBaseValue(leader ? 64.0D : (gear.combatStyle().suppressive() ? 56.0D : 40.0D));
        }
        FactionMembership.assign(npc, definition.faction());
        npc.getPersistentData().putString(NpcNames.RANK_KEY, rank.name());
        npc.getPersistentData().putString(SQUAD_RANK_KEY, rank.name());
        if (gear.combatStyle() != com.raidpack.ai.tactics.NpcCombatStyle.STANDARD) {
            npc.getPersistentData().putString(
                    com.raidpack.ai.tactics.NpcCombatStyle.NBT_KEY,
                    gear.combatStyle().name());
        }
        npc.getPersistentData().putString("project_y_squad_id",
                "boss_" + definition.id() + "_" + session);
        npc.getPersistentData().putString(BOSS_ID, definition.id());
        npc.getPersistentData().putBoolean(LEADER_KEY, leader);
        npc.setPersistenceRequired();
        npc.setCanPickUpLoot(false);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            npc.setDropChance(slot, 0.0F);
        }
        npc.setCustomName(leader ? nameComponent() : guardsComponent());
        npc.setCustomNameVisible(leader);
        TaczSimulationAdapter.configureMovement(npc);
        SimpleContainer loot = new SimpleContainer(NpcSupplies.SLOTS);
        if (leader) {
            loot = BossLoot.build(definition);
        } else {
            NpcLootTable.fill(loot, npc, definition.guards().rank(), definition.faction(), level);
        }
        npc.getPersistentData().put(NpcSupplies.KEY,
                NpcSupplies.prepare(npc, definition.template(), definition.faction(), loot));
    }

    private boolean add(AutoGunOperator npc) {
        npc.addTag(TAG);
        npc.getPersistentData().putUUID(SESSION, session);
        if (!level.addFreshEntity(npc)) {
            npc.discard();
            return false;
        }
        entityIds.add(npc.getUUID());
        return true;
    }

    private boolean bossAlive() {
        return bossId != null && level.getEntity(bossId) instanceof net.minecraft.world.entity.LivingEntity living
                && living.isAlive();
    }

    private void sendMarkers(ServerPlayer player) {
        String dimension = level.dimension().location().toString();
        if (!markerLive) {
            ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket("boss", dimension, List.of()));
            return;
        }
        Vec3 point = new Vec3(zone.x() + 0.5D, markerY(), zone.z() + 0.5D);
        Entity boss = bossId == null ? null : level.getEntity(bossId);
        if (boss != null && boss.isAlive()) {
            point = boss.position();
        }
        SyncMapMarkersPacket.Marker marker = new SyncMapMarkersPacket.Marker(
                definition.id(), "boss", markerLabelComponent().getString(),
                (int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z), 0,
                channelComponent().getString(), announcementComponent().getString());
        ModNetworking.sendToPlayer(player, new SyncMapMarkersPacket("boss", dimension, List.of(marker)));
    }

    private int markerY() {
        int x = zone.x();
        int z = zone.z();
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return level.getMinBuildHeight() + 64;
        }
        return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    private void cleanup() {
        for (UUID id : entityIds) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                entity.discard();
            }
        }
        entityIds.clear();
        chunks.close();
        if (level.getServer() != null) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
            if (player != null) {
                ModNetworking.sendToPlayer(player,
                        new SyncMapMarkersPacket("boss", level.dimension().location().toString(), List.of()));
            }
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || current == null) {
            return;
        }
        BossDirector director = current;
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(director.owner);
        if (player == null || !player.isAlive() || player.serverLevel() != director.level
                || !AgropromRaid.isActive(player)
                || !AgropromRaid.location(player).id().equals(director.location.id())) {
            finish();
            return;
        }
        if (director.level.getGameTime() % 10L != 0L) {
            return;
        }
        director.update(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void death(LivingDeathEvent event) {
        BossDirector director = current;
        if (director == null || director.bossId == null || event.getEntity().level() != director.level
                || !director.bossId.equals(event.getEntity().getUUID())) {
            return;
        }
        director.bossDead = true;
        director.markerLive = false;
        director.lastResult = res("g4.boss.result_killed", director.nameComponent());
        if (director.level.getServer() != null) {
            ServerPlayer player = director.level.getServer().getPlayerList().getPlayer(director.owner);
            if (player != null) {
                director.sendMarkers(player);
            }
            if (event.getSource().getEntity() instanceof ServerPlayer killer) {
                com.raidpack.achievement.ProjectYAchievements.onBossKilled(killer, director.definition.id());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TAG)) {
            return;
        }
        Entity entity = event.getEntity();
        if (current == null || current.level != event.getLevel()
                || !entity.getPersistentData().hasUUID(SESSION)
                || !current.session.equals(entity.getPersistentData().getUUID(SESSION))
                || !current.definition.id().equals(entity.getPersistentData().getString(BOSS_ID))) {
            event.setCanceled(true);
            entity.discard();
            return;
        }
        if (entity instanceof Mob mob) {
            TaczSimulationAdapter.configureMovement(mob);
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        finish();
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("raidpack")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("boss")
                        .then(Commands.literal("status").executes(context -> {
                            context.getSource().sendSuccess(() -> Component.literal(status()), false);
                            return 1;
                        }))
                        .then(Commands.literal("spawn")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                BossCatalog.all().stream().map(BossDefinition::id), builder))
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            BossDefinition definition = BossCatalog.get(
                                                    StringArgumentType.getString(context, "id")).orElse(null);
                                            if (definition == null) {
                                                context.getSource().sendFailure(Component.translatable("g4.boss.cmd_unknown",
                                                        BossCatalog.all().stream()
                                                                .map(BossDefinition::id)
                                                                .collect(java.util.stream.Collectors.joining(", "))));
                                                return 0;
                                            }
                                            if (forceSpawn(player, definition)) {
                                                context.getSource().sendSuccess(() -> Component.literal(status()), true);
                                                return 1;
                                            }
                                            context.getSource().sendFailure(Component.translatable("g4.boss.cmd_spawn_failed", status()));
                                            return 0;
                                        })))));
    }
}
