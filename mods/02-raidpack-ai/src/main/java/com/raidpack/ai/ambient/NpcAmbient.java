package com.raidpack.ai.ambient;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.NpcScavengeGoal;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.behavior.NpcBehaviorMode;
import com.raidpack.ai.behavior.NpcBrain;
import com.raidpack.network.ModNetworking;
import com.raidpack.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/** Server-owned posture; tracking clients receive transitions and an initial snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcAmbient {
    private static final String MANAGED = "project_y_ambient";
    private static final String ACTIVITY = "project_y_activity";
    private static final String SINCE = "project_y_activity_since";
    private NpcAmbient() {}

    public static void install(Mob mob) {
        mob.getPersistentData().putBoolean(MANAGED, true);
        if (mob.goalSelector.getAvailableGoals().stream().noneMatch(g -> g.getGoal() instanceof NpcAmbientGoal))
            mob.goalSelector.addGoal(5, new NpcAmbientGoal(mob));
    }

    public static boolean threatened(Mob npc) {
        if (npc instanceof AutoGunOperator) {
            return NpcBrain.mode(npc).keepsWeaponReady() || CombatAwareness.isAlert(npc);
        }
        return NpcAmbientRules.threatened(npc.getTarget() != null, CombatAwareness.isInvestigating(npc),
                CombatAwareness.isAlert(npc), CombatAwareness.holding(), npc.getLastHurtByMob() == null
                        ? Integer.MAX_VALUE : npc.tickCount - npc.getLastHurtByMobTimestamp());
    }

    public static NpcActivity activity(Mob npc) {
        return NpcActivity.fromId(npc.getPersistentData().getInt(ACTIVITY));
    }

    public static void set(Mob npc, NpcActivity activity) {
        if (npc.level().isClientSide || activity(npc) == activity) return;
        npc.getPersistentData().putInt(ACTIVITY, activity.id);
        npc.getPersistentData().putLong(SINCE, npc.level().getGameTime());
        ModNetworking.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> npc), snapshot(npc));
    }

    private static NpcActivityPacket snapshot(Mob npc) {
        return new NpcActivityPacket(npc.getUUID(), activity(npc).id, npc.getPersistentData().getLong(SINCE));
    }

    @SubscribeEvent public static void tick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof AutoGunOperator npc) || npc.level().isClientSide
                || !npc.getPersistentData().getBoolean(MANAGED)) return;
        if (!npc.isAlive() || npc.isNoAi()) {
            NpcAmbientGoal.interrupt(npc);
            set(npc, NpcActivity.READY);
            return;
        }
        NpcBehaviorMode mode = NpcBrain.mode(npc);
        if (mode.keepsWeaponReady()) {
            NpcAmbientGoal.interrupt(npc);
            set(npc, NpcActivity.READY);
        } else if (mode == NpcBehaviorMode.SCAVENGE) {
            NpcAmbientGoal.interrupt(npc);
            set(npc, NpcScavengeGoal.isSearching(npc) ? NpcActivity.SEARCH
                    : CombatAwareness.isAlert(npc) ? NpcActivity.LOW_READY : NpcActivity.RELAXED);
        } else if (FactionTraits.shambles(FactionMembership.of(npc))) {
            // A calm infected raider never rests, talks or checks gear: it shambles on.
            NpcAmbientGoal.interrupt(npc);
            set(npc, NpcActivity.SHAMBLE);
        } else if (CombatAwareness.isAlert(npc)) {
            NpcAmbientGoal.interrupt(npc);
            set(npc, NpcActivity.READY);
        } else if (mode != NpcBehaviorMode.REST && !NpcAmbientGoal.busy(npc)) {
            set(npc, NpcAmbientRules.travel(npc.getUUID().getLeastSignificantBits(), npc.level().getGameTime()));
        }
    }

    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob npc
                && npc.getPersistentData().getBoolean(MANAGED)) ModNetworking.sendToPlayer(player, snapshot(npc));
    }
    @SubscribeEvent public static void untracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob npc
                && npc.getPersistentData().getBoolean(MANAGED))
            ModNetworking.sendToPlayer(player, new NpcActivityPacket(npc.getUUID(), NpcActivity.READY.id, 0));
    }
}
