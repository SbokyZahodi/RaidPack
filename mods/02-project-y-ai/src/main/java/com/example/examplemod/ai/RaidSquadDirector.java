package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.pda.ProjectYQuestDirector;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-side director for squads created by PDA objectives.
 *
 * <p>The server owns quest squad membership and spawn lifetime. TACZ: NPCs
 * owns the player-like model, gun handling and template-based equipment;
 * this class only connects those NPCs to Project Y objectives.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RaidSquadDirector {
    private static final String KEY_SQUAD_CREATED = "project_y_raid_squad_created";
    private static final String KEY_SQUAD_ID = "project_y_raid_squad_id";
    private static final String KEY_SQUAD_MEMBERS = "project_y_raid_squad_members";
    private static final String KEY_ENTITY_SQUAD = "project_y_squad_id";
    private static final String KEY_ENTITY_OWNER = "project_y_squad_owner";
    private static final String KEY_ENTITY_ROLE = "project_y_squad_role";
    private static final String KEY_ENTITY_RANK = "project_y_squad_rank";
    private static final String KEY_LOOT_SPAWNED = "project_y_raid_loot_spawned";
    /** Tag shared with the awareness module: any tagged NPC hears combat noise. */
    public static final String ENTITY_TAG = "project_y_raid_npc";
    private static final String QUEST_ENTITY_TAG = "project_y_quest_squad";
    private static final long TICK_INTERVAL = 20L;
    private static final long NPC_BACKPACK_SWEEP_TICKS = 100L;
    private static final int QUEST_SQUAD_ATTEMPTS = 32;
    private static final int QUEST_SQUAD_RETRIES = 6;
    private static final int MEMBER_SPREAD_ATTEMPTS = 8;

    /**
     * The leader is never a raw novice: his roll is floored at Опытный, so
     * every squad is led by at least a skilled fighter. Other members roll
     * the full distribution and may land on any rank.
     */
    private static final List<Role> ROLES = List.of(
            new Role("разведчик", 10, 4, null),
            new Role("штурмовик", -8, 6, null),
            new Role("лидер", 2, -11, SquadRank.SKILLED));

    private RaidSquadDirector() {
    }

    /** NPCs whose death loot is owned by a Project Y backpack, not equipment drops. */
    public static boolean usesBackpackLoot(Mob member) {
        return member.getTags().contains(ENTITY_TAG)
                || member.getTags().contains(QUEST_ENTITY_TAG);
    }

    /** Spawns a separate three-member TACZ squad for the PDA hunt task. */
    public static SpawnResult spawnQuestSquad(ServerPlayer owner, String taskId) {
        return spawnQuestSquad(owner, taskId, null);
    }

    /** Spawns the quest squad around the target area already shown in the PDA. */
    public static SpawnResult spawnQuestSquad(ServerPlayer owner, String taskId,
                                              BlockPos preferredAnchor) {
        ServerLevel level = owner.serverLevel();
        String squadId = "quest_" + taskId + "_" + owner.getUUID().toString().substring(0, 8);
        int attempts = preferredAnchor == null ? QUEST_SQUAD_ATTEMPTS : QUEST_SQUAD_RETRIES;
        for (int attempt = 0; attempt < attempts; attempt++) {
            BlockPos anchor = preferredAnchor == null
                    ? ProjectYQuestDirector.randomPositionInRaid(level)
                    : anchorNear(level, preferredAnchor, attempt);
            if (anchor == null) {
                continue;
            }

            List<UUID> members = new ArrayList<>();
            for (Role role : ROLES) {
                BlockPos position = findSpawnPosition(level, anchor, role.offsetX(), role.offsetZ());
                if (position == null || !ProjectYQuestDirector.isInsideRaid(level, position)) {
                    continue;
                }
                Mob member = spawnMember(level, owner, role, position, squadId,
                        QUEST_ENTITY_TAG, taskId);
                if (member != null) {
                    members.add(member.getUUID());
                }
            }

            if (members.size() == ROLES.size()) {
                return new SpawnResult(true, members, ProjectYQuestDirector.formatTarget(anchor), "");
            }
            for (UUID memberId : members) {
                Entity entity = level.getEntity(memberId);
                if (entity != null) {
                    entity.discard();
                }
            }
        }
        return SpawnResult.failure("Не удалось полностью создать охотничий отряд внутри raid_boundary.");
    }

    /**
     * First attempt uses the marked target as is; later attempts spread the
     * anchor across nearby standable columns so one blocked column never
     * cancels the whole quest squad.
     */
    private static BlockPos anchorNear(ServerLevel level, BlockPos preferred, int attempt) {
        if (attempt == 0 && ProjectYQuestDirector.isStandableSpawn(level, preferred)) {
            return preferred;
        }
        for (int probe = 0; probe < 24; probe++) {
            int x = preferred.getX() + level.random.nextInt(49) - 24;
            int z = preferred.getZ() + level.random.nextInt(49) - 24;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos position = new BlockPos(x, y, z);
            if (ProjectYQuestDirector.isStandableSpawn(level, position)) {
                return position;
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        long gameTime = event.getServer().overworld().getGameTime();
        if (gameTime % NPC_BACKPACK_SWEEP_TICKS == 0L) {
            sweepFinishedRaidBackpacks(event.getServer());
        }
        if (gameTime % TICK_INTERVAL != 0L) {
            return;
        }

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            // Remove patrol squads created by the old test hook. No squad is
            // spawned automatically at raid start or around the player now.
            if (player.getPersistentData().getBoolean(KEY_SQUAD_CREATED)) {
                cleanupForPlayer(player);
            }
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Mob member && member.getTags().contains(ENTITY_TAG)) {
            spawnLootBackpack(member);
        } else if (event.getEntity() instanceof Mob member
                && member.getTags().contains(QUEST_ENTITY_TAG)) {
            spawnLootBackpack(member);
            if (member.level() instanceof ServerLevel level
                    && level.getServer() != null
                    && member.getPersistentData().hasUUID(KEY_ENTITY_OWNER)) {
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(
                        member.getPersistentData().getUUID(KEY_ENTITY_OWNER));
                if (owner != null) {
                    ProjectYQuestDirector.onQuestSquadMemberDeath(owner,
                            member.getPersistentData().getString(
                                    ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY));
                }
            }
        } else if (event.getEntity() instanceof ServerPlayer player
                && player.getPersistentData().getBoolean(KEY_SQUAD_CREATED)) {
            cleanupForPlayer(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBackpackInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof LootBackpackEntity backpack)) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        backpack.openScreenFor(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && player.getPersistentData().getBoolean(KEY_SQUAD_CREATED)) {
            cleanupForPlayer(player);
        }
    }

    private static AutoGunOperator spawnMember(ServerLevel level, ServerPlayer owner, Role role,
                                               BlockPos position, String squadId,
                                               String entityTag, String taskId) {
        // Rank is rolled per member: the loadout (weapon + armor) matches it.
        SquadRank rank = SquadRank.roll(level.random, role.minRank());
        AutoGunOperator member = AutoGunOperator.create(level, rank.templateId());
        TaczSimulationAdapter.applyRaidHealth(member);

        member.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D,
                owner.getYRot(), 0.0F);
        member.setPersistenceRequired();
        member.setCanPickUpLoot(false);
        // Remove idle wandering so squad members hold the quest point instead
        // of strolling off cliffs and roofs; TACZ combat goals stay intact.
        TaczSimulationAdapter.configureMovement(member);
        // Equipped gear must never fall off a dead member: the loot backpack
        // carries the NpcLootTable rolls instead of the actual loadout.
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            member.setDropChance(slot, 0.0F);
        }
        member.addTag(entityTag);
        member.getPersistentData().putString(KEY_ENTITY_SQUAD, squadId);
        member.getPersistentData().putUUID(KEY_ENTITY_OWNER, owner.getUUID());
        member.getPersistentData().putString(KEY_ENTITY_ROLE, role.name());
        member.getPersistentData().putString(KEY_ENTITY_RANK, rank.name());
        if (!taskId.isBlank()) {
            member.getPersistentData().putString(ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY, taskId);
        }
        member.setCustomName(Component.literal(
                (taskId.isBlank() ? "ОТРЯД ALPHA // " : "ОТРЯД ЗАДАНИЯ // ")
                        + role.name() + " // " + rank.title()));
        member.setCustomNameVisible(false);

        if (!level.addFreshEntity(member)) {
            return null;
        }
        member.setTarget(owner);
        return member;
    }

    private static void spawnLootBackpack(Mob member) {
        if (!(member.level() instanceof ServerLevel level)) {
            return;
        }

        if (member.getPersistentData().getBoolean(KEY_LOOT_SPAWNED)) {
            return;
        }
        member.getPersistentData().putBoolean(KEY_LOOT_SPAWNED, true);

        LootBackpackEntity backpack = ExampleMod.LOOT_BACKPACK.get().create(level);
        if (backpack == null) {
            return;
        }
        backpack.setPos(member.getX(), member.getY() + 0.1D, member.getZ());
        String role = member.getPersistentData().getString(KEY_ENTITY_ROLE);
        SquadRank rank = SquadRank.parse(member.getPersistentData().getString(KEY_ENTITY_RANK));
        String rankLabel = rank == null ? "" : " // " + rank.title().toUpperCase();
        backpack.setCustomName(Component.literal("РЮКЗАК // "
                + (role.isBlank() ? "ОТРЯД ALPHA" : role.toUpperCase()) + rankLabel));
        if (member.getPersistentData().hasUUID(KEY_ENTITY_OWNER)) {
            backpack.setLootOwner(member.getPersistentData().getUUID(KEY_ENTITY_OWNER));
        }
        backpack.setRaidId(AgropromRaid.RAID_ID);

        // Equipped gear never drops; the backpack holds only rolled loot.
        NpcLootTable.fill(backpack, member, level);

        if (level.addFreshEntity(backpack)) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF,
                    member.getX(), member.getY() + 0.6D, member.getZ(),
                    12, 0.25D, 0.2D, 0.25D, 0.02D);
        }
    }

    /**
     * Discards patrol NPCs of the removed test hook ("ОТРЯД ALPHA"). Old
     * saves still keep them inside the raid area; new code never spawns the
     * {@link #ENTITY_TAG} variant, so every match is a stale leftover.
     */
    public static void cleanupLegacyPatrolNpcs(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        for (ServerLevel level : player.getServer().getAllLevels()) {
            java.util.function.Predicate<Mob> legacyPatrol =
                    candidate -> candidate.getTags().contains(ENTITY_TAG)
                            && !candidate.getTags().contains(QUEST_ENTITY_TAG);
            for (Mob member : level.getEntities(
                    net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class), legacyPatrol)) {
                member.discard();
            }
        }
    }

    /**
     * Removes NPC loot backpacks of this player after a raid ends, so drops
     * never survive into the base or the next raid. Quest backpacks keep
     * their own lifecycle owned by the quest director and are left intact.
     */    public static void cleanupLootBackpacks(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        UUID owner = player.getUUID();
        for (ServerLevel level : player.getServer().getAllLevels()) {
            for (LootBackpackEntity backpack
                    : level.getEntities(ExampleMod.LOOT_BACKPACK.get(), candidate -> true)) {
                if (backpack.isQuestBackpack()) {
                    continue;
                }
                UUID lootOwner = backpack.getLootOwner();
                if (lootOwner != null && !lootOwner.equals(owner)) {
                    continue;
                }
                backpack.discard();
            }
        }
    }

    /**
     * NPC loot backpacks only make sense during a raid: UUID cleanup at raid
     * end misses any whose chunk is unloaded, and their lifetime only ticks
     * while loaded, so such drops would otherwise linger until the next raid.
     * The sweep discards every loaded NPC backpack whose owner is offline or
     * no longer in an active raid; ownerless simulation drops are discarded
    * only when no one is raiding. Quest backpacks keep their quest-director
     * lifecycle. Mutant corpses follow the same rule.
    */
    private static void sweepFinishedRaidBackpacks(MinecraftServer server) {
        if (!hasActiveRaid(server)) {
            com.example.examplemod.ai.corpse.CorpseSpawnEvents.cleanupCorpses(server);
        }
        for (ServerLevel level : server.getAllLevels()) {
            List<LootBackpackEntity> finished = new ArrayList<>();
            for (LootBackpackEntity backpack
                    : level.getEntities(ExampleMod.LOOT_BACKPACK.get(), candidate -> true)) {
                if (backpack.isQuestBackpack()) {
                    continue;
                }
                UUID lootOwner = backpack.getLootOwner();
                if (lootOwner == null) {
                    // Simulation drops carry no owner: keep them while anyone
                    // is raiding, discard only after all raids ended so they
                    // never leak into the base or the next raid.
                    if (!hasActiveRaid(server)) {
                        finished.add(backpack);
                    }
                    continue;
                }
                ServerPlayer owner = server.getPlayerList().getPlayer(lootOwner);
                if (owner == null || !AgropromRaid.isActive(owner)) {
                    finished.add(backpack);
                }
            }
            for (LootBackpackEntity backpack : finished) {
                backpack.discard();
            }
        }
    }

    /**
     * True while at least one online player is inside an active raid.
     * Simulation backpacks carry no owner, so their sweep lifetime is tied
     * to any active raid instead of a single owner.
     */
    private static boolean hasActiveRaid(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (AgropromRaid.isActive(player)) {
                return true;
            }
        }
        return false;
    }

    public static void cleanupForPlayer(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        List<UUID> memberIds = readMemberIds(data);
        if (player.getServer() != null) {
            for (ServerLevel level : player.getServer().getAllLevels()) {
                for (UUID memberId : memberIds) {
                    Entity entity = level.getEntity(memberId);
                    if (entity != null) {
                        entity.discard();
                    }
                }
            }
        }
        data.remove(KEY_SQUAD_CREATED);
        data.remove(KEY_SQUAD_ID);
        data.remove(KEY_SQUAD_MEMBERS);
    }

    /**
     * Finds a dry, standable column near the role offset. Heightmap-only
     * placement used to put members into water or inside structures, where
     * they suffocated or drowned as soon as their chunk loaded.
     */
    private static BlockPos findSpawnPosition(ServerLevel level, BlockPos anchor,
                                               int offsetX, int offsetZ) {
        for (int attempt = 0; attempt < MEMBER_SPREAD_ATTEMPTS; attempt++) {
            int spread = attempt == 0 ? 0 : attempt * 3;
            int x = anchor.getX() + offsetX
                    + (spread == 0 ? 0 : level.random.nextInt(spread * 2 + 1) - spread);
            int z = anchor.getZ() + offsetZ
                    + (spread == 0 ? 0 : level.random.nextInt(spread * 2 + 1) - spread);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos position = new BlockPos(x, y, z);
            if (level.getWorldBorder().isWithinBounds(position)
                    && ProjectYQuestDirector.isStandableSpawn(level, position)) {
                return position;
            }
        }
        return null;
    }

    private static List<UUID> readMemberIds(CompoundTag data) {
        if (!data.contains(KEY_SQUAD_MEMBERS, net.minecraft.nbt.Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag members = data.getList(KEY_SQUAD_MEMBERS, net.minecraft.nbt.Tag.TAG_STRING);
        List<UUID> result = new ArrayList<>();
        for (int index = 0; index < members.size(); index++) {
            try {
                result.add(UUID.fromString(members.getString(index)));
            } catch (IllegalArgumentException ignored) {
                // A corrupted member id must not stop the rest of the squad
                // from being cleaned up.
            }
        }
        return result;
    }

    private record Role(String name, int offsetX, int offsetZ, SquadRank minRank) {
    }

    public record SpawnResult(boolean ok, List<UUID> memberIds, String targetId, String message) {
        public static SpawnResult failure(String message) {
            return new SpawnResult(false, List.of(), "", message);
        }
    }
}
