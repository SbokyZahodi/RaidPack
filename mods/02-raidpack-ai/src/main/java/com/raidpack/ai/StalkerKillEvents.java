package com.raidpack.ai;

import com.raidpack.ExampleMod;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.awareness.StalkerKillRules;
import com.raidpack.pda.ProjectYFactionReputation;
import com.raidpack.pda.ProjectYPdaCatalog;
import com.raidpack.pda.ProjectYRating;
import com.raidpack.simulation.api.FactionMembership;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Killing a friendly stalker costs both character rating and stalker-channel
 * reputation. The victim's living squadmates and nearby allies also mark the
 * player as their killer so they immediately fight back instead of treating a
 * fellow stalker as off-limits.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class StalkerKillEvents {
    private static final String PENALIZED = "project_y_stalker_kill_penalized";

    private StalkerKillEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob victim) || victim.level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (player.isSpectator() || player.isCreative()) return;
        if (victim.level() != player.level()) return;
        if (!StalkerKillRules.penalizes(FactionMembership.of(victim), true)) return;
        var data = victim.getPersistentData();
        if (data.getBoolean(PENALIZED)) return;
        data.putBoolean(PENALIZED, true);
        int ratingBefore = ProjectYRating.get(player);
        int ratingAfter = ProjectYRating.change(player, StalkerKillRules.KILL_REPUTATION_PENALTY);
        int factionIndex = ProjectYPdaCatalog.factionIndex("stalker_channel");
        int factionDelta = factionIndex >= 0
                ? ProjectYFactionReputation.add(player, factionIndex,
                        StalkerKillRules.KILL_REPUTATION_PENALTY)
                : 0;
        if (ratingAfter != ratingBefore || factionDelta != 0) {
            ProjectYRating.sync(player);
        }
        if (victim.level() instanceof ServerLevel level) {
            CombatAwareness.markSquadKiller(level, victim, player);
        }
    }
}
