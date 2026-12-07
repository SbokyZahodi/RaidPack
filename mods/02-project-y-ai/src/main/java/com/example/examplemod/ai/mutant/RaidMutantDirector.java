package com.example.examplemod.ai.mutant;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.pda.ProjectYQuestDirector;
import com.example.examplemod.world.RaidSpawnSafety;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-side director for fauna packs created by PDA objectives.
 *
 * <p>Mirrors {@link RaidSquadDirector#spawnQuestSquad}: one random mutant
 * kind, a small pack spawned around the marked target, and death events
 * routed into the quest director until the pack is wiped.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RaidMutantDirector {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** Tag that marks a {@link MutantEntity} as a quest-pack member. */
    public static final String QUEST_ENTITY_TAG = "project_y_quest_mutant";
    static final String HOME_KEY = "project_y_mutant_home";
    private static final int PACK_SIZE = 3;
    /** Mid-tier fauna only: the heaviest mutants are too deadly for a quest pack. */
    private static final List<String> PACK_KINDS = List.of(
            "dog", "flesh", "boar", "pseudodog");
    /** Apex predators issued as a single elite target by the hunter hunt. */
    private static final List<String> ELITE_KINDS = List.of("chimera", "pseudogigant");
    private static final int MEMBER_SPREAD_ATTEMPTS = 8;

    private RaidMutantDirector() {
    }

    /** Spawns the quest mutant pack around the target area already shown in the PDA. */
    public static RaidSquadDirector.SpawnResult spawnQuestPack(ServerPlayer owner, String taskId,
                                                               BlockPos preferredAnchor) {
        ServerLevel level = owner.serverLevel();
        if (preferredAnchor == null) {
            return RaidSquadDirector.SpawnResult.failure("Не найдена точка охоты на фауну.");
        }
        MutantContent.Kind kind = MutantContent.KINDS.stream()
                .filter(candidate -> PACK_KINDS.contains(candidate.id()))
                .skip(level.random.nextInt(PACK_KINDS.size()))
                .findFirst()
                .orElse(MutantContent.KINDS.get(2));

        List<UUID> members = new ArrayList<>();
        for (int index = 0; index < PACK_SIZE; index++) {
            BlockPos position = findSpawnPosition(level, preferredAnchor, index);
            if (position == null) {
                LOGGER.info("[ProjectY][mutant_hunt] slot {} has no valid column near {}",
                        index, preferredAnchor.toShortString());
                continue;
            }
            if (!ProjectYQuestDirector.isInsideRaid(owner, position)) {
                LOGGER.info("[ProjectY][mutant_hunt] slot {} outside raid_boundary at {}",
                        index, position.toShortString());
                continue;
            }
            Mob member = spawnMember(level, owner, taskId, index, kind.type().get(), position);
            if (member != null) {
                members.add(member.getUUID());
            }
        }
        LOGGER.info("[ProjectY][mutant_hunt] {} @{}: kind={}, spawned {}/{}, difficulty {}",
                taskId, preferredAnchor.toShortString(), kind.id(),
                members.size(), PACK_SIZE, level.getDifficulty());

        if (members.size() == PACK_SIZE) {
            return new RaidSquadDirector.SpawnResult(true, members,
                    ProjectYQuestDirector.formatTarget(preferredAnchor), "");
        }
        for (UUID memberId : members) {
            Entity entity = level.getEntity(memberId);
            if (entity != null) {
                entity.discard();
            }
        }
        return RaidSquadDirector.SpawnResult.failure(
                "Не удалось полностью создать пак мутантов внутри raid_boundary.");
    }

    /**
     * Spawns one apex predator (chimera or pseudogiant) as the single target of
     * the hunter-hunt quest. It explores near the marked point like a pack member, but
     * is expected to be the only beast the player faces.
     */
    public static RaidSquadDirector.SpawnResult spawnQuestElite(ServerPlayer owner, String taskId,
                                                                BlockPos preferredAnchor) {
        ServerLevel level = owner.serverLevel();
        if (preferredAnchor == null) {
            return RaidSquadDirector.SpawnResult.failure("Не найдена точка охоты на хищника.");
        }
        MutantContent.Kind kind = MutantContent.KINDS.stream()
                .filter(candidate -> ELITE_KINDS.contains(candidate.id()))
                .skip(level.random.nextInt(ELITE_KINDS.size()))
                .findFirst()
                .orElse(null);
        if (kind == null) {
            return RaidSquadDirector.SpawnResult.failure("Хищники не зарегистрированы.");
        }
        BlockPos position = findSpawnPosition(level, preferredAnchor, 0);
        if (position == null || !ProjectYQuestDirector.isInsideRaid(owner, position)) {
            return RaidSquadDirector.SpawnResult.failure(
                    "Не удалось создать хищника внутри raid_boundary.");
        }
        MutantEntity elite = spawnMember(level, owner, taskId, 0, kind.type().get(), position);
        if (elite == null) {
            return RaidSquadDirector.SpawnResult.failure("Не удалось создать хищника.");
        }
        // The apex predator carries no name plate: the beast should read as a
        // natural Zone mutant, not as a scripted quest actor.
        elite.setCustomName(null);
        elite.setCustomNameVisible(false);
        LOGGER.info("[ProjectY][hunter_hunt] {} @{}: kind={}, difficulty {}",
                taskId, position.toShortString(), kind.id(), level.getDifficulty());
        return new RaidSquadDirector.SpawnResult(true, List.of(elite.getUUID()),
                ProjectYQuestDirector.formatTarget(position), kind.id());
    }

    /**
     * Spawns the exact apex predator a tier-2 elite-hunt contract names. The
     * beast is tagged like a quest elite, so it cleans up with the raid, but
     * the kill itself counts through the ordinary mutant kill path.
     */
    public static RaidSquadDirector.SpawnResult spawnContractElite(ServerPlayer owner, String taskId,
                                                                   String kindId, BlockPos preferredAnchor) {
        ServerLevel level = owner.serverLevel();
        if (preferredAnchor == null) {
            return RaidSquadDirector.SpawnResult.failure("Не найдена точка охоты на хищника.");
        }
        MutantContent.Kind kind = MutantContent.KINDS.stream()
                .filter(candidate -> candidate.id().equals(kindId))
                .findFirst()
                .orElse(null);
        if (kind == null) {
            return RaidSquadDirector.SpawnResult.failure("Элитный мутант не зарегистрирован: " + kindId);
        }
        BlockPos position = findSpawnPosition(level, preferredAnchor, 0);
        if (position == null || !ProjectYQuestDirector.isInsideRaid(owner, position)) {
            return RaidSquadDirector.SpawnResult.failure(
                    "Не удалось создать хищника внутри границы локации.");
        }
        MutantEntity elite = spawnMember(level, owner, taskId, 0, kind.type().get(), position);
        if (elite == null) {
            return RaidSquadDirector.SpawnResult.failure("Не удалось создать хищника.");
        }
        // A contract elite reads as a natural Zone mutant, not as a scripted actor.
        elite.setCustomName(null);
        elite.setCustomNameVisible(false);
        LOGGER.info("[ProjectY][contract_elite] {} @{}: kind={}",
                taskId, position.toShortString(), kind.id());
        return new RaidSquadDirector.SpawnResult(true, List.of(elite.getUUID()),
                ProjectYQuestDirector.formatTarget(position), kind.id());
    }

    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob member)
                || !member.getTags().contains(QUEST_ENTITY_TAG)) {
            return;
        }
        LOGGER.info("[ProjectY][mutant_hunt] quest beast died for task {}",
                member.getPersistentData().getString(ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY));
        if (member.level() instanceof ServerLevel level
                && level.getServer() != null
                && member.getPersistentData().hasUUID(
                        ProjectYQuestDirector.QUEST_ENTITY_OWNER_KEY)) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(
                    member.getPersistentData().getUUID(
                            ProjectYQuestDirector.QUEST_ENTITY_OWNER_KEY));
            if (owner != null) {
                ProjectYQuestDirector.onQuestWildBeastDeath(owner,
                        member.getPersistentData().getString(
                                ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY));
            }
        }
    }

    private static MutantEntity spawnMember(ServerLevel level, ServerPlayer owner, String taskId,
                                            int index, EntityType<MutantEntity> type,
                                            BlockPos position) {
        MutantEntity member = type.create(level);
        if (member == null) {
            return null;
        }
        // Entities are created at the world origin: without an explicit move
        // to the chosen column the beast is added far away from the marker and
        // the player can never find it even though the spawn "succeeded".
        member.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D,
                level.random.nextFloat() * 360.0F, 0.0F);
        member.setPersistenceRequired();
        // Roam around the quest marker without drifting away between encounters.
        // The restriction guides idle roaming; pursuit may leave this territory.
        member.restrictTo(position, 16);
        member.getPersistentData().putLong(HOME_KEY, position.asLong());
        com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter.configureMovement(member);
        member.addTag(QUEST_ENTITY_TAG);
        member.getPersistentData().putString(ProjectYQuestDirector.QUEST_ENTITY_TASK_KEY, taskId);
        member.getPersistentData().putUUID(ProjectYQuestDirector.QUEST_ENTITY_OWNER_KEY, owner.getUUID());
        // Immersive name: the mutant kind's own Russian name ("Кабан", "Снорк"),
        // not the technical "ПАК ЗАДАНИЯ // N" that leaked into death messages.
        member.setCustomName(Component.translatable(member.getType().getDescriptionId()));
        member.setCustomNameVisible(false);
        if (!level.addFreshEntity(member)) {
            return null;
        }
        member.setTarget(owner);
        return member;
    }

    /**
     * Same dry, flat, standable placement rules as the quest squad: pack
     * members spawn woven around the anchor so walkers do not kick each
     * other off a single column.
     */
    private static BlockPos findSpawnPosition(ServerLevel level, BlockPos anchor, int index) {
        for (int attempt = 0; attempt < MEMBER_SPREAD_ATTEMPTS; attempt++) {
            int spread = attempt == 0 ? 0 : attempt * 3 + index * 2;
            int x = anchor.getX() + (spread == 0 ? 0 : level.random.nextInt(spread * 2 + 1) - spread);
            int z = anchor.getZ() + (spread == 0 ? 0 : level.random.nextInt(spread * 2 + 1) - spread);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos position = new BlockPos(x, y, z);
            if (level.getWorldBorder().isWithinBounds(position)
                    && ProjectYQuestDirector.isStandableSpawn(level, position)
                    && !RaidSpawnSafety.protectedCharacterSpawn(level, position)
                    && !com.example.examplemod.anomalies.AnomalyManager.insideHazard(level, position)) {
                return position;
            }
        }
        return null;
    }
}
