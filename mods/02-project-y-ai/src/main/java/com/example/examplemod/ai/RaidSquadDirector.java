package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.pda.ProjectYQuestDirector;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * First playable squad slice for the extraction raid.
 *
 * <p>The server owns the squad membership, spawn lifetime and target
 * assignment. TACZ: NPCs owns the player-like model, gun handling and
 * template-based equipment; this class only connects those NPCs to the
 * Project Y raid lifecycle.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RaidSquadDirector {
    private static final String KEY_SQUAD_CREATED = "project_y_raid_squad_created";
    private static final String KEY_SQUAD_ID = "project_y_raid_squad_id";
    private static final String KEY_SQUAD_MEMBERS = "project_y_raid_squad_members";
    private static final String KEY_ENTITY_SQUAD = "project_y_squad_id";
    private static final String KEY_ENTITY_OWNER = "project_y_squad_owner";
    private static final String KEY_ENTITY_ROLE = "project_y_squad_role";
    private static final String KEY_LOOT_SPAWNED = "project_y_raid_loot_spawned";
    private static final String ENTITY_TAG = "project_y_raid_npc";
    private static final String QUEST_ENTITY_TAG = "project_y_quest_squad";
    private static final String SQUAD_ID = "agroprom_patrol_alpha";
    private static final long TICK_INTERVAL = 20L;
    private static final int QUEST_SQUAD_ATTEMPTS = 32;

    private static final List<Role> ROLES = List.of(
            new Role("разведчик", "project_y_raid", 10, 4),
            new Role("штурмовик", "project_y_raid", -8, 6),
            new Role("лидер", "project_y_raid", 2, -11));

    private RaidSquadDirector() {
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
        int attempts = preferredAnchor == null ? QUEST_SQUAD_ATTEMPTS : 1;
        for (int attempt = 0; attempt < attempts; attempt++) {
            BlockPos anchor = preferredAnchor == null
                    ? ProjectYQuestDirector.randomPositionInRaid(level) : preferredAnchor;
            if (anchor == null) {
                return SpawnResult.failure("Не удалось выбрать случайную точку для охотничьего отряда.");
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

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null
                || event.getServer().overworld().getGameTime() % TICK_INTERVAL != 0L) {
            return;
        }

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (AgropromRaid.isActive(player)) {
                ensureSquad(player);
                updateSquadTargets(player);
            } else if (player.getPersistentData().getBoolean(KEY_SQUAD_CREATED)) {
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

    private static void ensureSquad(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (data.getBoolean(KEY_SQUAD_CREATED)) {
            if (hasCurrentSquad(player, data)) {
                return;
            }
            // Replace a squad saved by the pre-TACZ prototype instead of
            // leaving its vanilla pillagers attached to the next raid.
            cleanupForPlayer(player);
        }

        data.putBoolean(KEY_SQUAD_CREATED, true);
        data.putString(KEY_SQUAD_ID, SQUAD_ID);
        data.put(KEY_SQUAD_MEMBERS, new ListTag());

        ServerLevel level = player.serverLevel();
        for (Role role : ROLES) {
            BlockPos spawnPosition = findSpawnPosition(level, player.blockPosition(), role.offsetX(), role.offsetZ());
            if (spawnPosition == null) {
                continue;
            }
            Mob member = spawnMember(level, player, role, spawnPosition);
            if (member != null) {
                appendMember(data, member.getUUID());
            }
        }

        if (readMemberIds(data).isEmpty()) {
            data.putBoolean(KEY_SQUAD_CREATED, false);
            data.remove(KEY_SQUAD_ID);
            data.remove(KEY_SQUAD_MEMBERS);
            player.sendSystemMessage(Component.literal(
                    "[Project Y] Не удалось создать патрульный отряд.")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }

        player.sendSystemMessage(Component.literal(
                "[Project Y] В рейде замечен отряд TACZ NPC: 2 стрелка и лидер.")
                .withStyle(ChatFormatting.RED));
    }

    private static AutoGunOperator spawnMember(ServerLevel level, ServerPlayer owner, Role role,
                                   BlockPos position) {
        return spawnMember(level, owner, role, position, SQUAD_ID, ENTITY_TAG, "");
    }

    private static AutoGunOperator spawnMember(ServerLevel level, ServerPlayer owner, Role role,
                                               BlockPos position, String squadId,
                                               String entityTag, String taskId) {
        AutoGunOperator member = AutoGunOperator.create(level, role.templateId());

        member.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D,
                owner.getYRot(), 0.0F);
        member.setPersistenceRequired();
        member.setCanPickUpLoot(false);
        for (EquipmentSlot slot : List.of(EquipmentSlot.MAINHAND, EquipmentSlot.CHEST)) {
            member.setDropChance(slot, 0.0F);
        }
        member.addTag(entityTag);
        member.getPersistentData().putString(KEY_ENTITY_SQUAD, squadId);
        member.getPersistentData().putUUID(KEY_ENTITY_OWNER, owner.getUUID());
        member.getPersistentData().putString(KEY_ENTITY_ROLE, role.name());
        if (!taskId.isBlank()) {
            member.getPersistentData().putString(ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY, taskId);
        }
        member.setCustomName(Component.literal(
                taskId.isBlank() ? "ОТРЯД ALPHA // " + role.name()
                        : "ОТРЯД ЗАДАНИЯ // " + role.name()));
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
        backpack.setCustomName(Component.literal("РЮКЗАК // "
                + (role.isBlank() ? "ОТРЯД ALPHA" : role.toUpperCase())));
        if (member.getPersistentData().hasUUID(KEY_ENTITY_OWNER)) {
            backpack.setLootOwner(member.getPersistentData().getUUID(KEY_ENTITY_OWNER));
        }
        backpack.setRaidId(AgropromRaid.RAID_ID);

        backpack.setItem(0, namedItem(Items.EMERALD, 1 + level.random.nextInt(2), "Сигнальный жетон"));
        backpack.setItem(1, namedItem(Items.BREAD, 1 + level.random.nextInt(3), "Сухой паёк"));
        backpack.setItem(2, namedItem(Items.IRON_NUGGET, 2 + level.random.nextInt(5), "Детали оружия"));
        backpack.setItem(3, namedItem(Items.GLOWSTONE_DUST, 1 + level.random.nextInt(4), "Светящийся реагент"));

        // Move the NPC's actual loadout into the raid backpack. The director
        // disables ordinary equipment drops, so no duplicate loose items are
        // left around the corpse.
        int equipmentSlot = 4;
        for (EquipmentSlot slot : List.of(EquipmentSlot.MAINHAND, EquipmentSlot.CHEST)) {
            ItemStack equipped = member.getItemBySlot(slot);
            if (!equipped.isEmpty() && equipmentSlot < backpack.getContainerSize()) {
                backpack.setItem(equipmentSlot++, equipped.copy());
            }
        }

        if (level.addFreshEntity(backpack)) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF,
                    member.getX(), member.getY() + 0.6D, member.getZ(),
                    12, 0.25D, 0.2D, 0.25D, 0.02D);
        }
    }

    private static ItemStack namedItem(net.minecraft.world.item.Item item, int count, String name) {
        ItemStack stack = new ItemStack(item, count);
        stack.setHoverName(Component.literal(name));
        return stack;
    }

    private static void updateSquadTargets(ServerPlayer owner) {
        CompoundTag data = owner.getPersistentData();
        List<UUID> memberIds = readMemberIds(data);
        for (UUID memberId : memberIds) {
            Entity entity = owner.serverLevel().getEntity(memberId);
            if (!(entity instanceof AutoGunOperator member) || !member.isAlive()) {
                continue;
            }
            LivingEntity target = member.getTarget();
            if (target == null || !target.isAlive() || member.distanceToSqr(target) > 64.0D * 64.0D) {
                member.setTarget(owner);
            }
        }
    }

    private static boolean hasCurrentSquad(ServerPlayer owner, CompoundTag data) {
        List<UUID> memberIds = readMemberIds(data);
        if (memberIds.size() != ROLES.size()) {
            return false;
        }
        for (UUID memberId : memberIds) {
            Entity entity = owner.serverLevel().getEntity(memberId);
            if (!(entity instanceof AutoGunOperator member) || !member.isAlive()) {
                return false;
            }
        }
        return true;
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

    private static BlockPos findSpawnPosition(ServerLevel level, BlockPos anchor,
                                               int offsetX, int offsetZ) {
        int x = anchor.getX() + offsetX;
        int z = anchor.getZ() + offsetZ;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos position = new BlockPos(x, y, z);
        return level.getWorldBorder().isWithinBounds(position) ? position : null;
    }

    private static void appendMember(CompoundTag data, UUID memberId) {
        ListTag members = data.getList(KEY_SQUAD_MEMBERS, net.minecraft.nbt.Tag.TAG_STRING);
        members.add(StringTag.valueOf(memberId.toString()));
        data.put(KEY_SQUAD_MEMBERS, members);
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

    private record Role(String name, String templateId, int offsetX, int offsetZ) {
    }

    public record SpawnResult(boolean ok, List<UUID> memberIds, String targetId, String message) {
        public static SpawnResult failure(String message) {
            return new SpawnResult(false, List.of(), "", message);
        }
    }
}
