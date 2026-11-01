package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.ai.awareness.ThreatSelectionRules;
import com.example.examplemod.ai.compat.tacznpcs.NpcFactions;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.ai.mutant.MutantCombatRules;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.tactics.CoverMoveGoal;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Read-only snapshots of the real AI; does not assign targets or probe new paths. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class AiDiagnostics {
    private static final Logger LOGGER = LogUtils.getLogger();

    private AiDiagnostics() { }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("projecty").requires(source -> source.hasPermission(2))
                .then(Commands.literal("ai").then(Commands.literal("inspect")
                        .executes(context -> inspect(context.getSource(), 32))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(4, 96))
                                .executes(context -> inspect(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "radius")))))));
    }

    private static int inspect(CommandSourceStack source, int radius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        List<Mob> mobs = source.getLevel().getEntitiesOfClass(Mob.class,
                        player.getBoundingBox().inflate(radius), mob -> mob.isAlive()
                                && (mob instanceof AutoGunOperator || mob instanceof MutantEntity)
                                && player.distanceToSqr(mob) <= radius * radius)
                .stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(24).toList();
        LOGGER.info("[AI inspect] tick={} player={} pos={} invulnerable={} spectator={} difficulty={} hold={}",
                source.getLevel().getGameTime(), player.getUUID(), position(player),
                player.getAbilities().invulnerable, player.isSpectator(), source.getLevel().getDifficulty(),
                CombatAwareness.holding());
        source.sendSuccess(() -> Component.literal("AI: найдено " + mobs.size() + " существ в радиусе " + radius
                + ". Подробности — latest.log, метка [AI inspect]."), false);
        for (Mob mob : mobs) {
            LivingEntity target = mob.getTarget();
            boolean sight = CombatPerception.visible(mob, player);
            boolean hostile = NpcFactions.attacks(mob, player);
            boolean validPlayer = validThreat(mob, player);
            var current = CombatPerception.contact(mob, target, validThreat(mob, target));
            boolean cover = mob.goalSelector.getAvailableGoals().stream()
                    .anyMatch(goal -> goal.getGoal() instanceof CoverMoveGoal);
            String summary = mob.getName().getString() + " [" + mob.getId() + "] "
                    + String.format(Locale.ROOT, "%.1fm", player.distanceTo(mob))
                    + " AI=" + !mob.isNoAi() + " видит=" + sight
                    + " цель=" + (target == null ? "нет" : target.getName().getString())
                    + " путь=" + !mob.getNavigation().isDone();
            source.sendSuccess(() -> Component.literal(summary), false);
            LOGGER.info("[AI inspect] entity={} id={} type={} pos={} age={} health={} noAI={} effectiveAI={} tags={} sim={} cover={} fire={} templateReady={}",
                    mob.getUUID(), mob.getId(), ForgeRegistries.ENTITY_TYPES.getKey(mob.getType()), position(mob),
                    mob.tickCount, mob.getHealth(), mob.isNoAi(), mob.isEffectiveAi(), mob.getTags(),
                    TaczSimulationAdapter.identity(mob).orElse(null), cover,
                    mob instanceof AutoGunOperator npc ? npc.fireAtNearestTargetGoal.getClass().getSimpleName() : "n/a",
                    !(mob instanceof AutoGunOperator npc) || npc.getTemplate() != null);
            LOGGER.info("[AI inspect] entity={} player: distance={} visible={} vanillaLOS={} canAttack={} allied={} hostile={} sightReplace={} packReplace={} target={} targetVisible={} targetDistance={} investigate={} alert={} restricted={}",
                    mob.getUUID(), player.distanceTo(mob), sight, mob.getSensing().hasLineOfSight(player),
                    mob.canAttack(player), mob.isAlliedTo(player), hostile,
                    ThreatSelectionRules.replace(current,
                            CombatPerception.contact(mob, player, validPlayer && hostile), target == player, ThreatSelectionRules.Signal.SIGHT),
                    ThreatSelectionRules.replace(current,
                            CombatPerception.contact(mob, player, validPlayer), target == player, ThreatSelectionRules.Signal.ALLY_HIT),
                    target == null ? null : target.getUUID(), CombatPerception.visible(mob, target),
                    target == null ? null : mob.distanceTo(target), CombatAwareness.isInvestigating(mob),
                    CombatAwareness.isAlert(mob), CombatAwareness.isRestricted(mob.blockPosition()));
            var navigation = mob.getNavigation();
            var path = navigation.getPath();
            var move = mob.getMoveControl();
            LOGGER.info("[AI inspect] entity={} navigation={} done={} path={} next={} waypoint={} end={} reachable={} move={} wanted={} speedModifier={} movementSpeed={} speed={} velocity={} collision={} ground={}",
                    mob.getUUID(), navigation.getClass().getSimpleName(), navigation.isDone(),
                    path == null ? null : path.getNodeCount(), path == null ? null : path.getNextNodeIndex(),
                    path == null || path.isDone() ? null : path.getNextEntityPos(mob),
                    path == null ? null : path.getEndNode(), path == null ? null : path.canReach(),
                    move.getClass().getSimpleName(), move.hasWanted() ? new net.minecraft.world.phys.Vec3(
                            move.getWantedX(), move.getWantedY(), move.getWantedZ()) : null,
                    move.getSpeedModifier(), mob.getAttributeValue(Attributes.MOVEMENT_SPEED), mob.getSpeed(),
                    mob.getDeltaMovement(), mob.horizontalCollision, mob.onGround());
            LOGGER.info("[AI inspect] entity={} goals={} targets={}", mob.getUUID(),
                    goals(mob.goalSelector), goals(mob.targetSelector));
        }
        return mobs.size();
    }

    private static String position(LivingEntity entity) {
        return String.format(Locale.ROOT, "%.3f,%.3f,%.3f", entity.getX(), entity.getY(), entity.getZ());
    }

    private static boolean validThreat(Mob mob, LivingEntity target) {
        if (target == null || !target.isAlive() || target.level() != mob.level() || target.isSpectator()
                || target instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().invulnerable
                || !mob.canAttack(target) || mob.distanceToSqr(target) > 192 * 192) return false;
        if (mob instanceof AutoGunOperator) return NpcFactions.attacks(mob, target);
        if (mob.isAlliedTo(target)) return false;
        return !(target instanceof MutantEntity) || !MutantCombatRules.related(
                MutantContent.kind(mob.getType()).id(), MutantContent.kind(target.getType()).id());
    }

    private static List<String> goals(GoalSelector selector) {
        return selector.getAvailableGoals().stream().map(goal -> goal.getPriority() + ":"
                + goal.getGoal().getClass().getName() + goal.getFlags() + (goal.isRunning() ? " RUNNING" : ""))
                .toList();
    }
}
