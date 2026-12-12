package com.raidpack.ai.trade;

import com.raidpack.trade.ProjectYFenceMenu;
import com.raidpack.trade.TraderTrade;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Server-side posture, gaze attention, and idle-routine controller for
 * stationary base NPCs (Trader and Fence).
 *
 * <p>Reacts specifically when a player looks at the NPC, approaches into
 * personal space, or opens a trade screen — keeping a relaxed post stance and
 * subtle ambient routines otherwise. Publishes compact synced state through
 * {@link BaseNpcState} so the client animator can drive smooth spring turning,
 * pivot-steps, breathing, and gestures without 3-tick network jitter.</p>
 */
final class BaseNpcPostureGoal extends Goal {
    private static final float BODY_TURN_STEP = 5.5F;
    private static final float BODY_TURN_FACTOR = 0.28F;

    private final Mob mob;
    private final BaseNpcState state;
    private boolean initialized;
    private int lingerTicks;
    private int nextGreetTick;
    private int nextRoutineTick;
    private int nextGlanceTick;
    private boolean glancingAtPasserby;
    private int passerbyToggleTick;
    private BaseNpcBehavior.IdleRoutine lastBusyRoutine = BaseNpcBehavior.IdleRoutine.ADJUST_POSTURE;

    BaseNpcPostureGoal(Mob mob) {
        this.mob = mob;
        this.state = (BaseNpcState) mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return mob.isAlive() && state.usesBaseNpcPosture();
    }

    @Override
    public boolean canContinueToUse() {
        return mob.isAlive() && state.usesBaseNpcPosture();
    }

    @Override
    public void tick() {
        if (!initialized) {
            initialized = true;
            if (!state.hasHomeYaw()) {
                state.setHomeYaw(Mth.wrapDegrees(mob.getYRot()));
            }
            float home = state.getHomeYaw();
            state.setGlanceYaw(home);
            RandomSource rng = mob.getRandom();
            BaseNpcBehavior.IdleRoutine initial = rng.nextBoolean()
                    ? BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                    : BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT;
            state.setIdleRoutine(initial.id);
            nextRoutineTick = mob.tickCount + 80 + rng.nextInt(100);
            nextGlanceTick = mob.tickCount + 50 + rng.nextInt(90);
            passerbyToggleTick = mob.tickCount + 45;
        }

        mob.getNavigation().stop();
        float homeYaw = state.getHomeYaw();

        // 1. Gather visible players and evaluate gaze-driven attention.
        AABB searchBox = mob.getBoundingBox().inflate(BaseNpcAttention.AWARENESS_RANGE);
        List<Player> players = mob.level().getEntitiesOfClass(Player.class, searchBox,
                p -> p.isAlive() && !p.isSpectator());
        List<BaseNpcAttention.Candidate> candidates = new ArrayList<>(players.size());
        long gameTime = mob.level().getGameTime();
        for (Player player : players) {
            double distance = Math.sqrt(mob.distanceToSqr(player));
            Vec3 look = player.getLookAngle();
            double gazeDot = BaseNpcAttention.gazeDot(
                    player.getX(), player.getEyeY(), player.getZ(),
                    look.x, look.y, look.z,
                    mob.getX(), mob.getEyeY(), mob.getZ());
            boolean los = mob.getSensing().hasLineOfSight(player);
            boolean trading = isPlayerActivelyTrading(player, distance, gazeDot, gameTime);
            candidates.add(new BaseNpcAttention.Candidate(
                    player.getId(), distance, gazeDot, los, trading));
        }

        BaseNpcBehavior.AttentionMode prevMode = BaseNpcBehavior.AttentionMode.fromId(state.getAttentionMode());
        BaseNpcAttention.Decision decision = BaseNpcAttention.evaluate(
                candidates,
                state.getAttentionPlayerId(),
                prevMode,
                lingerTicks,
                mob.tickCount >= nextGreetTick);
        lingerTicks = decision.nextLingerTicks();
        state.setAttentionPlayerId(decision.playerId());
        state.setAttentionMode(decision.mode().id);

        if (decision.greet()) {
            state.triggerGesture(BaseNpcBehavior.Gesture.GREET_NOD);
            nextGreetTick = mob.tickCount + BaseNpcAttention.GREET_COOLDOWN_TICKS;
        }

        Player focus = decision.playerId() >= 0 && mob.level().getEntity(decision.playerId()) instanceof Player p
                ? p : null;

        // 2. Drive server-side look/body yaw and idle routines cleanly.
        if (focus != null && (decision.mode() == BaseNpcBehavior.AttentionMode.ENGAGED
                || decision.mode() == BaseNpcBehavior.AttentionMode.TRADING)) {
            BaseNpcBehavior.IdleRoutine currentRoutine = BaseNpcBehavior.IdleRoutine.fromId(state.getIdleRoutine());
            if (currentRoutine != BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                    && currentRoutine != BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT) {
                BaseNpcBehavior.IdleRoutine relaxed = mob.getRandom().nextBoolean()
                        ? BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                        : BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT;
                state.setIdleRoutine(relaxed.id);
                nextRoutineTick = mob.tickCount + 100 + mob.getRandom().nextInt(80);
            }
            mob.getLookControl().setLookAt(focus, 28.0F, 24.0F);
            double dx = focus.getX() - mob.getX();
            double dz = focus.getZ() - mob.getZ();
            if (dx * dx + dz * dz >= 0.4D) {
                float targetYaw = BaseNpcAttention.yawTo(mob.getX(), mob.getZ(), focus.getX(), focus.getZ());
                state.setGlanceYaw(targetYaw);
                steerBodyToward(targetYaw, BODY_TURN_STEP);
            }
            glancingAtPasserby = false;
            return;
        }

        // Calm at the post: ease back toward home facing, run organic idle routines.
        steerBodyToward(homeYaw, 2.8F);
        tickIdleRoutine();

        if (focus != null && decision.mode() == BaseNpcBehavior.AttentionMode.GLANCE) {
            if (mob.tickCount >= passerbyToggleTick) {
                glancingAtPasserby = !glancingAtPasserby;
                passerbyToggleTick = mob.tickCount + (glancingAtPasserby
                        ? 42 + mob.getRandom().nextInt(30)
                        : 55 + mob.getRandom().nextInt(55));
            }
            if (glancingAtPasserby) {
                float yaw = BaseNpcAttention.yawTo(mob.getX(), mob.getZ(), focus.getX(), focus.getZ());
                state.setGlanceYaw(yaw);
                mob.getLookControl().setLookAt(focus, 14.0F, 12.0F);
                return;
            }
        } else {
            glancingAtPasserby = false;
        }

        if (mob.tickCount >= nextGlanceTick) {
            RandomSource rng = mob.getRandom();
            float spread = state.npcRole() == BaseNpcBehavior.Role.FENCE ? 46.0F : 38.0F;
            float offset = (rng.nextFloat() - 0.5F) * 2.0F * spread;
            state.setGlanceYaw(Mth.wrapDegrees(homeYaw + offset));
            nextGlanceTick = mob.tickCount + 85 + rng.nextInt(110);
        }
        float glanceRad = (float) Math.toRadians(state.getGlanceYaw());
        double gx = mob.getX() - Math.sin(glanceRad) * 5.0D;
        double gz = mob.getZ() + Math.cos(glanceRad) * 5.0D;
        mob.getLookControl().setLookAt(gx, mob.getEyeY(), gz, 10.0F, 10.0F);
    }

    private boolean isPlayerActivelyTrading(Player player, double distance, double gazeDot, long gameTime) {
        if (player.getId() != state.getTradingPlayerId()) {
            return false;
        }
        if (mob instanceof FenceEntity) {
            return player.containerMenu instanceof ProjectYFenceMenu && distance <= 8.0D;
        }
        return gameTime <= state.getTradingUntilTick()
                && distance <= TraderTrade.INTERACT_RANGE + 1.5D
                && gazeDot >= 0.45D;
    }

    private void tickIdleRoutine() {
        if (mob.tickCount < nextRoutineTick) {
            return;
        }
        RandomSource rng = mob.getRandom();
        BaseNpcBehavior.IdleRoutine current = BaseNpcBehavior.IdleRoutine.fromId(state.getIdleRoutine());
        BaseNpcBehavior.IdleRoutine next;

        if (current != BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                && current != BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT) {
            // Return from a busy idle beat to a relaxed contrapposto stance.
            next = rng.nextBoolean()
                    ? BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                    : BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT;
            nextRoutineTick = mob.tickCount + 115 + rng.nextInt(105);
        } else if (rng.nextFloat() < 0.42F) {
            // Unhurried weight shift to the opposite leg.
            next = current == BaseNpcBehavior.IdleRoutine.RELAXED_LEFT
                    ? BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT
                    : BaseNpcBehavior.IdleRoutine.RELAXED_LEFT;
            nextRoutineTick = mob.tickCount + 110 + rng.nextInt(100);
        } else {
            // Pick a distinct short ambient action (never repeating back-to-back).
            BaseNpcBehavior.IdleRoutine[] pool = {
                    BaseNpcBehavior.IdleRoutine.INSPECT_GEAR,
                    BaseNpcBehavior.IdleRoutine.SURVEY_ROOM,
                    BaseNpcBehavior.IdleRoutine.ADJUST_POSTURE
            };
            BaseNpcBehavior.IdleRoutine pick = pool[rng.nextInt(pool.length)];
            if (pick == lastBusyRoutine) {
                pick = pool[(rng.nextInt(2) + 1 + indexOf(pool, pick)) % pool.length];
            }
            next = pick;
            lastBusyRoutine = pick;
            int duration = switch (pick) {
                case ADJUST_POSTURE -> 78 + rng.nextInt(20);
                case INSPECT_GEAR -> 105 + rng.nextInt(55);
                default -> 115 + rng.nextInt(60);
            };
            nextRoutineTick = mob.tickCount + duration;
        }
        state.setIdleRoutine(next.id);
    }

    private static int indexOf(BaseNpcBehavior.IdleRoutine[] pool, BaseNpcBehavior.IdleRoutine target) {
        for (int i = 0; i < pool.length; i++) {
            if (pool[i] == target) {
                return i;
            }
        }
        return 0;
    }

    /** Eases the server torso toward the target yaw without wrap spins. */
    private void steerBodyToward(float targetYaw, float maxStep) {
        float delta = Mth.wrapDegrees(targetYaw - mob.yBodyRot);
        float step = Mth.clamp(delta * BODY_TURN_FACTOR, -maxStep, maxStep);
        mob.setYBodyRot(mob.yBodyRot + step);
        mob.setYRot(mob.yBodyRot);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }
}
